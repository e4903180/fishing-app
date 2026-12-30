package fishapp.core.spot

import kotlinx.serialization.Serializable

@Serializable
enum class FishingMethod(val label: String, val lightLine: Boolean) {
    FLOAT("浮游磯釣", true),
    EGI("木蝦釣軟絲", true),
    WALL("前打", true),
    LURE("路亞", false),
    BOTTOM("沉底", false),
}

/** There is deliberately no "safe" level: the best the app can say is that nothing crossed a limit. */
enum class SeaLevel { NO_FLAG, CAUTION, UNKNOWN, DANGER }

/**
 * Limits for one hour at the shore. Swell and closure limits come from official notices; the rest are
 * this project's own conservative choices (ADR-011).
 */
data class SeaLimits(
    /** CWA swell alert: waves of 1.5 m or more with a period of 8 s or more. */
    val swellHeightM: Double = 1.5,
    val swellPeriodS: Double = 8.0,
    val dangerWaveM: Double = 2.0,
    val cautionWaveM: Double = 1.0,
    /** Lower bound of Beaufort 8, 7 and 6 in m/s. */
    val dangerWindMs: Double = 17.2,
    val dangerGustMs: Double = 20.8,
    val cautionWindMs: Double = 10.8,
    val cautionGustMs: Double = 13.9,
    /** Force 8 with waves of 6 m closes danger zones and harbour fishing sections by law. */
    val closureWaveM: Double = 6.0,
    val lowVisibilityM: Double = 1000.0,
    val heavyRainMm: Double = 10.0,
    /** A forecast older than this no longer counts. */
    val maxAgeHours: Long = 6,
    /** Light-line methods stop being practical above this mean wind. */
    val lightLineWindMs: Double = 8.0,
    val accessRecheckDays: Long = 180,
)

data class HourRisk(val hour: HourForecast, val level: SeaLevel, val reasons: List<String>, val dark: Boolean?)

/** Consecutive hours with the same level. [end] is exclusive. */
data class RiskWindow(val start: Long, val end: Long, val level: SeaLevel, val reasons: List<String>)

data class MethodAdvice(val method: FishingMethod, val note: String?)

enum class TideSource { CWA, MODEL, NONE }

data class DayReport(
    val epochDay: Long,
    val windows: List<RiskWindow>,
    val hours: List<HourRisk>,
    val tides: List<TideEvent>,
    val tideSource: TideSource,
    val sun: SunTimes?,
    /** Methods worth trying in the hours without a danger flag; empty when there are none. */
    val methods: List<MethodAdvice>,
)

data class SpotReport(
    val spot: Spot,
    val fetchedAt: Long,
    val stale: Boolean,
    val access: List<String>,
    val gear: List<String>,
    val species: List<SeasonalSpecies>,
    val days: List<DayReport>,
    val problems: List<String>,
)

class SpotAnalyzer(private val catalog: SpotCatalog, private val limits: SeaLimits = SeaLimits()) {

    fun analyze(spot: Spot, forecast: SpotForecast, now: Long): SpotReport {
        val age = now - forecast.fetchedAt
        // A fetch time in the future means the phone's clock moved, so the age cannot be trusted.
        val stale = age > limits.maxAgeHours * 3600 || age < -300
        val today = LocalTime.epochDay(now)
        val byDay = forecast.hours.filter { it.time + 3600 > now }.groupBy { LocalTime.epochDay(it.time) }
        val modelTides = Tides.fromSeaLevel(forecast.hours)
        val days = (today until today + OpenMeteo.FORECAST_DAYS).map { day ->
            val sun = forecast.sun.firstOrNull { it.epochDay == day }
            val hours = withGaps(byDay[day].orEmpty(), day, now).map { assess(it, spot, stale, sun) }
            val official = forecast.officialTides.filter { LocalTime.epochDay(it.time) == day }
            val model = modelTides.filter { LocalTime.epochDay(it.time) == day }
            DayReport(
                epochDay = day,
                windows = windows(hours),
                hours = hours,
                tides = official.ifEmpty { model },
                tideSource = if (official.isNotEmpty()) TideSource.CWA else if (model.isNotEmpty()) TideSource.MODEL else TideSource.NONE,
                sun = sun,
                methods = if (spot.access.status.blocked) emptyList() else methods(spot.kind, hours),
            )
        }
        val month = LocalTime.date(today).month
        return SpotReport(
            spot, forecast.fetchedAt, stale, accessText(spot, today), gear(spot, month),
            catalog.species.filter { spot.kind in it.kinds && (it.months.isEmpty() || month in it.months) },
            days, forecast.problems,
        )
    }

