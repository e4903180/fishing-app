package fishapp.core.weight

import kotlin.math.pow

/** Which length a FishBase length-weight relationship was fitted on. */
enum class LengthType { TL, FL, SL }

/**
 * W = a * L^b with W in grams and L in centimetres (FishBase convention).
 * Coefficients come from FishBase, which is licensed for non-commercial use only.
 */
data class LengthWeightParams(
    val scientificName: String,
    val a: Double,
    val b: Double,
    val lengthType: LengthType,
    val source: String,
) {
    init {
        require(a > 0.0) { "a must be positive" }
        require(b in 2.0..4.0) { "b=$b is outside the plausible 2..4 range for fish" }
    }

    fun weightGrams(lengthCm: Double): Double {
        require(lengthCm > 0.0) { "lengthCm must be positive" }
        return a * lengthCm.pow(b)
    }

    /**
     * Weight for a measured total length (snout to tail tip, what the app measures).
     * Null when the coefficients were fitted on fork or standard length: feeding them a total
     * length overestimates the weight, and there is no per-species conversion to TL yet.
     */
    fun weightGramsFromTotalLength(totalLengthMm: Double): Double? =
        if (lengthType == LengthType.TL) weightGrams(totalLengthMm / 10.0) else null
}

class LengthWeightTable(private val bySpecies: Map<String, LengthWeightParams>) {
    operator fun get(scientificName: String): LengthWeightParams? = bySpecies[normalize(scientificName)]
    val size: Int get() = bySpecies.size

    companion object {
        /**
         * Parses CSV with header `scientific_name,a,b,length_type,source`.
         * Blank lines and lines starting with `#` are ignored.
         */
        fun parseCsv(text: String): LengthWeightTable {
            val rows = text.removePrefix("\uFEFF").lineSequence() // Excel writes a BOM
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .toList()
            require(rows.isNotEmpty()) { "empty CSV" }
            val header = rows.first().split(',').map { it.trim() }
            require(header == listOf("scientific_name", "a", "b", "length_type", "source")) { "unexpected header: $header" }
            val map = rows.drop(1).mapIndexed { i, line ->
                val c = line.split(',', limit = 5).map { it.trim() }
                require(c.size == 5) { "line ${i + 2}: expected 5 columns" }
                LengthWeightParams(c[0], c[1].toDouble(), c[2].toDouble(), LengthType.valueOf(c[3]), c[4])
            }.associateBy { normalize(it.scientificName) }
            return LengthWeightTable(map)
        }

        fun normalize(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()
    }
}
