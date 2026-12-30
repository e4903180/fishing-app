package fishapp.core

import fishapp.core.api.AnalyzeResponse
import fishapp.core.measure.FishLength
import fishapp.core.measure.Px
import fishapp.core.measure.ReferenceScale
import fishapp.core.measure.Scale
import fishapp.core.measure.ScaleProblem
import fishapp.core.measure.ScaleResult
import fishapp.core.species.FusedCandidate
import fishapp.core.species.SpeciesDecision
import fishapp.core.species.SpeciesRanking
import fishapp.core.weight.LengthWeightTable

sealed interface LengthResult {
    data class Measured(val mm: Double, val scale: Scale) : LengthResult
    /** No usable reference: the app asks the user to pick one or retake (ADR-003). */
    data class NeedsReference(val problem: ScaleProblem?) : LengthResult
    data object FishNotFound : LengthResult
}

data class CatchResult(
    val candidates: List<FusedCandidate>,
    val species: SpeciesDecision,
    val length: LengthResult,
    /** Null when there is no length or no total-length coefficients for the top species. */
    val weightGrams: Double?,
)

/** Settings that change results. The bench prints them as the report's Config line. */
data class AnalysisConfig(
    val sourceWeights: Map<String, Double> = emptyMap(),
    val minConfidence: Double = SpeciesDecision.DEFAULT_MIN_CONFIDENCE,
    val maxOptions: Int = 3,
) {
    fun describe(): String =
        "weights={${sourceWeights.entries.sortedBy { it.key }.joinToString { "${it.key}=${it.value}" }}} minConfidence=$minConfidence maxOptions=$maxOptions " +
            "markerMinSidePx=${ReferenceScale.MIN_MARKER_SIDE_PX} markerMaxSideRatio=${ReferenceScale.MAX_SIDE_RATIO} markerSkew=sides+diagonals"
}

/** The one entry point the app and the bench both call, so they cannot diverge. */
class CatchAnalyzer(
    private val regionalSpecies: Set<String>?,
    private val lengthWeight: LengthWeightTable,
    val config: AnalysisConfig = AnalysisConfig(),
) {
    fun analyze(response: AnalyzeResponse): CatchResult {
        val fused = SpeciesRanking.fuse(response.rankings, regionalSpecies, config.sourceWeights)
        val decision = SpeciesDecision.from(fused, config.minConfidence, config.maxOptions)
        val length = lengthOf(response)
        val top = (decision as? SpeciesDecision.Confident)?.species
        val weight = if (length is LengthResult.Measured && top != null) {
            lengthWeight[top]?.weightGramsFromTotalLength(length.mm)
        } else null
        return CatchResult(fused, decision, length, weight)
    }

    /**
     * The user picked [species] (from an Ambiguous decision, or to correct a wrong one).
     * Their choice becomes Confident and the weight is recomputed for it.
     */
    fun choose(result: CatchResult, species: String): CatchResult {
        val weight = (result.length as? LengthResult.Measured)?.let { lengthWeight[species]?.weightGramsFromTotalLength(it.mm) }
        return result.copy(species = SpeciesDecision.Confident(species), weightGrams = weight)
    }

    private fun lengthOf(r: AnalyzeResponse): LengthResult {
        val ends = r.fishEndpoints ?: return LengthResult.FishNotFound
        val snout = Px(ends.snoutX, ends.snoutY)
        val tail = Px(ends.tailX, ends.tailY)
        if (snout.distanceTo(tail) < FishLength.MIN_FISH_PX) return LengthResult.FishNotFound
        val ref = r.reference ?: return LengthResult.NeedsReference(null)
        if (ref.mm <= 0.0) return LengthResult.NeedsReference(null)
        val p = ref.points
        val scale = when (ref.kind) {
            "aruco" -> {
                if (p.size != 8) return LengthResult.NeedsReference(null)
                ReferenceScale.fromSquareMarker((0 until 4).map { Px(p[2 * it], p[2 * it + 1]) }, ref.mm)
            }
            "ruler" -> {
                if (p.size != 4) return LengthResult.NeedsReference(null)
                ReferenceScale.fromRuler(Px(p[0], p[1]), Px(p[2], p[3]), ref.mm)
            }
            else -> return LengthResult.NeedsReference(null)
        }
        return when (scale) {
            is ScaleResult.Rejected -> LengthResult.NeedsReference(scale.problem)
            is ScaleResult.Ok -> LengthResult.Measured(
                FishLength.mm(snout, tail, scale.scale),
                scale.scale,
            )
        }
    }
}