    fun assess(h: HourForecast, spot: Spot, stale: Boolean, sun: SunTimes?): HourRisk {
        val danger = mutableListOf<String>()
        val caution = mutableListOf<String>()
        val unknown = mutableListOf<String>()
        val wave = h.waveHeightM
        val period = h.wavePeriodS
        val wind = h.windMs

        if (wave != null && wind != null && wave >= limits.closureWaveM && wind >= limits.dangerWindMs &&
            (spot.dangerZone != null || spot.access.status == AccessStatus.DESIGNATED)
        ) danger += "達到公告禁止進入的條件"
        when {
            wave == null -> unknown += "沒有浪高資料"
            period != null && wave >= limits.swellHeightM && period >= limits.swellPeriodS -> {
                danger += "長浪 ${fmt(wave)} 公尺、週期 ${fmt(period)} 秒"
            }
            wave >= limits.dangerWaveM -> danger += "浪高 ${fmt(wave)} 公尺"
            wave >= limits.cautionWaveM -> caution += "浪高 ${fmt(wave)} 公尺"
        }
        if (period == null) unknown += "沒有浪的週期資料"
        else if (wave != null && wave < limits.swellHeightM && period >= limits.swellPeriodS) caution += "週期長 ${fmt(period)} 秒，可能突然來大浪"

        if (wind == null) unknown += "沒有風速資料"
        else if (wind >= limits.dangerWindMs) danger += "風速每秒 ${fmt(wind)} 公尺"
        else if (wind >= limits.cautionWindMs) caution += "風速每秒 ${fmt(wind)} 公尺"
        val gust = h.gustMs
        if (gust == null) unknown += "沒有陣風資料"
        else if (gust >= limits.dangerGustMs) danger += "陣風每秒 ${fmt(gust)} 公尺"
        else if (gust >= limits.cautionGustMs) caution += "陣風每秒 ${fmt(gust)} 公尺"

        val code = h.weatherCode
        if (code == null) unknown += "沒有天氣資料"
        else if (code >= 95) danger += "雷雨"
        if ((h.rainMm ?: 0.0) >= limits.heavyRainMm) caution += "大雨"
        if (h.visibilityM != null && h.visibilityM < limits.lowVisibilityM) caution += "能見度低"

        if (stale) unknown += "資料過期"
        val dark = sun?.let { h.time < it.sunrise || h.time + 3600 > it.sunset }
        if (dark == true) caution += "天黑"

        // Danger wins even over missing data; missing data wins over everything milder.
        val level = when {
            danger.isNotEmpty() -> SeaLevel.DANGER
            unknown.isNotEmpty() -> SeaLevel.UNKNOWN
            caution.isNotEmpty() -> SeaLevel.CAUTION
            else -> SeaLevel.NO_FLAG
        }
        return HourRisk(h, level, danger + unknown + caution, dark)
    }

    /** Hours the source left out are put back empty, so a gap shows as unknown instead of disappearing. */
    private fun withGaps(hours: List<HourForecast>, day: Long, now: Long): List<HourForecast> {
        val known = hours.associateBy { it.time }
        val start = LocalTime.startOfDay(day)
        return (0 until 24).map { start + it * 3600L }.filter { it + 3600 > now }.map { known[it] ?: HourForecast(it) }
    }

    private fun windows(hours: List<HourRisk>): List<RiskWindow> {
        val out = mutableListOf<RiskWindow>()
        var i = 0
        while (i < hours.size) {
            var j = i
            while (j + 1 < hours.size && hours[j + 1].level == hours[i].level) j++
            val group = hours.subList(i, j + 1)
            out += RiskWindow(group.first().hour.time, group.last().hour.time + 3600, group[0].level, worstReasons(group))
            i = j + 1
        }
        return out
    }

