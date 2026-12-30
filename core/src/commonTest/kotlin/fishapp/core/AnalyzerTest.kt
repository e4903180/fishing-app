package fishapp.core

import fishapp.core.api.AnalyzeResponse
import fishapp.core.api.DetectedReference
import fishapp.core.api.Endpoints
import fishapp.core.species.Candidate
import fishapp.core.weight.LengthWeightTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AnalyzerTest {
    private val table = LengthWeightTable.parseCsv("scientific_name,a,b,length_type,source\nA a,0.01,3.0,TL,test")
    private val analyzer = CatchAnalyzer(null, table)
    private val rankings = mapOf("bioclip" to listOf(Candidate("A a", 0.9)))

    @Test fun fullResultWithAruco() {
        val r = analyzer.analyze(
            AnalyzeResponse(
                rankings = rankings,
                fishEndpoints = Endpoints(0.0, 0.0, 1200.0, 0.0),
                reference = DetectedReference("aruco", listOf(100.0, 100.0, 300.0, 100.0, 300.0, 300.0, 100.0, 300.0), 50.0),
            ),
        )
        val len = assertIs<LengthResult.Measured>(r.length)
        assertEquals(300.0, len.mm, 1e-9)
        assertEquals(0.01 * 30.0 * 30.0 * 30.0, r.weightGrams!!, 1e-9)
    }

    @Test fun noReferenceAsksUser() {
        val r = analyzer.analyze(AnalyzeResponse(rankings = rankings, fishEndpoints = Endpoints(0.0, 0.0, 10.0, 0.0)))
        assertIs<LengthResult.NeedsReference>(r.length)
        assertNull(r.weightGrams)
    }

    @Test fun noFish() = assertEquals(LengthResult.FishNotFound, analyzer.analyze(AnalyzeResponse(rankings = rankings)).length)

    @Test fun choosingASpeciesRecomputesWeight() {
        val r = analyzer.analyze(
            AnalyzeResponse(
                rankings = mapOf("x" to listOf(Candidate("B b", 1.0), Candidate("A a", 0.9)), "y" to listOf(Candidate("A a", 1.0), Candidate("B b", 0.9))),
                fishEndpoints = Endpoints(0.0, 0.0, 1200.0, 0.0),
                reference = DetectedReference("aruco", listOf(100.0, 100.0, 300.0, 100.0, 300.0, 300.0, 100.0, 300.0), 50.0),
            ),
        )
        assertIs<fishapp.core.species.SpeciesDecision.Ambiguous>(r.species)
        assertNull(r.weightGrams)
        val chosen = analyzer.choose(r, "A a")
        assertEquals(fishapp.core.species.SpeciesDecision.Confident("A a"), chosen.species)
        assertEquals(270.0, chosen.weightGrams!!, 1e-9)
    }

    private val marker = DetectedReference("aruco", listOf(100.0, 100.0, 300.0, 100.0, 300.0, 300.0, 100.0, 300.0), 50.0)

    @Test fun sameSnoutAndTailIsNoFishAndNeverCrashes() {
        val r = analyzer.analyze(AnalyzeResponse(rankings = rankings, fishEndpoints = Endpoints(5.0, 5.0, 5.0, 5.0), reference = marker))
        assertEquals(LengthResult.FishNotFound, r.length)
        assertNull(analyzer.choose(r, "A a").weightGrams)
    }

    @Test fun referenceWithoutASizeAsksUser() {
        val r = analyzer.analyze(
            AnalyzeResponse(rankings = rankings, fishEndpoints = Endpoints(0.0, 0.0, 1200.0, 0.0), reference = marker.copy(mm = 0.0)),
        )
        assertEquals(LengthResult.NeedsReference(null), r.length)
    }
}
