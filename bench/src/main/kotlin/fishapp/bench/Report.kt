package fishapp.bench

import fishapp.core.eval.Compare
import fishapp.core.eval.Evaluate
import fishapp.core.eval.Metrics
import fishapp.core.eval.Prediction
import fishapp.core.eval.Targets
import fishapp.core.eval.Truth
import java.io.File
import java.util.Locale

/** CSV with header `photo,species,length_mm,weight_g` (length and weight may be empty). */
fun readTruth(file: File): List<Truth> {
    val rows = file.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    val header = rows.first().split(',').map { it.trim() }
    require(header.take(4) == listOf("photo", "species", "length_mm", "weight_g")) { "unexpected truth header: $header" }
    return rows.drop(1).map { line ->
        val c = line.split(',').map { it.trim() } + List(4) { "" }
        Truth(c[0], c[1], c[2].toDoubleOrNull(), c[3].toDoubleOrNull())
    }
}

data class LoadedRun(val config: RunConfig, val predictions: List<Prediction>)

fun readRun(file: File): LoadedRun {
    val lines = file.readLines().filter { it.isNotBlank() }
    return LoadedRun(
        json.decodeFromString(RunConfig.serializer(), lines.first()),
        lines.drop(1).map { json.decodeFromString(ResultLine.serializer(), it).prediction },
    )
}

private fun pct(v: Double?) = v?.let { String.format(Locale.ROOT, "%.1f%%", it * 100) } ?: "-"
private fun ms(v: Long?) = v?.let { "$it ms" } ?: "-"

fun renderReport(truth: List<Truth>, run: LoadedRun, baseline: LoadedRun?, targets: Targets = Targets()): String {
    val m = Evaluate.metrics(truth, run.predictions)
    val sb = StringBuilder()
    with(run.config) {
        sb.appendLine("Config: recognizer=$recognizer; $analysis; speciesList=$speciesList; lengthWeight=$lengthWeight")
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
    row("Length median error (n=${m.lengthMeasured})", pct(m.lengthMedianRelErr), "≤ ${pct(targets.lengthMedianRelErr)}", m.lengthMedianRelErr?.let { it <= targets.lengthMedianRelErr })
    row("Length p90 error", pct(m.lengthP90RelErr), "≤ ${pct(targets.lengthP90RelErr)}", m.lengthP90RelErr?.let { it <= targets.lengthP90RelErr })
    row("Weight median error (n=${m.weightMeasured})", pct(m.weightMedianRelErr), "≤ ${pct(targets.weightMedianRelErr)}", m.weightMedianRelErr?.let { it <= targets.weightMedianRelErr })
    row("Latency p50", ms(m.latencyP50Ms), "-", null)
    row("Latency p90", ms(m.latencyP90Ms), "≤ ${ms(targets.latencyP90Ms)}", m.latencyP90Ms?.let { it <= targets.latencyP90Ms })
    if (baseline != null) appendComparison(sb, Evaluate.metrics(truth, baseline.predictions), m, baseline.config, run.config)
    return sb.toString()
}

private fun appendComparison(sb: StringBuilder, before: Metrics, after: Metrics, bc: RunConfig, ac: RunConfig) {
    val v = Compare.verdict(before, after)
    sb.appendLine()
    sb.appendLine("## Compared with baseline")
    sb.appendLine()
    if (bc.copy(recognizer = "") != ac.copy(recognizer = "")) sb.appendLine("Note: the baseline used a different config: $bc")
    sb.appendLine()
    sb.appendLine("| Metric | Before | After | Change |")
    sb.appendLine("|---|---|---|---|")
    v.changes.forEach { c ->
        val f = { x: Double? -> if (c.name == "errors") x?.toInt()?.toString() ?: "-" else pct(x) }
        sb.appendLine("| ${c.name} | ${f(c.before)} | ${f(c.after)} | ${c.change.name.lowercase()} |")
    }
    sb.appendLine()
    sb.appendLine("**Verdict: ${if (v.adopt) "adopt" else "do not adopt"}** (${v.reason})")
}
