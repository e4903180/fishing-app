package fishapp.core

import fishapp.core.measure.FishLength
import fishapp.core.measure.Px
import fishapp.core.measure.ReferenceScale
import fishapp.core.measure.ScaleProblem
import fishapp.core.measure.ScaleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class MeasureTest {
    private val square200 = listOf(Px(100.0, 100.0), Px(300.0, 100.0), Px(300.0, 300.0), Px(100.0, 300.0))

    @Test fun squareMarkerGivesScale() {
        val r = assertIs<ScaleResult.Ok>(ReferenceScale.fromSquareMarker(square200, 50.0))
        assertEquals(0.25, r.scale.mmPerPixel, 1e-9)
        // 1200 px fish at 0.25 mm/px = 300 mm
        assertEquals(300.0, FishLength.mm(Px(0.0, 500.0), Px(1200.0, 500.0), r.scale), 1e-9)
    }

    @Test fun skewedMarkerIsRejected() {
        val skewed = listOf(Px(0.0, 0.0), Px(200.0, 0.0), Px(200.0, 140.0), Px(0.0, 140.0))
        val r = assertIs<ScaleResult.Rejected>(ReferenceScale.fromSquareMarker(skewed, 50.0))
        assertEquals(ScaleProblem.MARKER_TOO_SKEWED, r.problem)
    }

    @Test fun markerTiltedAlongItsDiagonalIsRejected() {
        // A 45-degree tilt along the diagonal: a rhombus with four equal sides, but the scale is off by 15 %+.
        val rhombus = listOf(Px(0.0, 141.0), Px(100.0, 0.0), Px(200.0, 141.0), Px(100.0, 282.0))
        val r = assertIs<ScaleResult.Rejected>(ReferenceScale.fromSquareMarker(rhombus, 50.0))
        assertEquals(ScaleProblem.MARKER_TOO_SKEWED, r.problem)
    }

    @Test fun rotatedButFlatMarkerIsAccepted() {
        val diamond = listOf(Px(0.0, 100.0), Px(100.0, 0.0), Px(200.0, 100.0), Px(100.0, 200.0))
        assertIs<ScaleResult.Ok>(ReferenceScale.fromSquareMarker(diamond, 50.0))
    }

    @Test fun tinyMarkerIsRejected() {
        val tiny = listOf(Px(0.0, 0.0), Px(20.0, 0.0), Px(20.0, 20.0), Px(0.0, 20.0))
        assertEquals(ScaleProblem.MARKER_TOO_SMALL, assertIs<ScaleResult.Rejected>(ReferenceScale.fromSquareMarker(tiny, 50.0)).problem)
    }

    @Test fun rulerScale() {
        val r = assertIs<ScaleResult.Ok>(ReferenceScale.fromRuler(Px(0.0, 0.0), Px(0.0, 400.0), 100.0))
        assertEquals(0.25, r.scale.mmPerPixel, 1e-9)
    }
}
