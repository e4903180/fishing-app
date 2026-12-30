package fishapp.bench

import fishapp.core.spot.LocalTime
import fishapp.core.spot.OpenMeteo
import fishapp.core.spot.SeaLimits
import fishapp.core.spot.SpotAnalyzer
import fishapp.core.spot.SpotCatalog
import fishapp.core.spot.SpotForecast
import fishapp.core.spot.TideEvent
import fishapp.core.spot.TideKind
import fishapp.core.spot.Tides
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.math.abs

private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

/** The body also carries Open-Meteo's own error text, so it is returned for HTTP 400 too. */
private fun fetch(url: String): String {
    val r = http.send(HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString())
    check(r.statusCode() == 200 || r.statusCode() == 400) { "HTTP ${r.statusCode()}" }
    return r.body()
}

internal fun spots(o: Map<String, String>) {
    val catalog = SpotCatalog.parse(File(o.req("spots")).readText())
    val analyzer = SpotAnalyzer(catalog)
    println("Config: source=open-meteo; catalog=${catalog.version} (${catalog.spots.size}); limits=${SeaLimits()}")
    val out = o["out"]?.let(::File)?.also { it.absoluteFile.parentFile.mkdirs() }
    for (spot in catalog.spots) {
        val problems = mutableListOf<String>()
        fun tryFetch(label: String, url: String) =
            try { fetch(url) } catch (e: Exception) { problems += "$label: ${e.message ?: e.javaClass.simpleName}"; null }
        val marine = tryFetch("marine", OpenMeteo.marineUrl(spot.lat, spot.lon))
        val weather = tryFetch("weather", OpenMeteo.weatherUrl(spot.lat, spot.lon))
        val now = System.currentTimeMillis() / 1000
        val forecast: SpotForecast = OpenMeteo.merge(marine, weather, now, problems)
        out?.appendText("{\"spot\":\"${spot.id}\",\"forecast\":${Json.encodeToString(forecast)}}\n")
        val day = analyzer.analyze(spot, forecast, now).days.first()
        println("${spot.name} [${spot.access.status}] " + day.windows.joinToString(" | ") {
            "${LocalTime.hhmm(it.start)}-${LocalTime.hhmm(it.end)} ${it.level} ${it.reasons.joinToString("、")}"
        })
        println("  tide: " + day.tides.joinToString { "${it.kind} ${LocalTime.hhmm(it.time)}" })
        forecast.problems.forEach { println("  problem: $it") }
    }
}

data class TideTruth(val district: String, val lat: Double, val lon: Double, val event: TideEvent)

/** CSV: district,lat,lon,time (yyyy-MM-ddTHH:mm, Taiwan time),kind (high|low),height_m above mean sea level. */
fun readTideTruth(text: String): List<TideTruth> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.drop(1).map { line ->
    val c = line.split(',').map { it.trim() }
    require(c.size == 6) { "bad tide row: $line" }
    val time = requireNotNull(LocalTime.parseIso(c[3] + ":00+08:00")) { "bad time in: $line" }
    val kind = when (c[4]) { "high" -> TideKind.HIGH; "low" -> TideKind.LOW; else -> throw IllegalArgumentException("bad kind in: $line") }
    TideTruth(c[0], c[1].toDouble(), c[2].toDouble(), TideEvent(time, kind, c[5].toDouble()))
}

data class TideScore(val truth: Int, val matched: Int, val medianMinutes: Double?, val worstMinutes: Double?, val medianHeightCm: Double?)

/** Each official event is matched to the nearest model event of the same kind within [windowMinutes]. */
fun scoreTides(truth: List<TideEvent>, model: List<TideEvent>, windowMinutes: Int = 180): TideScore {
    val pairs = truth.mapNotNull { t ->
        model.filter { it.kind == t.kind }.minByOrNull { abs(it.time - t.time) }
            ?.takeIf { abs(it.time - t.time) <= windowMinutes * 60L }?.let { t to it }
    }
    val minutes = pairs.map { (t, m) -> abs(t.time - m.time) / 60.0 }.sorted()
    val cm = pairs.mapNotNull { (t, m) -> if (t.heightM == null || m.heightM == null) null else abs(t.heightM!! - m.heightM!!) * 100 }.sorted()
    return TideScore(truth.size, pairs.size, median(minutes), minutes.lastOrNull(), median(cm))
}

private fun median(sorted: List<Double>): Double? =
    if (sorted.isEmpty()) null else (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2

internal fun tide(o: Map<String, String>) {
    val file = File(o.req("truth"))
    val lines = mutableListOf(
        "Config: source=open-meteo sea_level_height_msl; truth=${file.name}; match window=180 min", "",
        "| district | official | matched | median min | worst min | median cm |", "|---|---|---|---|---|---|",
    )
    for ((district, rows) in readTideTruth(file.readText()).groupBy { it.district }) {
        val days = rows.map { LocalTime.epochDay(it.event.time) }
        // One day either side, so events near midnight have neighbours.
        val url = OpenMeteo.seaLevelUrl(rows[0].lat, rows[0].lon, LocalTime.iso(days.min() - 1), LocalTime.iso(days.max() + 1))
        val f = OpenMeteo.merge(fetch(url), null, 0)
        check(f.problems.isEmpty()) { f.problems.joinToString() }
        val s = scoreTides(rows.map { it.event }, Tides.fromSeaLevel(f.hours))
        fun n(v: Double?) = v?.let { "%.0f".format(it) } ?: "-"
        lines += "| $district | ${s.truth} | ${s.matched} | ${n(s.medianMinutes)} | ${n(s.worstMinutes)} | ${n(s.medianHeightCm)} |"
    }
    val text = lines.joinToString("\n", postfix = "\n")
    o["out"]?.let { File(it).writeText(text) }
    print(text)
}
