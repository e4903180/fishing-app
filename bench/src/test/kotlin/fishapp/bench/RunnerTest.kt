package fishapp.bench

import fishapp.core.AnalysisConfig
import fishapp.core.CatchAnalyzer
import fishapp.core.api.AnalyzeResponse
import fishapp.core.api.DetectedReference
import fishapp.core.api.Endpoints
import fishapp.core.species.Candidate
import fishapp.core.weight.LengthWeightTable
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RunnerTest {
    private val dir = Files.createTempDirectory("bench").toFile()
    private val photos = (1..3).map { File(dir, "p$it.jpg").apply { writeText("x") } }
    private val config = RunConfig(recognizer = "test", analysis = AnalysisConfig().describe(), speciesList = "none", lengthWeight = "none")
    private val analyzer = CatchAnalyzer(null, LengthWeightTable(emptyMap()))

    private class Counting(val failOn: String? = null) : Recognizer {
        var calls = 0
        override val description = "test"
        override fun recognize(photo: File): AnalyzeResponse {
            calls++
            if (photo.name == failOn) error("boom")
            return AnalyzeResponse(
                rankings = mapOf("t" to listOf(Candidate("A a", 1.0))),
                fishEndpoints = Endpoints(0.0, 0.0, 400.0, 0.0),
                reference = DetectedReference("ruler", listOf(0.0, 0.0, 0.0, 100.0), 50.0),
            )
        }
    }

    @Test fun resumesWithoutRedoingPhotos() {
        val out = File(dir, "r.jsonl")
        val first = Counting()
        assertEquals(2, Runner(first, analyzer, config) {}.run(photos, out, limit = 2))
        val second = Counting()
        assertEquals(1, Runner(second, analyzer, config) {}.run(photos, out))
        assertEquals(1, second.calls)
        val run = readRun(out)
        assertEquals(3, run.predictions.size)
        assertEquals(200.0, run.predictions.first().lengthMm!!, 1e-9)
    }

    @Test fun errorsAreRecordedNotThrown() {
        val out = File(dir, "e.jsonl")
        Runner(Counting(failOn = "p2.jpg"), analyzer, config) {}.run(photos, out)
        assertTrue(readRun(out).predictions.single { it.photo == "p2.jpg" }.error!!.contains("boom"))
    }

    @Test fun resumeRetriesFailedAndCutOffPhotos() {
        val out = File(dir, "c.jsonl")
        Runner(Counting(failOn = "p2.jpg"), analyzer, config) {}.run(photos, out)
        out.writeText(out.readText().trimEnd().dropLast(20)) // crash while writing p3
        val again = Counting()
        assertEquals(2, Runner(again, analyzer, config) {}.run(photos, out))
        assertEquals(0, readRun(out).predictions.count { it.error != null })
        assertEquals(3, readRun(out).predictions.size)
    }

    @Test fun truthFromExcelHasABom() {
        val f = File(dir, "bom.csv").apply { writeText("\uFEFFphoto,species,length_mm,weight_g\np1.jpg,A a,,\n") }
        assertEquals("A a", readTruth(f).single().species)
        assertFailsWith<IllegalArgumentException> { readTruth(File(dir, "empty.csv").apply { writeText("") }) }
    }

    @Test fun refusesToMixConfigs() {
        val out = File(dir, "m.jsonl")
        Runner(Counting(), analyzer, config) {}.run(photos, out, limit = 1)
        assertFailsWith<IllegalArgumentException> {
            Runner(Counting(), analyzer, config.copy(speciesList = "other")) {}.run(photos, out)
        }
    }

    @Test fun reportStartsWithConfig() {
        val out = File(dir, "rep.jsonl")
        Runner(Counting(), analyzer, config) {}.run(photos, out)
        val truth = File(dir, "t.csv").apply { writeText("photo,species,length_mm,weight_g\np1.jpg,A a,200,\np2.jpg,B b,250,\n") }
        val text = renderReport(readTruth(truth), readRun(out), baseline = readRun(out))
        assertTrue(text.startsWith("Config: "))
        assertTrue("do not adopt" in text) // identical runs: nothing improved
    }
}
