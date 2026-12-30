package fishapp.core

import fishapp.core.spot.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpotTest {
    private val source = mapOf("s" to RuleSource("t", "https://example.org", "2026-12-30"))
    private val rock = Spot("r", "R", "新北市貢寮區", "東北角", SpotKind.ROCK, 25.0, 122.0, Access(AccessStatus.UNKNOWN, ""), "岩岸",
        DangerZone("Z", ZoneRule.NORTHEAST, "s"))
    private val harbor = rock.copy(id = "h", kind = SpotKind.HARBOR, access = Access(AccessStatus.DESIGNATED, "", "s"), dangerZone = null)
    private val catalog = SpotCatalog("v", source, listOf(rock, harbor), listOf(
        SeasonalSpecies("黑毛", "Girella punctata", listOf(SpotKind.ROCK), listOf(11, 12, 1), listOf(FishingMethod.FLOAT), source = "s"),
        SeasonalSpecies("夏", "Aestas", listOf(SpotKind.ROCK), listOf(7), listOf(FishingMethod.FLOAT), source = "s"),
    ))
    private val analyzer = SpotAnalyzer(catalog)
    private val day = LocalTime.parseDate("2026-12-30")!!
    private val noon = LocalTime.startOfDay(day) + 12 * 3600
    private val sun = SunTimes(day, noon - 6 * 3600, noon + 5 * 3600)
    private val calm = HourForecast(noon, waveHeightM = 0.5, waveDirectionDeg = 40.0, wavePeriodS = 5.0, seaLevelM = 0.0,
        weatherCode = 1, windMs = 3.0, windDirectionDeg = 30.0, gustMs = 5.0, visibilityM = 20000.0, rainMm = 0.0)

    private fun level(h: HourForecast, stale: Boolean = false, spot: Spot = rock) = analyzer.assess(h, spot, stale, sun).level

    @Test fun calmDaylightHasNoFlag() = assertEquals(SeaLevel.NO_FLAG, level(calm))

    @Test fun everyMissingSafetyFieldIsUnknown() {
        listOf(calm.copy(waveHeightM = null), calm.copy(wavePeriodS = null), calm.copy(windMs = null),
            calm.copy(gustMs = null), calm.copy(weatherCode = null)).forEach { assertEquals(SeaLevel.UNKNOWN, level(it), "$it") }
    }

    @Test fun dangerWinsOverMissingAndStaleData() {
        assertEquals(SeaLevel.DANGER, level(HourForecast(noon, waveHeightM = 3.0), stale = true))
        assertEquals(SeaLevel.UNKNOWN, level(calm, stale = true))
    }

    @Test fun swellLimitFollowsTheCwaAlert() {
        assertEquals(SeaLevel.DANGER, level(calm.copy(waveHeightM = 1.5, wavePeriodS = 8.0)))
        assertEquals(SeaLevel.CAUTION, level(calm.copy(waveHeightM = 1.4, wavePeriodS = 8.0)))
        assertEquals(SeaLevel.CAUTION, level(calm.copy(waveHeightM = 1.9, wavePeriodS = 7.9)))
        assertEquals(SeaLevel.DANGER, level(calm.copy(waveHeightM = 2.0, wavePeriodS = 5.0)))
        assertEquals(SeaLevel.CAUTION, level(calm.copy(waveHeightM = 0.3, wavePeriodS = 12.0)))
    }

    @Test fun windThunderAndDark() {
        assertEquals(SeaLevel.CAUTION, level(calm.copy(windMs = 10.8)))
        assertEquals(SeaLevel.DANGER, level(calm.copy(windMs = 17.2)))
        assertEquals(SeaLevel.DANGER, level(calm.copy(gustMs = 20.8)))
        assertEquals(SeaLevel.DANGER, level(calm.copy(weatherCode = 95)))
        assertEquals(SeaLevel.CAUTION, level(calm.copy(time = noon + 5 * 3600)))
    }

    @Test fun legalClosureIsNamed() {
        val storm = calm.copy(waveHeightM = 6.0, windMs = 17.2)
        assertTrue(analyzer.assess(storm, rock, false, sun).reasons.first().contains("禁止進入"))
        assertFalse(analyzer.assess(storm.copy(windMs = 17.1), rock, false, sun).reasons.any { it.contains("禁止進入") })
    }

    @Test fun emptyForecastIsUnknownForEveryRemainingHour() {
        val r = analyzer.analyze(rock, SpotForecast(noon, emptyList()), noon)
        assertEquals(3, r.days.size)
        assertEquals(listOf(12, 24, 24), r.days.map { it.hours.size })
        assertTrue(r.days.all { d -> d.windows.single().level == SeaLevel.UNKNOWN && d.methods.isEmpty() })
    }

    @Test fun gapSplitsWindowsAndPastHoursAreDropped() {
        val hours = (0 until 24).filter { it != 15 }.map { calm.copy(time = noon + (it - 12) * 3600L) }
        val d = analyzer.analyze(rock, SpotForecast(noon, hours, listOf(sun)), noon + 60).days.first()
        assertEquals(listOf(SeaLevel.NO_FLAG, SeaLevel.UNKNOWN, SeaLevel.NO_FLAG, SeaLevel.CAUTION), d.windows.map { it.level })
        assertEquals(noon, d.windows.first().start)
        assertEquals(noon + 3 * 3600, d.windows.first().end)
    }

    @Test fun staleOrFutureFetchTime() {
        val f = SpotForecast(noon, listOf(calm), listOf(sun))
        assertFalse(analyzer.analyze(rock, f, noon + 6 * 3600).stale)
        assertTrue(analyzer.analyze(rock, f, noon + 6 * 3600 + 1).stale)
        assertTrue(analyzer.analyze(rock, f, noon - 3600).stale)
    }

    @Test fun blockedSpotsGetNoMethods() {
        val f = SpotForecast(noon, listOf(calm), listOf(sun))
        assertTrue(analyzer.analyze(rock, f, noon).days.first().methods.isNotEmpty())
        val banned = rock.copy(access = Access(AccessStatus.PROHIBITED, "", "s"))
        assertTrue(analyzer.analyze(banned, f, noon).days.first().methods.isEmpty())
    }

    @Test fun seasonGearAndOldRule() {
        val r = analyzer.analyze(rock, SpotForecast(noon, listOf(calm)), noon)
        assertEquals(listOf("黑毛"), r.species.map { it.commonName })
        assertTrue(r.gear.single().contains("依公告，這個月份"))
        val later = noon + 200 * LocalTime.DAY
        assertTrue(analyzer.analyze(harbor, SpotForecast(later, emptyList()), later).access.any { it.contains("超過半年") })
        assertFalse(analyzer.analyze(harbor, SpotForecast(noon, emptyList()), noon).access.any { it.contains("超過半年") })
    }

    @Test fun tideTurningPointsFromHourlyCurve() {
        // 12 h cycle, high at 13:20.
        val high = noon + 80 * 60
        val curve = (-12..12).map { HourForecast(noon + it * 3600L, seaLevelM = 0.4 * cos(2 * PI * (noon + it * 3600L - high) / (12 * 3600))) }
        val t = Tides.fromSeaLevel(curve)
        val nearest = t.first { it.time in noon..noon + 3 * 3600 }
        assertEquals(TideKind.HIGH, nearest.kind)
        assertTrue(kotlin.math.abs(nearest.time - high) < 180, "${nearest.time - high}")
        assertEquals(0.4, nearest.heightM!!, 0.01)
        assertEquals(t.size, t.zipWithNext().count { (a, b) -> a.kind != b.kind } + 1)
        assertTrue(Tides.fromSeaLevel(curve.filter { it.time !in noon..noon + 2 * 3600 }).none { it.time in noon..noon + 2 * 3600 })
    }

    @Test fun openMeteoMergeKeepsNullsAndUsesLongestPeriod() {
        val marine = """{"hourly":{"time":[$noon,${noon + 3600}],"wave_height":[1.2,null],"wave_period":[6.0,6.1],"swell_wave_period":[9.5,null],"sea_level_height_msl":[-0.2,99]}}"""
        val weather = """{"hourly":{"time":[$noon],"wind_speed_10m":[4.0],"weather_code":[3]},"daily":{"time":[${noon - 43200}],"sunrise":[${sun.sunrise}],"sunset":[${sun.sunset}]}}"""
        val f = OpenMeteo.merge(marine, weather, noon)
        assertEquals(2, f.hours.size)
        assertEquals(9.5, f.hours[0].wavePeriodS)
        assertEquals(4.0, f.hours[0].windMs)
        assertNull(f.hours[0].gustMs)
        assertNull(f.hours[1].waveHeightM)
        assertNull(f.hours[1].seaLevelM)
        assertEquals(sun, f.sun.single())
        assertTrue(f.problems.isEmpty())
    }

    @Test fun openMeteoErrorsAreReported() {
        val f = OpenMeteo.merge("""{"error":true,"reason":"limit"}""", "<html>", noon)
        assertTrue(f.hours.isEmpty())
        assertEquals(2, f.problems.size)
        assertTrue(f.problems[0].contains("limit"))
        assertTrue(OpenMeteo.merge(null, null, noon, listOf("海象：逾時")).problems.single().contains("逾時"))
    }

    @Test fun cwaTideTable() {
        // Shape taken from a public client's documentation; values from the CWA page for Ruifang.
        val body = """{"success":"true","records":{"TideForecasts":[{"Location":{"LocationId":"65000120","LocationName":"新北市瑞芳區","TimePeriods":{"Daily":[
            {"Date":"2026-12-30","TideRange":"中","Time":[
            {"DateTime":"2026-12-30T01:14:00+08:00","Tide":"滿潮","TideHeights":{"AboveLocalMSL":"2"}},
            {"DateTime":"2026-12-30T07:01:00+08:00","Tide":"乾潮","TideHeights":{"AboveLocalMSL":-58}},
            {"DateTime":"bad","Tide":"滿潮","TideHeights":{}}]}]}}}]}}"""
        val t = CwaTides.parse(body, "新北市瑞芳區")
        assertEquals(listOf("01:14", "07:01"), t.map { LocalTime.hhmm(it.time) })
        assertEquals(listOf<Double?>(0.02, -0.58), t.map { it.heightM })
        assertTrue(CwaTides.parse(body, "新北市貢寮區").isEmpty())
        assertTrue(CwaTides.parse("""{"records":[]}""", "x").isEmpty())
        assertTrue(CwaTides.parse("nope", "x").isEmpty())
        assertTrue(CwaTides.url("CWA-1", "基隆市").endsWith("LocationName=%E5%9F%BA%E9%9A%86%E5%B8%82"))
    }

    @Test fun officialTideReplacesModel() {
        val official = TideEvent(noon, TideKind.HIGH, 0.1)
        val r = analyzer.analyze(rock, SpotForecast(noon, listOf(calm), officialTides = listOf(official)), noon)
        assertEquals(TideSource.CWA, r.days[0].tideSource)
        assertEquals(TideSource.NONE, r.days[1].tideSource)
    }

    @Test fun userSpotsAddHideFavourite() {
        val u = assertNotNull(UserSpots().add(" 我的點 ", 25.1, 121.9, SpotKind.ROCK))
        assertEquals("我的點", u.custom.single().name)
        assertNull(u.add("x", 35.0, 139.0, SpotKind.ROCK))
        assertNull(u.add(" ", 25.1, 121.9, SpotKind.ROCK))
        assertEquals("user-2", u.add("b", 25.1, 121.9, SpotKind.ROCK)!!.custom.last().id)
        assertEquals(listOf("h", "user-1", "r"), u.toggleFavourite("h").visible(catalog).map { it.id })
        assertEquals(listOf("h"), u.remove("r").remove("user-1").visible(catalog).map { it.id })
    }

    @Test fun catalogRejectsBadData() {
        assertTrue(catalog.problems().isEmpty())
        val bad = catalog.copy(spots = listOf(rock, rock, harbor.copy(access = Access(AccessStatus.DESIGNATED, "", "nope"), lat = 50.0)))
        assertEquals(3, bad.problems().size)
        assertFailsWith<IllegalArgumentException> { SpotCatalog.parse("""{"version":"v","sources":{},"species":[],"spots":[{"id":"a","name":"a","district":"","area":"","kind":"ROCK","lat":25,"lon":122,"terrain":"","access":{"status":"LISTED","note":""}}]}""") }
    }

    @Test fun dates() {
        for (s in listOf("1970-01-01", "2024-02-29", "2026-12-31", "2027-03-01")) assertEquals(s, LocalTime.iso(LocalTime.parseDate(s)!!))
        assertEquals(0, LocalTime.parseDate("1970-01-01"))
        assertNull(LocalTime.parseDate("2026-02-30"))
        assertEquals(0, LocalTime.parseIso("1970-01-01T08:00:00+08:00"))
        assertContentEquals(listOf("北", "東北", "西北", "北"), listOf(0.0, 45.0, 315.0, 359.0).map(SeaText::direction))
    }
}
