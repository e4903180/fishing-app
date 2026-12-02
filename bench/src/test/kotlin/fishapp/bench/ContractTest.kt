package fishapp.bench

import fishapp.core.api.AnalyzeResponse
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The backend's tests check the same file, so the Python and Kotlin sides cannot drift apart. */
class ContractTest {
    @Test fun sampleDecodesStrictly() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "contract/analyze-response.sample.json") }
            .first { it.exists() }
        val strict = Json { ignoreUnknownKeys = false }
        val r = strict.decodeFromString<AnalyzeResponse>(file.readText())
        assertEquals("aruco", r.reference!!.kind)
        assertEquals(setOf("bioclip", "claude"), r.rankings.keys)
    }
}
