package fishapp.core.measure

import kotlin.math.hypot

/** A point in image pixel coordinates (origin top-left). */
data class Px(val x: Double, val y: Double) {
    fun distanceTo(other: Px): Double = hypot(x - other.x, y - other.y)
}
