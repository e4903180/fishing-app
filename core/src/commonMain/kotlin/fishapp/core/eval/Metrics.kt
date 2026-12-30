package fishapp.core.eval

import fishapp.core.measure.relativeError
import fishapp.core.species.SpeciesRanking
import kotlinx.serialization.Serializable
import kotlin.math.ceil

/** One labelled test photo. Lengths in mm, weight in grams; null when not measured. */
@Serializable
data class Truth(val photo: String, val species: String, val lengthMm: Double? = null, val weightG: Double? = null)

/** What the pipeline produced for one photo. */
@Serializable
data class Prediction(
    val photo: String,
    val rankedSpecies: List<String>,
    val lengthMm: Double? = null,
    val weightG: Double? = null,
    val latencyMs: Long? = null,
    /** True when the app would show one species, false when it would ask the user. Null in old result files. */
    val confident: Boolean? = null,
    val error: String? = null,
)

@Serializable
data class Metrics(
    val photos: Int,
    val errors: Int,
    val top1: Double,
    val top3: Double,
    /** Share of photos where the app names one species without asking. */
    val confidentShare: Double?,
    /** How often that species is right. */
    val confidentAccuracy: Double?,
    val lengthMeasured: Int,
    val lengthMedianRelErr: Double?,
    val lengthP90RelErr: Double?,
    val weightMeasured: Int,
    val weightMedianRelErr: Double?,
    val latencyP50Ms: Long?,
    val latencyP90Ms: Long?,
)

/** The section-4 targets of research-01. Draft numbers; revisit with real data. */
@Serializable
data class Targets(
    val top1: Double = 0.80,
    val top3: Double = 0.95,
    val lengthMedianRelErr: Double = 0.03,
    val lengthP90RelErr: Double = 0.08,
    val weightMedianRelErr: Double = 0.15,
    val latencyP90Ms: Long = 10_000,
)

object Evaluate {
    fun metrics(truth: List<Truth>, predictions: List<Prediction>): Metrics {
        val byPhoto = predictions.associateBy { it.photo }
        val scored = truth.mapNotNull { t -> byPhoto[t.photo]?.let { t to it } }
        val ok = scored.filter { it.second.error == null }
        fun hit(t: Truth, p: Prediction, k: Int) =
            p.rankedSpecies.take(k).any { SpeciesRanking.normalize(it) == SpeciesRanking.normalize(t.species) }
        // Errors count as misses: a crash is not a free pass.
        val n = scored.size.coerceAtLeast(1)
        val lenErr = ok.mapNotNull { (t, p) -> if (t.lengthMm != null && p.lengthMm != null) relativeError(p.lengthMm, t.lengthMm) else null }
        val wErr = ok.mapNotNull { (t, p) -> if (t.weightG != null && p.weightG != null) relativeError(p.weightG, t.weightG) else null }
        val lat = ok.mapNotNull { it.second.latencyMs }
        val known = ok.filter { it.second.confident != null }
        val confident = known.filter { it.second.confident == true }
        return Metrics(
            photos = scored.size,
            errors = scored.size - ok.size,
            top1 = ok.count { (t, p) -> hit(t, p, 1) }.toDouble() / n,
            top3 = ok.count { (t, p) -> hit(t, p, 3) }.toDouble() / n,
            confidentShare = if (known.isEmpty()) null else confident.size.toDouble() / n,
            confidentAccuracy = if (confident.isEmpty()) null else confident.count { (t, p) -> hit(t, p, 1) }.toDouble() / confident.size,
            lengthMeasured = lenErr.size,
            lengthMedianRelErr = percentile(lenErr, 0.5),
            lengthP90RelErr = percentile(lenErr, 0.9),
            weightMeasured = wErr.size,
            weightMedianRelErr = percentile(wErr, 0.5),
            latencyP50Ms = percentile(lat.map { it.toDouble() }, 0.5)?.toLong(),
            latencyP90Ms = percentile(lat.map { it.toDouble() }, 0.9)?.toLong(),
        )
    }

    /** Nearest-rank percentile; null for an empty list. */
    fun percentile(values: List<Double>, q: Double): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val rank = ceil(q * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}

enum class Change { BETTER, SAME, WORSE, NOT_COMPARABLE }

data class MetricChange(val name: String, val before: Double?, val after: Double?, val change: Change)

data class Verdict(val changes: List<MetricChange>, val adopt: Boolean, val reason: String)

/**
 * The project rule from tony's lessons: a change that makes any metric worse is not adopted,
 * even if another one improves. [tolerance] absorbs noise (absolute, in the metric's own unit).
 * Losing a measurement (fewer lengths or weights, or a metric that disappears) counts as worse, so
 * skipping the hard photos never looks like progress. Latency counts only when p90 crosses the target.
 */
object Compare {
    fun verdict(before: Metrics, after: Metrics, tolerance: Double = 0.005, targets: Targets = Targets()): Verdict {
        val changes = listOf(
            higherIsBetter("top1", before.top1, after.top1, tolerance),
            higherIsBetter("top3", before.top3, after.top3, tolerance),
            higherIsBetter("confidentAccuracy", before.confidentAccuracy, after.confidentAccuracy, tolerance),
            higherIsBetter("lengthMeasured", before.lengthMeasured.toDouble(), after.lengthMeasured.toDouble(), 0.0),
            higherIsBetter("weightMeasured", before.weightMeasured.toDouble(), after.weightMeasured.toDouble(), 0.0),
            lowerIsBetter("lengthMedianRelErr", before.lengthMedianRelErr, after.lengthMedianRelErr, tolerance),
            lowerIsBetter("lengthP90RelErr", before.lengthP90RelErr, after.lengthP90RelErr, tolerance),
            lowerIsBetter("weightMedianRelErr", before.weightMedianRelErr, after.weightMedianRelErr, tolerance),
            lowerIsBetter("errors", before.errors.toDouble(), after.errors.toDouble(), 0.0),
            latency(before.latencyP90Ms, after.latencyP90Ms, targets.latencyP90Ms),
        )
        val worse = changes.filter { it.change == Change.WORSE }
        val better = changes.filter { it.change == Change.BETTER }
        return when {
            worse.isNotEmpty() -> Verdict(changes, false, "worse: ${worse.joinToString { it.name }}")
            better.isEmpty() -> Verdict(changes, false, "no metric improved")
            else -> Verdict(changes, true, "better: ${better.joinToString { it.name }}")
        }
    }

    private fun latency(b: Long?, a: Long?, target: Long): MetricChange {
        val c = when {
            b == null || a == null -> Change.NOT_COMPARABLE
            a > target && b <= target -> Change.WORSE
            else -> Change.SAME
        }
        return MetricChange("latencyP90Ms", b?.toDouble(), a?.toDouble(), c)
    }

    private fun higherIsBetter(name: String, b: Double?, a: Double?, tol: Double) = cmp(name, b, a, tol, higher = true)
    private fun lowerIsBetter(name: String, b: Double?, a: Double?, tol: Double) = cmp(name, b, a, tol, higher = false)

    private fun cmp(name: String, b: Double?, a: Double?, tol: Double, higher: Boolean): MetricChange {
        if (b != null && a == null) return MetricChange(name, b, a, Change.WORSE)
        if (b == null || a == null) return MetricChange(name, b, a, Change.NOT_COMPARABLE)
        val d = if (higher) a - b else b - a
        val c = when {
            d > tol -> Change.BETTER
            d < -tol -> Change.WORSE
            else -> Change.SAME
        }
        return MetricChange(name, b, a, c)
    }
}
