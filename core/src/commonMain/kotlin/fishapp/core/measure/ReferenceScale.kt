package fishapp.core.measure

import kotlin.math.abs

/** How the pixel-to-millimetre scale of a photo was obtained (ADR-003). */
enum class ScaleSource { ARUCO_CARD, RULER, USER_ENTERED }

/** Millimetres per pixel on the plane of the reference object. */
data class Scale(val mmPerPixel: Double, val source: ScaleSource) {
    init {
        require(mmPerPixel > 0.0 && mmPerPixel.isFinite()) { "mmPerPixel must be positive, was $mmPerPixel" }
    }
}

/** Why a scale could not be derived. The app then asks the user instead of guessing. */
enum class ScaleProblem { MARKER_TOO_SKEWED, MARKER_TOO_SMALL, RULER_POINTS_TOO_CLOSE }

sealed interface ScaleResult {
    data class Ok(val scale: Scale) : ScaleResult
    data class Rejected(val problem: ScaleProblem) : ScaleResult
}

object ReferenceScale {
    /** Below this many pixels per side, a 1-pixel corner error is already > 2 % length error. */
    const val MIN_MARKER_SIDE_PX = 50.0

    /**
     * Longest / shortest side, and longer / shorter diagonal, of the detected marker above
     * which the photo is too oblique for a single scale factor to be trusted. Both are needed:
     * a tilt along the marker's diagonal gives a rhombus, whose four sides stay equal.
     */
    const val MAX_SIDE_RATIO = 1.15

    /**
     * Scale from the four corners of a square marker (ArUco card), in detection order
     * (clockwise or counter-clockwise, as OpenCV returns them).
     */
    fun fromSquareMarker(corners: List<Px>, sideMm: Double): ScaleResult {
        require(corners.size == 4) { "A square marker has 4 corners, got ${corners.size}" }
        require(sideMm > 0.0) { "sideMm must be positive" }
        val sides = (0 until 4).map { corners[it].distanceTo(corners[(it + 1) % 4]) }
        val shortest = sides.min()
        val longest = sides.max()
        if (shortest < MIN_MARKER_SIDE_PX) return ScaleResult.Rejected(ScaleProblem.MARKER_TOO_SMALL)
        val diagonals = listOf(corners[0].distanceTo(corners[2]), corners[1].distanceTo(corners[3]))
        val skew = maxOf(longest / shortest, diagonals.max() / diagonals.min())
        if (!(skew <= MAX_SIDE_RATIO)) return ScaleResult.Rejected(ScaleProblem.MARKER_TOO_SKEWED)
        return ScaleResult.Ok(Scale(sideMm / sides.average(), ScaleSource.ARUCO_CARD))
    }

    /** Scale from two points on a ruler that are [mmBetween] millimetres apart. */
    fun fromRuler(a: Px, b: Px, mmBetween: Double, source: ScaleSource = ScaleSource.RULER): ScaleResult {
        require(mmBetween > 0.0) { "mmBetween must be positive" }
        val px = a.distanceTo(b)
        if (px < MIN_MARKER_SIDE_PX) return ScaleResult.Rejected(ScaleProblem.RULER_POINTS_TOO_CLOSE)
        return ScaleResult.Ok(Scale(mmBetween / px, source))
    }
}

object FishLength {
    /** Snout and tail closer than this are the same point: no fish was located. */
    const val MIN_FISH_PX = 1.0

    /** Straight-line length between snout tip and tail tip, in millimetres. */
    fun mm(snout: Px, tail: Px, scale: Scale): Double = snout.distanceTo(tail) * scale.mmPerPixel
}

/** Relative error of an estimate against the truth, e.g. 0.05 for 5 %. */
fun relativeError(estimate: Double, truth: Double): Double {
    require(truth != 0.0) { "truth must be non-zero" }
    return abs(estimate - truth) / abs(truth)
}

