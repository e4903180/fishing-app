package fishapp.android

import fishapp.core.api.AnalyzeResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

private val json = Json { ignoreUnknownKeys = true }

/** POST {baseUrl}/analyze with the photo bytes (ADR-001, contract/analyze-response.sample.json). */
suspend fun analyzeOnBackend(baseUrl: String, photo: ByteArray, mimeType: String): AnalyzeResponse =
    withContext(Dispatchers.IO) {
        val conn = URL(baseUrl.trimEnd('/') + "/analyze").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("Content-Type", mimeType)
            conn.setFixedLengthStreamingMode(photo.size)
            conn.outputStream.use { it.write(photo) }
            val code = conn.responseCode
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                error("後端回應 HTTP $code ${err.take(200)}")
            }
            json.decodeFromString<AnalyzeResponse>(conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }
