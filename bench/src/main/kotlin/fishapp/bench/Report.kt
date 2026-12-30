package fishapp.bench

import fishapp.core.eval.Compare
import fishapp.core.eval.Evaluate
import fishapp.core.eval.Prediction
import fishapp.core.eval.Targets
import fishapp.core.eval.Truth
import java.io.File
import java.util.Locale

/** CSV with header `photo,species,length_mm,weight_g` (length and weight may be empty). */
fun readTruth(file: File): List<Truth> {
    val rows = file.readText().removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    require(rows.isNotEmpty()) { "${file.path} is empty" }
    val header = rows.first().split(',').map { it.trim() }
    require(header.take(4) == listOf("photo", "species", "length_mm", "weight_g")) { "unexpected truth header: $header" }
    return rows.drop(1).map { line ->
        val c = line.split(',').map { it.trim() } + List(4) { "" }
        Truth(c[0], c[1], c[2].toDoubleOrNull(), c[3].toDoubleOrNull())
    }
}

data class LoadedRun(val config: RunConfig, val predictions: List<Prediction>, val backend: String = "unknown")

fun readRun(file: File): LoadedRun {
    val lines = file.readLines().filter { it.isNotBlank() }
    val results = lines.drop(1).map { json.decodeFromString(ResultLine.serializer(), it) }
    // Which layers and model versions really answered, as reported by the backend itself.
    val backend = results.mapNotNull { it.raw?.versions }.filter { it.isNotEmpty() }.distinct()
        .joinToString(" / ") { v -> v.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" } }
    return LoadedRun(json.decodeFromString(RunConfig.serializer(), lines.first()), results.map { it.prediction }, backend.ifEmpty { "unknown" })
}

private val COUNTS = setOf("errors", "lengthMeasured", "weightMeasured", "latencyP90Ms")

private fun pct(v: Double?) = v?.let { String.format(Locale.ROOT, "%.1f%%", it * 100) } ?: "-"
private fun ms(v: Long?) = v?.let { "$it ms" } ?: "-"

fun renderReport(truth: List<Truth>, run: LoadedRun, baseline: LoadedRun?, targets: Targets = Targets()): String {
    val m = Evaluate.metrics(truth, run.predictions)
    val sb = StringBuilder()
    with(run.config) {
        sb.appendLine("Config: recognizer=$recognizer; backend={${run.backend}}; $analysis; speciesList=$speciesList; lengthWeight=$lengthWeight")
    }
    sb.appendLine()
    sb.appendLine("# Benchmark report")
    sb.appendLine()
    sb.appendLine("Photos scored: ${m.photos} of ${truth.size} labelled, errors: ${m.errors}")
    sb.appendLine()
    sb.appendLine("| Metric | Value | Target | Met |")
    sb.appendLine("|---|---|---|---|")
    fun row(name: String, v: String, t: String, met: Boolean?) =
        sb.appendLine("| $name | $v | $t | ${when (met) { true -> "yes"; false -> "no"; null -> "-" }} |")
    row("Species top-1", pct(m.top1), "≥ ${pct(targets.top1)}", m.top1 >= targets.top1)
    row("Species top-3", pct(m.top3), "≥ ${pct(targets.top3)}", m.top3 >= targets.top3)
    row("App names one species", pct(m.confidentShare), "-", null)
    row("Right when it does", pct(m.confidentAccuracy), "-", null)
    row("Length median error (n=${m.lengthMeasured})", pct(m.lengthMedianRelErr), "≤ ${pct(targets.lengthMedianRelErr)}", m.lengthMedianRelErr?.let { it <= targets.lengthMedianRelErr })
    row("Length p90 error", pct(m.lengthP90RelErr), "≤ ${pct(targets.lengthP90RelErr)}", m.lengthP90RelErr?.let { it <= targets.lengthP90RelErr })
    row("Weight median error (n=${m.weightMeasured})", pct(m.weightMedianRelErr), "≤ ${pct(targets.weightMedianRelErr)}", m.weightMedianRelErr?.let { it <= targets.weightMedianRelErr })
    row("Latency p50", ms(m.latencyP50Ms), "-", null)
    row("Latency p90", ms(m.latencyP90Ms), "≤ ${ms(targets.latencyP90Ms)}", m.latencyP90Ms?.let { it <= targets.latencyP90Ms })
    if (baseline != null) appendComparison(sb, truth, baseline, run)
    return sb.toString()
}

private fun appendComparison(sb: StringBuilder, truth: List<Truth>, baseline: LoadedRun, run: LoadedRun) {
    // Compare only photos present in both runs, so a partial run is not scored on easier photos.
    val common = baseline.predictions.map { it.photo }.toSet() intersect run.predictions.map { it.photo }.toSet()
    val shared = truth.filter { it.photo in common }
    val v = Compare.verdict(Evaluate.metrics(shared, baseline.predictions), Evaluate.metrics(shared, run.predictions))
    val (bc, ac) = baseline.config to run.config
    sb.appendLine()
    sb.appendLine("## Compared with baseline")
    sb.appendLine()
    if (bc.copy(recognizer = "") != ac.copy(recognizer = "")) sb.appendLine("Note: the baseline used a different config: $bc")
    sb.appendLine("Photos in both runs: ${shared.size}. Baseline backend={${baseline.backend}}")
    sb.appendLine()
    sb.appendLine("| Metric | Before | After | Change |")
    sb.appendLine("|---|---|---|---|")
    v.changes.forEach { c ->
        val f = { x: Double? -> if (c.name in COUNTS) x?.toInt()?.toString() ?: "-" else pct(x) }
        sb.appendLine("| ${c.name} | ${f(c.before)} | ${f(c.after)} | ${c.change.name.lowercase()} |")
    }
    sb.appendLine()
    sb.appendLine("**Verdict: ${if (v.adopt) "adopt" else "do not adopt"}** (${v.reason})")
}
