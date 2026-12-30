package fishapp.core.spot

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** One hour of forecast. Null always means "the source did not say", never zero. */
@Serializable
data class HourForecast(
    val time: Long,
    val waveHeightM: Double? = null,
    val waveDirectionDeg: Double? = null,
    /** The longest period among all waves and swell, because long swell is what sweeps people off rocks. */
    val wavePeriodS: Double? = null,
    val seaLevelM: Double? = null,
    val seaTempC: Double? = null,
    val airTempC: Double? = null,
    val rainMm: Double? = null,
    val rainProbability: Double? = null,
    val weatherCode: Int? = null,
    val visibilityM: Double? = null,
    val windMs: Double? = null,
    val windDirectionDeg: Double? = null,
    val gustMs: Double? = null,
)

@Serializable
data class SunTimes(val epochDay: Long, val sunrise: Long, val sunset: Long)

@Serializable
data class SpotForecast(
    val fetchedAt: Long,
    val hours: List<HourForecast>,
    val sun: List<SunTimes> = emptyList(),
    /** Official tide table, when a CWA key is set. Empty = use the model sea level. */
    val officialTides: List<TideEvent> = emptyList(),
    /** What failed while fetching, shown to the user. */
    val problems: List<String> = emptyList(),
)

/** URLs and parsers for Open-Meteo (free tier: non-commercial, CC BY 4.0; ADR-011). No key needed. */
object OpenMeteo {
    const val FORECAST_DAYS = 3
    private const val MARINE = "wave_height,wave_direction,wave_period,swell_wave_period,swell_wave_peak_period,sea_level_height_msl,sea_surface_temperature"
    private const val WEATHER = "temperature_2m,precipitation,precipitation_probability,weather_code,visibility,wind_speed_10m,wind_direction_10m,wind_gusts_10m"

    fun marineUrl(lat: Double, lon: Double) =
        "https://marine-api.open-meteo.com/v1/marine?${common(lat, lon)}&cell_selection=sea&hourly=$MARINE&forecast_days=$FORECAST_DAYS"

    fun weatherUrl(lat: Double, lon: Double) =
        "https://api.open-meteo.com/v1/forecast?${common(lat, lon)}&wind_speed_unit=ms&hourly=$WEATHER&daily=sunrise,sunset&forecast_days=$FORECAST_DAYS"

    /** Sea level only, for checking the model against the official tide table (fishbench tide). */
    fun seaLevelUrl(lat: Double, lon: Double, firstDay: String, lastDay: String) =
        "https://marine-api.open-meteo.com/v1/marine?${common(lat, lon)}&cell_selection=sea&hourly=sea_level_height_msl&start_date=$firstDay&end_date=$lastDay"

    private fun common(lat: Double, lon: Double) = "latitude=$lat&longitude=$lon&timezone=Asia%2FTaipei&timeformat=unixtime"

    /** Either body may be null when that request failed; its fields then stay null and the hour is judged unknown. */
    fun merge(marineBody: String?, weatherBody: String?, fetchedAt: Long, problems: List<String> = emptyList()): SpotForecast {
        val bad = problems.toMutableList()
        fun root(label: String, body: String?): JsonObject? {
            if (body == null) return null
            return try {
                val o = Json.parseToJsonElement(body).jsonObject
                if (o["error"]?.jsonPrimitive?.booleanOrNull == true) {
                    bad += "$label：${o["reason"]?.jsonPrimitive?.contentOrNull ?: "來源回報錯誤"}"
                    null
                } else o
            } catch (e: IllegalArgumentException) {
                bad += "$label：看不懂來源的回應"
                null
            }
        }
        val marine = Table(root("海象", marineBody), "hourly")
        val weatherRoot = root("天氣", weatherBody)
        val weather = Table(weatherRoot, "hourly")
        val hours = (marine.times.keys + weather.times.keys).sorted().map { t ->
            HourForecast(
                time = t,
                waveHeightM = marine.get("wave_height", t, 0.0..30.0),
                waveDirectionDeg = marine.get("wave_direction", t, 0.0..360.0),
                wavePeriodS = listOfNotNull(
                    marine.get("wave_period", t, 0.0..40.0),
                    marine.get("swell_wave_period", t, 0.0..40.0),
                    marine.get("swell_wave_peak_period", t, 0.0..40.0),
                ).maxOrNull(),
                seaLevelM = marine.get("sea_level_height_msl", t, -10.0..10.0),
                seaTempC = marine.get("sea_surface_temperature", t, -5.0..45.0),
                airTempC = weather.get("temperature_2m", t, -40.0..60.0),
                rainMm = weather.get("precipitation", t, 0.0..500.0),
                rainProbability = weather.get("precipitation_probability", t, 0.0..100.0),
                weatherCode = weather.get("weather_code", t, 0.0..99.0)?.toInt(),
                visibilityM = weather.get("visibility", t, 0.0..1_000_000.0),
                windMs = weather.get("wind_speed_10m", t, 0.0..120.0),
                windDirectionDeg = weather.get("wind_direction_10m", t, 0.0..360.0),
                gustMs = weather.get("wind_gusts_10m", t, 0.0..150.0),
            )
        }
        val daily = Table(weatherRoot, "daily")
        val sun = daily.times.keys.mapNotNull { t ->
            val rise = daily.get("sunrise", t)?.toLong()
            val set = daily.get("sunset", t)?.toLong()
            // The day comes from sunrise itself: unixtime day stamps are easy to misread by one day.
            if (rise == null || set == null || set <= rise) null else SunTimes(LocalTime.epochDay(rise), rise, set)
        }
        return SpotForecast(fetchedAt, hours, sun, problems = bad)
    }

    private class Table(root: JsonObject?, section: String) {
        private val data = root?.get(section) as? JsonObject
        val times: Map<Long, Int> = (data?.get("time") as? JsonArray).orEmpty()
            .mapIndexedNotNull { i, v -> v.jsonPrimitive.longOrNull?.let { it to i } }.toMap()

        fun get(name: String, time: Long, valid: ClosedRange<Double>? = null): Double? {
            val i = times[time] ?: return null
            val v = (data?.get(name) as? JsonArray)?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: return null
            return v.takeIf { !it.isNaN() && (valid == null || it in valid) }
        }
    }
}
