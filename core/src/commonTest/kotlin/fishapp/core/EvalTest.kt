package fishapp.core

import fishapp.core.eval.Compare
import fishapp.core.eval.Evaluate
import fishapp.core.eval.Prediction
import fishapp.core.eval.Truth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EvalTest {
    private val truth = listOf(
        Truth("1.jpg", "A a", lengthMm = 300.0),
        Truth("2.jpg", "B b", lengthMm = 200.0),
    )

    @Test fun topKAndErrors() {
        val m = Evaluate.metrics(
            truth,
            listOf(
                Prediction("1.jpg", listOf("A a"), lengthMm = 330.0),
                Prediction("2.jpg", listOf("C c", "x", "B b"), lengthMm = 200.0),
            ),
        )
        assertEquals(0.5, m.top1)
        assertEquals(1.0, m.top3)
        assertEquals(0.1, m.lengthP90RelErr!!, 1e-9)
    }

    @Test fun errorsCountAsMisses() {
        val m = Evaluate.metrics(truth, listOf(Prediction("1.jpg", listOf("A a")), Prediction("2.jpg", emptyList(), error = "timeout")))
        assertEquals(1, m.errors)
        assertEquals(0.5, m.top1)
    }

    @Test fun improvingOneButWorseningAnotherIsRejected() {
        val before = Evaluate.metrics(truth, listOf(Prediction("1.jpg", listOf("A a"), lengthMm = 300.0), Prediction("2.jpg", listOf("C c"), lengthMm = 200.0)))
        val after = Evaluate.metrics(truth, listOf(Prediction("1.jpg", listOf("A a"), lengthMm = 360.0), Prediction("2.jpg", listOf("B b"), lengthMm = 200.0)))
        val v = Compare.verdict(before, after)
        assertFalse(v.adopt, v.reason)
        assertTrue("length" in v.reason)
    }

    @Test fun measuringFewerLengthsIsWorse() {
        val both = listOf(Prediction("1.jpg", listOf("A a"), lengthMm = 330.0), Prediction("2.jpg", listOf("C c"), lengthMm = 200.0))
        val before = Evaluate.metrics(truth, both)
        val fewer = Evaluate.metrics(truth, listOf(both[0].copy(lengthMm = null), Prediction("2.jpg", listOf("B b"), lengthMm = 200.0)))
        val none = Evaluate.metrics(truth, both.map { it.copy(lengthMm = null) })
        assertFalse(Compare.verdict(before, fewer).adopt)
        assertTrue("lengthMedianRelErr" in Compare.verdict(before, none).reason)
    }

    @Test fun confidentAccuracyIgnoresPhotosWhereTheAppAsks() {
        val m = Evaluate.metrics(truth, listOf(Prediction("1.jpg", listOf("A a"), confident = true), Prediction("2.jpg", listOf("C c"), confident = false)))
        assertEquals(0.5, m.confidentShare)
        assertEquals(1.0, m.confidentAccuracy)
    }

    @Test fun percentileNearestRank() {
        assertEquals(3.0, Evaluate.percentile(listOf(5.0, 1.0, 3.0, 2.0, 4.0), 0.5))
        assertEquals(5.0, Evaluate.percentile(listOf(5.0, 1.0, 3.0, 2.0, 4.0), 0.9))
    }
}
