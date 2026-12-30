package fishapp.core

import com.sun.net.httpserver.HttpServer
import fishapp.core.api.BackendClient
import fishapp.core.api.BackendException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BackendClientTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val photo = ByteArray(5000) { it.toByte() }

    private fun <T> withServer(status: Int, body: String, beforeAnswer: () -> Unit = {}, block: (String, () -> ByteArray?) -> T): T {
        var received: ByteArray? = null
        val pool = Executors.newCachedThreadPool()
        val server = HttpServer.create(InetSocketAddress(loopback, 0), 0)
        server.executor = pool
        server.createContext("/analyze") { ex ->
            received = ex.requestBody.readBytes()
            beforeAnswer()
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            return block("127.0.0.1:${server.address.port}") { received }
        } finally {
            server.stop(0)
            pool.shutdownNow()
        }
    }

    private fun failure(url: String, client: BackendClient = BackendClient()) =
        assertFailsWith<BackendException> { client.analyze(url, photo, "image/jpeg") }.message

    @Test fun sendsThePhotoAndDecodesTheAnswer() = withServer(200, """{"explanation":"ok","futureField":1}""") { url, received ->
        assertEquals("ok", BackendClient().analyze(url, photo, "image/jpeg").explanation)
        assertContentEquals(photo, received())
    }

    @Test fun showsTheBackendsOwnMessage() = withServer(503, """{"detail":"後端沒有設定有效的 Claude API 金鑰"}""") { url, _ ->
        assertEquals("辨識失敗：後端沒有設定有效的 Claude API 金鑰", failure(url))
    }

    @Test fun errorWithoutJsonShowsTheStatus() = withServer(500, "<html>boom</html>") { url, _ ->
        assertEquals("後端發生錯誤（HTTP 500）。", failure(url))
    }

    @Test fun validationErrorListIsNotShownRaw() = withServer(422, """{"detail":[{"msg":"x"}]}""") { url, _ ->
        assertTrue("422" in failure(url))
    }

    @Test fun answerFromAnotherServerIsExplained() = withServer(200, "<html>router login</html>") { url, _ ->
        assertTrue("看不懂" in failure(url))
    }

    @Test fun nothingListening() {
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        assertTrue("連不上後端" in failure("127.0.0.1:$port"))
    }

    @Test fun slowBackendTimesOut() {
        val done = CountDownLatch(1)
        withServer(200, "{}", beforeAnswer = { done.await(10, TimeUnit.SECONDS) }) { url, _ ->
            assertTrue("太久沒有回應" in failure(url, BackendClient(readTimeoutMs = 200)))
            done.countDown()
        }
    }

    @Test fun connectionDroppedMidRequest() {
        ServerSocket(0, 1, loopback).use { server ->
            val t = thread { runCatching { while (true) server.accept().use { it.getInputStream().read() } } }
            assertTrue("連線中斷" in failure("127.0.0.1:${server.localPort}"))
            server.close()
            t.join(2000)
        }
    }

    @Test fun badAddress() = assertTrue("網址不正確" in failure("http://a b"))
}
