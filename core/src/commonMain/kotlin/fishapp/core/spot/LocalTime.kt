package fishapp.core.spot

/** Taiwan is UTC+8 with no daylight saving, so a fixed offset is enough and keeps core free of a date library. */
object LocalTime {
    const val OFFSET = 8 * 3600L
    const val DAY = 86_400L

    data class Date(val year: Int, val month: Int, val day: Int)

    fun epochDay(epochSec: Long): Long = (epochSec + OFFSET).floorDiv(DAY)

    fun startOfDay(epochDay: Long): Long = epochDay * DAY - OFFSET

    /** Civil-from-days (Howard Hinnant's algorithm). */
    fun date(epochDay: Long): Date {
        val z = epochDay + 719468
        val era = z.floorDiv(146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Date((yoe + era * 400 + if (m <= 2) 1 else 0).toInt(), m, d)
    }

    fun epochDay(d: Date): Long {
        val y = if (d.month <= 2) d.year - 1L else d.year.toLong()
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (if (d.month > 2) d.month - 3 else d.month + 9) + 2) / 5 + d.day - 1
        return era * 146097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719468
    }

    /** yyyy-MM-dd to epoch day, or null when it is not a real date. */
    fun parseDate(s: String): Long? {
        val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})").matchEntire(s) ?: return null
        val (y, mo, d) = m.destructured
        val date = Date(y.toInt(), mo.toInt(), d.toInt())
        if (date.month !in 1..12 || date.day !in 1..31) return null
        return epochDay(date).takeIf { date(it) == date }
    }

    /** ISO timestamp with an explicit offset, e.g. 2026-12-30T01:14:00+08:00. */
    fun parseIso(s: String): Long? {
        val m = Regex("(\\d{4}-\\d{2}-\\d{2})T(\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})").matchEntire(s) ?: return null
        val (d, h, mi, sec, off) = m.destructured
        val day = parseDate(d) ?: return null
        if (h.toInt() > 23 || mi.toInt() > 59) return null
        val offset = if (off == "Z") 0L else (if (off[0] == '-') -1 else 1) * (off.substring(1, 3).toLong() * 3600 + off.substring(4, 6).toLong() * 60)
        return day * DAY + h.toLong() * 3600 + mi.toLong() * 60 + (sec.toLongOrNull() ?: 0) - offset
    }

    fun hhmm(epochSec: Long): String {
        val s = (epochSec + OFFSET).mod(DAY)
        return pad(s / 3600) + ":" + pad(s % 3600 / 60)
    }

    fun monthDay(epochDay: Long): String = date(epochDay).let { "${it.month}/${it.day}" }

    fun iso(epochDay: Long): String = date(epochDay).let { "${it.year}-${pad(it.month.toLong())}-${pad(it.day.toLong())}" }

    private fun pad(v: Long) = v.toString().padStart(2, '0')
}
