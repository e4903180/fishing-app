package fishapp.core.spot

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
enum class TideKind { HIGH, LOW }

/** [heightM] is relative to mean sea level, both for the model and for the CWA table. */
@Serializable
data class TideEvent(val time: Long, val kind: TideKind, val heightM: Double?)

object Tides {
    /**
     * Turning points of an hourly sea-level curve, refined with a parabola through the three nearest hours.
     * Gaps in the data never produce an event.
     */
    fun fromSeaLevel(hours: List<HourForecast>): List<TideEvent> {
        val h = hours.sortedBy { it.time }
        val out = mutableListOf<TideEvent>()
        for (i in 1 until h.size - 1) {
            if (h[i].time - h[i - 1].time != 3600L || h[i + 1].time - h[i].time != 3600L) continue
            val a = h[i - 1].seaLevelM ?: continue
            val b = h[i].seaLevelM ?: continue
            val c = h[i + 1].seaLevelM ?: continue
            val kind = when {
                b > a && b >= c -> TideKind.HIGH
                b < a && b <= c -> TideKind.LOW
                else -> continue
            }
            val shift = 0.5 * (a - c) / (a - 2 * b + c)
            out += TideEvent(h[i].time + (shift * 3600).toLong(), kind, b - 0.25 * (a - c) * shift)
        }
        return out
    }
}

/**
 * Central Weather Administration tide table, dataset F-A0021-001 (next month, updated daily).
 * Needs tony's key (docs/setup-cwa-key.md). Field names follow a public client of the same API and have
 * not been run against the live service yet, so anything unexpected yields an empty list, never a guess.
 */
object CwaTides {
    fun url(key: String, district: String) =
        "https://opendata.cwa.gov.tw/api/v1/rest/datastore/F-A0021-001?Authorization=${encode(key)}&format=JSON&LocationName=${encode(district)}"

    fun parse(body: String, district: String): List<TideEvent> {
        val root = try { Json.parseToJsonElement(body) } catch (e: IllegalArgumentException) { return emptyList() }
        val forecasts = root.at("records").at("TideForecasts") as? JsonArray ?: return emptyList()
        // Exact match: a neighbouring district's tide must not be shown under this spot's name.
        val location = forecasts.map { it.at("Location") }.firstOrNull { it.at("LocationName").text() == district } ?: return emptyList()
        val days = location.at("TimePeriods").at("Daily") as? JsonArray ?: return emptyList()
        return days.flatMap { (it.at("Time") as? JsonArray).orEmpty() }.mapNotNull { t ->
            val time = t.at("DateTime").text()?.let(LocalTime::parseIso)
            val kind = when (t.at("Tide").text()) { "滿潮" -> TideKind.HIGH; "乾潮" -> TideKind.LOW; else -> null }
            if (time == null || kind == null) null
            else TideEvent(time, kind, t.at("TideHeights").at("AboveLocalMSL").text()?.toDoubleOrNull()?.div(100))
        }.sortedBy { it.time }
    }

    private fun JsonElement?.at(key: String): JsonElement? = (this as? JsonObject)?.get(key)
    private fun JsonElement?.text(): String? = try { this?.jsonPrimitive?.contentOrNull } catch (e: IllegalArgumentException) { null }

    private fun encode(s: String): String = s.encodeToByteArray().joinToString("") { b ->
        val c = (b.toInt() and 0xff)
        if (c.toChar().let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_.~" }) c.toChar().toString()
        else "%" + c.toString(16).uppercase().padStart(2, '0')
    }
}
