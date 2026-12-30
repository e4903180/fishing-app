package fishapp.core

import fishapp.core.species.Candidate
import fishapp.core.species.SpeciesDecision
import fishapp.core.species.SpeciesRanking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SpeciesTest {
    @Test fun fusionPrefersAgreement() {
        val fused = SpeciesRanking.fuse(
            mapOf(
                "bioclip" to listOf(Candidate("A a", 0.9), Candidate("B b", 0.5)),
                "claude" to listOf(Candidate("B b", 0.8), Candidate("A a", 0.7)),
                "fishial" to listOf(Candidate("A a", 0.6)),
            ),
        )
        assertEquals("A a", fused.first().scientificName)
        assertEquals(3, fused.first().votes)
    }

    @Test fun regionalListFiltersOutOfAreaSpecies() {
        val fused = SpeciesRanking.fuse(
            mapOf("bioclip" to listOf(Candidate("Exotic sp", 0.99), Candidate("Local sp", 0.4))),
            allowed = setOf("local sp"),
        )
        assertEquals(listOf("Local sp"), fused.map { it.scientificName })
    }

    @Test fun closeCallIsAmbiguous() {
        val fused = SpeciesRanking.fuse(
            mapOf(
                "x" to listOf(Candidate("A a", 0.6), Candidate("B b", 0.4)),
                "y" to listOf(Candidate("B b", 0.6), Candidate("A a", 0.4)),
            ),
        )
        assertIs<SpeciesDecision.Ambiguous>(SpeciesDecision.from(fused))
    }

    @Test fun oneSureRecogniserIsEnough() {
        val fused = SpeciesRanking.fuse(mapOf("bioclip" to listOf(Candidate("A a", 0.97), Candidate("B b", 0.02))))
        assertEquals(SpeciesDecision.Confident("A a"), SpeciesDecision.from(fused))
    }

    @Test fun aLoneWeakCandidateIsNotConfident() {
        val fused = SpeciesRanking.fuse(mapOf("bioclip" to listOf(Candidate("A a", 0.05))))
        assertEquals(SpeciesDecision.Ambiguous(listOf("A a")), SpeciesDecision.from(fused))
    }

    @Test fun disagreeingRecognisersLowerConfidence() {
        val fused = SpeciesRanking.fuse(mapOf("x" to listOf(Candidate("A a", 0.95)), "y" to listOf(Candidate("B b", 0.95))))
        assertEquals(0.475, fused.first().confidence, 1e-9)
        assertIs<SpeciesDecision.Ambiguous>(SpeciesDecision.from(fused))
    }

    @Test fun emptyIsUnknown() = assertEquals(SpeciesDecision.Unknown, SpeciesDecision.from(emptyList()))
}
