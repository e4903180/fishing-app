package fishapp.bench

import fishapp.core.api.AnalyzeResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Turns a photo into the backend's raw answer. The app uses the same contract over HTTP. */
interface Recognizer {
    /** One line for the Config header, e.g. the backend URL or fixture file. */
    val description: String
    fun recognize(photo: File): AnalyzeResponse
}

@Serializable
data class FixtureLine(val photo: String, val response: AnalyzeResponse)

/** Replays saved backend answers. Lets scoring rules change without calling the backend again. */
class FixtureRecognizer(private val file: File) : Recognizer {
    private val byPhoto: Map<String, AnalyzeResponse> = file.readLines()
        .filter { it.isNotBlank() }
        .map { json.decodeFromString<FixtureLine>(it) }
        .associate { it.photo to it.response }

    override val description = "fixture:${file.name}"
    override fun recognize(photo: File): AnalyzeResponse =
        byPhoto[photo.name] ?: error("no fixture for ${photo.name}")
}

/** Same timeout as the app. Calls the recognition backend: POST {baseUrl}/analyze with the image bytes. */
class HttpRecognizer(private val baseUrl: String, timeoutSeconds: Long = 120) : Recognizer {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build()
    private val timeout = Duration.ofSeconds(timeoutSeconds)
    override val description = "http:$baseUrl"

    override fun recognize(photo: File): AnalyzeResponse {
        val type = when (photo.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        val req = HttpRequest.newBuilder(URI.create(baseUrl.trimEnd('/') + "/analyze"))
            .timeout(timeout)
            .header("Content-Type", type)
            .POST(HttpRequest.BodyPublishers.ofFile(photo.toPath()))
            .build()
        val res = client.send(req, HttpResponse.BodyHandlers.ofString())
        check(res.statusCode() == 200) { "HTTP ${res.statusCode()}: ${res.body().take(200)}" }
        return json.decodeFromString(res.body())
    }
}
