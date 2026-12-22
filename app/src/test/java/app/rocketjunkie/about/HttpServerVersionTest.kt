package app.rocketjunkie.about

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: reading the Worker's `/health` from a real local server. Robolectric supplies `org.json`. */
@RunWith(RobolectricTestRunner::class)
class HttpServerVersionTest {
    private var requestLine: String? = null

    private fun answerOnce(status: Int, body: String): String? = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { socket ->
        val server = thread {
            socket.accept().use { client ->
                val reader = client.getInputStream().bufferedReader()
                requestLine = reader.readLine()
                while (!reader.readLine().isNullOrEmpty()) Unit
                val payload = body.toByteArray()
                client.getOutputStream().apply {
                    write("HTTP/1.1 $status X\r\nConnection: close\r\nContent-Length: ${payload.size}\r\n\r\n".toByteArray())
                    write(payload)
                    flush()
                }
            }
        }
        HttpServerVersion("http://${socket.inetAddress.hostAddress}:${socket.localPort}/", "RocketJunkie/test").fetch()
            .also { server.join() }
    }

    @Test
    fun theDeployedCommitIsShownShort() {
        assertEquals("a359154", answerOnce(200, """{"version":"a359154027eff6c955b43b6a6f598faf336102d9c86d0916d668e72f2288a199"}"""))
        assertEquals("GET /health HTTP/1.1", requestLine)
    }

    @Test
    fun aDeployThatNamedNoCommitSaysDev() {
        assertEquals("dev", answerOnce(200, """{"version":"dev"}"""))
    }

    @Test
    fun anythingElseIsNoAnswer() {
        assertNull(answerOnce(500, ""))
        assertNull(answerOnce(200, "<html>sign in</html>"))
        assertNull(answerOnce(200, """{"version":"call this number"}"""))
    }
}
