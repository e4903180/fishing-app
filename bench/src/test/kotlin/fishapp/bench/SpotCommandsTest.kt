package fishapp.bench

import fishapp.core.spot.AccessStatus
import fishapp.core.spot.SpotCatalog
import fishapp.core.spot.TideEvent
import fishapp.core.spot.TideKind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpotCommandsTest {
    private fun repoFile(path: String) = File("../$path").takeIf { it.exists() } ?: File(path)

    /** The file the app ships must load, and every danger zone or blocked spot must explain itself. */
    @Test fun shippedCatalogIsValid() {
        val c = SpotCatalog.parse(repoFile("androidApp/src/main/assets/spots-north-tw.json").readText())
        assertTrue(c.spots.size >= 30)
        c.spots.forEach { assertTrue(it.lat in 24.8..25.35 && it.lon in 120.9..122.05, it.id) }
        c.spots.filter { it.access.status == AccessStatus.PROHIBITED }.forEach { assertTrue(it.access.note.isNotBlank(), it.id) }
    }

    @Test fun shippedTideTruthParses() {
        val t = readTideTruth(repoFile("docs/benchmarks/tide-truth-2026-12-30.csv").readText())
        assertEquals(setOf("新北市瑞芳區", "新北市萬里區"), t.map { it.district }.toSet())
        // High and low must alternate; a typing slip in the table would break this.
        t.groupBy { it.district }.values.forEach { rows ->
            rows.zipWithNext().forEach { (a, b) -> assertTrue(a.event.time < b.event.time && a.event.kind != b.event.kind, "$b") }
        }
    }

    @Test fun tideScore() {
        val truth = listOf(TideEvent(0, TideKind.HIGH, 0.5), TideEvent(22_000, TideKind.LOW, -0.5))
        val s = scoreTides(truth, listOf(TideEvent(600, TideKind.HIGH, 0.4), TideEvent(100_000, TideKind.LOW, -0.5)))
        assertEquals(1, s.matched)
        assertEquals(10.0, s.medianMinutes)
        assertEquals(10.0, s.medianHeightCm!!, 1e-6)
        assertNull(scoreTides(truth, emptyList()).medianMinutes)
    }
}