    /** One line per kind of reason, keeping the text from the hour where that number was highest. */
    private fun worstReasons(group: List<HourRisk>): List<String> {
        val best = linkedMapOf<String, Pair<Double, String>>()
        for (r in group.flatMap { it.reasons }) {
            val key = r.takeWhile { !it.isDigit() }
            val value = NUMBER.find(r)?.value?.toDoubleOrNull() ?: 0.0
            val old = best[key]
            if (old == null || value > old.first) best[key] = value to r
        }
        return best.values.map { it.second }
    }

    private fun methods(kind: SpotKind, hours: List<HourRisk>): List<MethodAdvice> {
        val usable = hours.filter { it.level == SeaLevel.NO_FLAG || it.level == SeaLevel.CAUTION }
        if (usable.isEmpty()) return emptyList()
        val calmest = usable.minOf { it.hour.windMs ?: Double.MAX_VALUE }
        return METHODS_BY_KIND.getValue(kind).map { m ->
            MethodAdvice(m, if (m.lightLine && calmest > limits.lightLineWindMs) "風大，輕的線組不好控制" else null)
        }
    }

    private fun accessText(spot: Spot, today: Long): List<String> = buildList {
        add(
            when (spot.access.status) {
                AccessStatus.DESIGNATED -> "只能在公告劃定的區段釣"
                AccessStatus.LISTED -> "列在海保署的開放釣點"
                AccessStatus.NOT_DESIGNATED -> "漁港沒有公告開放垂釣，依漁港法不能釣"
                AccessStatus.PROHIBITED -> "禁止釣魚"
                AccessStatus.UNKNOWN -> "沒有查到能不能釣，去之前要自己確認"
            },
        )
        if (spot.access.note.isNotBlank()) add(spot.access.note)
        spot.dangerZone?.let { add("公告危險區域：${it.name}。颱風警報，或風力 8 級且浪高 6 公尺以上時，禁止進入。") }
        val checked = spot.access.source?.let { catalog.sources[it] }?.let { LocalTime.parseDate(it.checkedOn) }
        if (checked != null && today - checked > limits.accessRecheckDays) add("這項規定是 ${LocalTime.iso(checked)} 查的，已經超過半年，請重新確認。")
    }

    private fun gear(spot: Spot, month: Int): List<String> = buildList {
        val vestSeason = month <= 3 || month >= 11
        when (spot.dangerZone?.rule) {
            ZoneRule.NORTH -> add("依公告要穿救生衣")
            ZoneRule.NORTHEAST -> add(if (vestSeason) "依公告，這個月份要穿救生衣和防滑鞋" else "建議穿救生衣和防滑鞋（1～3 月、11～12 月依公告必須穿）")
            null -> add("建議穿救生衣和防滑鞋")
        }
    }

    companion object {
        private val NUMBER = Regex("\\d+(\\.\\d+)?")

        val METHODS_BY_KIND = mapOf(
            SpotKind.ROCK to listOf(FishingMethod.FLOAT, FishingMethod.EGI, FishingMethod.LURE),
            SpotKind.HARBOR to listOf(FishingMethod.WALL, FishingMethod.BOTTOM, FishingMethod.LURE, FishingMethod.EGI),
            SpotKind.ESTUARY to listOf(FishingMethod.BOTTOM, FishingMethod.LURE),
            SpotKind.SHORE to listOf(FishingMethod.BOTTOM, FishingMethod.LURE),
        )

        /** One decimal, rounded, without a JVM-only formatter. */
        fun fmt(v: Double): String {
            val t = kotlin.math.round(kotlin.math.abs(v) * 10).toLong()
            return (if (v < 0 && t != 0L) "-" else "") + "${t / 10}.${t % 10}"
        }
    }
}

object SeaText {
    private val DIRS = listOf("北", "東北", "東", "東南", "南", "西南", "西", "西北")

    /** Direction the wind or waves come from. */
    fun direction(deg: Double): String = DIRS[(((deg % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]

    fun weather(code: Int): String = when (code) {
        0 -> "晴"
        1, 2 -> "晴時多雲"
        3 -> "陰"
        45, 48 -> "霧"
        51, 53, 55, 56, 57 -> "毛毛雨"
        61, 80 -> "小雨"
        63, 81 -> "中雨"
        65, 82 -> "大雨"
        66, 67 -> "凍雨"
        71, 73, 75, 77, 85, 86 -> "雪"
        in 95..99 -> "雷雨"
        else -> "天氣代碼 $code"
    }
}
