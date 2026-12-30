package fishapp.core.api

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** The backend could not give an answer. [message] is written for the user (Traditional Chinese). */
class BackendException(override val message: String, cause: Throwable? = null) : Exception(message, cause)

/** POST {baseUrl}/analyze with the photo bytes (ADR-001, contract/analyze-response.sample.json). */
class BackendClient(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 120_000,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Blocking: call it from a background thread. Throws only [BackendException] for expected failures. */
    fun analyze(baseUrl: String, photo: ByteArray, mimeType: String): AnalyzeResponse {
        val base = BackendUrl.normalize(baseUrl) ?: throw BackendException("後端網址不正確，格式像 http://192.168.1.10:8000")
        val conn = URL("$base/analyze").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("Content-Type", mimeType)
            conn.setFixedLengthStreamingMode(photo.size)
            try {
                conn.connect()
            } catch (e: IOException) {
                throw BackendException("連不上後端（$base）。請確認後端已啟動，而且手機和電腦在同一個 Wi-Fi。", e)
            }
            val (code, body) = try {
                exchange(conn, photo)
            } catch (e: SocketTimeoutException) {
                throw BackendException("後端太久沒有回應，請再試一次。", e)
            } catch (e: IOException) {
                throw BackendException("和後端的連線中斷了，請再試一次。", e)
            }
            if (code != 200) throw BackendException(errorMessage(code, body))
            return try {
                json.decodeFromString<AnalyzeResponse>(body)
            } catch (e: SerializationException) {
                throw BackendException("看不懂後端的回應，請確認網址是辨識後端，而且版本和 App 相符。", e)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun exchange(conn: HttpURLConnection, photo: ByteArray): Pair<Int, String> {
        // A server that refuses the photo early (e.g. 413) closes the upload; its answer explains why.
        val uploadError = try {
            conn.outputStream.use { it.write(photo) }
            null
        } catch (e: IOException) {
            e
        }
        try {
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            return code to stream?.use { it.readBytes().decodeToString() }.orEmpty()
        } catch (e: IOException) {
            throw uploadError ?: e
        }
    }

    private fun errorMessage(code: Int, body: String): String {
        val detail = try {
            ((json.parseToJsonElement(body) as? JsonObject)?.get("detail") as? JsonPrimitive)?.contentOrNull
        } catch (e: SerializationException) {
            null
        }
        return when {
            code == 404 -> "這個網址找不到辨識後端，請檢查後端網址。"
            detail != null -> "辨識失敗：${detail.take(200)}"
            else -> "後端發生錯誤（HTTP $code）。"
        }
    }
}
