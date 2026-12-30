package fishapp.core.species

import kotlinx.serialization.Serializable

/** One ranked guess from one recogniser (e.g. "bioclip", "fishial", "claude"). */
@Serializable
data class Candidate(val scientificName: String, val score: Double)

@Serializable
data class FusedCandidate(
    val scientificName: String,
    /** Rank-fusion score. Only good for ordering: it does not say how sure the recognisers are. */
    val score: Double,
    val votes: Int,
    /** Weighted mean of the recognisers' own scores (0..1); a recogniser that did not list it counts as 0. */
    val confidence: Double = 0.0,
)

object SpeciesRanking {
    /** Standard reciprocal-rank-fusion constant. */
    const val RRF_K = 60.0

    /**
     * Merges ranked lists from several recognisers with reciprocal rank fusion.
     * When [allowed] is given (the regional species list, ADR-002), names outside it are dropped.
     * [weights] lets measurement decide how much each layer counts; missing sources weigh 1.
     */
    fun fuse(
        rankings: Map<String, List<Candidate>>,
        allowed: Set<String>? = null,
        weights: Map<String, Double> = emptyMap(),
    ): List<FusedCandidate> {
        val allowedNorm = allowed?.map(::normalize)?.toSet()
        val score = mutableMapOf<String, Double>()
        val votes = mutableMapOf<String, Int>()
        val confidence = mutableMapOf<String, Double>()
        val display = mutableMapOf<String, String>()
        val totalWeight = rankings.keys.sumOf { weights[it] ?: 1.0 }
        for ((source, list) in rankings) {
            val w = weights[source] ?: 1.0
            list.sortedByDescending { it.score }
                .filter { allowedNorm == null || normalize(it.scientificName) in allowedNorm }
                .distinctBy { normalize(it.scientificName) }
                .forEachIndexed { rank, c ->
                    val key = normalize(c.scientificName)
                    display.getOrPut(key) { c.scientificName.trim() }
                    score[key] = (score[key] ?: 0.0) + w / (RRF_K + rank + 1)
                    votes[key] = (votes[key] ?: 0) + 1
                    if (totalWeight > 0) confidence[key] = (confidence[key] ?: 0.0) + w * c.score / totalWeight
                }
        }
        return score.entries
            .map { FusedCandidate(display.getValue(it.key), it.value, votes.getValue(it.key), confidence[it.key] ?: 0.0) }
            .sortedWith(compareByDescending<FusedCandidate> { it.score }.thenBy { it.scientificName })
    }

    fun normalize(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()
}

/** What the app shows. "Not sure" is a first-class answer (lesson: stable beats a few % more). */
sealed interface SpeciesDecision {
    data class Confident(val species: String) : SpeciesDecision
    data class Ambiguous(val options: List<String>) : SpeciesDecision
    data object Unknown : SpeciesDecision

    companion object {
        /** Measured on open photos; see docs/benchmarks/. */
        const val DEFAULT_MIN_CONFIDENCE = 0.8

        /**
         * Confident only if the recognisers' own confidence in the top candidate reaches [minConfidence].
         * Otherwise the user picks from the top [maxOptions]. Rank-fusion scores cannot be used here:
         * first and second place always differ by about 1.6 %, however sure the recogniser is.
         */
        fun from(fused: List<FusedCandidate>, minConfidence: Double = DEFAULT_MIN_CONFIDENCE, maxOptions: Int = 3): SpeciesDecision {
            if (fused.isEmpty()) return Unknown
            return if (fused[0].confidence >= minConfidence) Confident(fused[0].scientificName)
            else Ambiguous(fused.take(maxOptions).map { it.scientificName })
        }
    }
}
