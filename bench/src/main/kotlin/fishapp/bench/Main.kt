package fishapp.bench

import fishapp.core.AnalysisConfig
import fishapp.core.CatchAnalyzer
import fishapp.core.weight.LengthWeightTable
import java.io.File
import kotlin.system.exitProcess

private const val USAGE = """fishbench: run the catch-analysis pipeline over a folder of photos and score it.

  fishbench run --photos DIR --out results.jsonl (--backend URL | --fixture FILE)
                [--species-list FILE] [--length-weight FILE] [--limit N]
  fishbench report --truth truth.csv --results results.jsonl [--baseline old.jsonl] [--out report.md]
  fishbench spots --spots spots.json [--out results.jsonl]
  fishbench tide --truth tide.csv [--out report.md]

run      appends one JSON line per photo and skips photos already in --out, so it can resume.
report   prints a Config line first, then metrics against the targets, and a verdict vs --baseline.
spots    fetches the live forecast for every fishing spot and prints today's sea-condition windows.
tide     compares the model tide with official tide-table times (district,lat,lon,time,kind,height_m)."""

fun main(args: Array<String>) {
    if (args.isEmpty() || args[0] in setOf("-h", "--help")) { println(USAGE); return }
    val opts = parseOpts(args.drop(1))
    try {
        when (args[0]) {
            "run" -> run(opts)
            "report" -> report(opts)
            "spots" -> spots(opts)
            "tide" -> tide(opts)
            else -> fail("unknown command ${args[0]}")
        }
    } catch (e: IllegalArgumentException) {
        fail(e.message ?: "bad arguments")
    }
}

private fun run(o: Map<String, String>) {
    val photos = listPhotos(File(o.req("photos")))
    val recognizer = when {
        "backend" in o -> HttpRecognizer(o.getValue("backend"))
        "fixture" in o -> FixtureRecognizer(File(o.getValue("fixture")))
        else -> fail("run needs --backend or --fixture")
    }
    val speciesFile = o["species-list"]?.let(::File)
    val species = speciesFile?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() && !it.startsWith("#") }?.toSet()
    val lwFile = o["length-weight"]?.let(::File)
    val lw = lwFile?.let { LengthWeightTable.parseCsv(it.readText()) } ?: LengthWeightTable(emptyMap())
    val analysis = AnalysisConfig()
    val config = RunConfig(
        recognizer = recognizer.description,
        analysis = analysis.describe(),
        speciesList = speciesFile?.let { "${it.name} (${species!!.size})" } ?: "none",
        lengthWeight = lwFile?.let { "${it.name} (${lw.size})" } ?: "none",
    )
    Runner(recognizer, CatchAnalyzer(species, lw, analysis), config).run(photos, File(o.req("out")), o["limit"]?.toInt())
}

private fun report(o: Map<String, String>) {
    val text = renderReport(readTruth(File(o.req("truth"))), readRun(File(o.req("results"))), o["baseline"]?.let { readRun(File(it)) })
    o["out"]?.let { File(it).writeText(text) }
    print(text)
}

private fun parseOpts(rest: List<String>): Map<String, String> {
    val m = mutableMapOf<String, String>()
    var i = 0
    while (i < rest.size) {
        val k = rest[i]
        require(k.startsWith("--") && i + 1 < rest.size) { "expected --option value at '$k'" }
        m[k.removePrefix("--")] = rest[i + 1]
        i += 2
    }
    return m
}

internal fun Map<String, String>.req(k: String) = this[k] ?: throw IllegalArgumentException("missing --$k")

private fun fail(msg: String): Nothing {
    System.err.println("error: $msg\n\n$USAGE")
    exitProcess(2)
}
