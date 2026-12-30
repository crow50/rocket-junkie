package app.rocketjunkie.launchlist

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/**
 * Seam: the HTTP client, against a real local server, so it is tested the way the app uses it:
 * conditional GET, the server's clock, and nothing about the user in the request.
 */
class HttpLaunchSourceTest {
    private class Seen(val requestLine: String, val headers: Map<String, String>)

    private class Reply(val status: Int, val body: String = "", val etag: String? = null)

    private val requests = mutableListOf<Seen>()
    private var server: ServerSocket? = null
    private val serverClock: Instant = Instant.parse("2026-12-14T12:00:00Z")
    private val body = """{"dataAsOf":null,"launches":[]}"""

    /** A one-thread HTTP/1.1 server: just enough to answer `GET /launches` the way the Worker does. */
    private fun serve(handler: (Seen) -> Reply): HttpLaunchSource {
        val socket = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        server = socket
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { client ->
                        val reader = client.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }
                            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
                        val seen = Seen(requestLine, headers)
                        synchronized(requests) { requests += seen }
                        val reply = handler(seen)
                        val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.ofInstant(serverClock, ZoneOffset.UTC))
                        val payload = reply.body.toByteArray()
                        val head = buildString {
                            append("HTTP/1.1 ${reply.status} X\r\nDate: $date\r\nConnection: close\r\n")
                            reply.etag?.let { append("ETag: $it\r\n") }
                            append("Content-Type: application/json\r\nContent-Length: ${payload.size}\r\n\r\n")
                        }
                        client.getOutputStream().apply {
                            write(head.toByteArray())
                            write(payload)
                            flush()
                        }
                    }
                } catch (e: java.io.IOException) {
                    // The test closed the socket.
                }
            }
        }
        return HttpLaunchSource("http://127.0.0.1:${socket.localPort}", userAgent = "RocketJunkie/test")
    }

    @After
    fun stop() {
        server?.close()
    }

    @Test
    fun readsTheListAndItsEtagAndTheServersClock() {
        val source = serve { Reply(200, body, etag = "\"abc\"") }
        val result = source.fetch(etag = null) as FetchResult.Fresh
        assertEquals(body, result.body)
        assertEquals("\"abc\"", result.etag)
        assertEquals("the Date header is the server's time", serverClock, result.serverTime)
        assertEquals("GET /launches HTTP/1.1", requests.single().requestLine)
    }

    @Test
    fun sendsTheEtagItHoldsAndGetsA304WithTheServersClock() {
        val source = serve { if (it.headers["if-none-match"] == "\"abc\"") Reply(304, etag = "\"abc\"") else Reply(200, body, "\"abc\"") }
        val result = source.fetch(etag = "\"abc\"")
        assertEquals(FetchResult.NotModified(serverClock), result)
        assertEquals("\"abc\"", requests.single().headers["if-none-match"])
    }

    @Test
    fun sendsNoConditionalHeaderWhenItHoldsNothing() {
        val source = serve { Reply(200, body) }
        source.fetch(etag = null)
        assertFalse(requests.single().headers.containsKey("if-none-match"))
    }

    @Test
    fun sendsNothingAboutTheUser() {
        val source = serve { Reply(200, body) }
        source.fetch(etag = null)
        val headers = requests.single().headers
        // Only what a plain GET needs: where it goes, what we accept, who the app is, and cache/transport
        // headers. No cookie, no authorisation, no referrer, nothing that identifies the user.
        assertEquals(setOf("accept", "accept-encoding", "cache-control", "connection", "host", "user-agent"), headers.keys)
        assertEquals("RocketJunkie/test", headers["user-agent"])
    }

    @Test
    fun aServerErrorIsAnErrorNotOffline() {
        val source = serve { Reply(500, "boom") }
        assertEquals(FetchResult.Unavailable(offline = false), source.fetch(null))
    }

    @Test
    fun anUnreachableServerIsOffline() {
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val port = closed.localPort
        closed.close() // nothing listens on this port any more
        val source = HttpLaunchSource("http://127.0.0.1:$port", userAgent = "RocketJunkie/test", connectTimeoutMillis = 500)
        val result = source.fetch(null)
        assertTrue(result.toString(), result == FetchResult.Unavailable(offline = true))
    }

    @Test
    fun fetchesOneLaunchByItsIdWithAConditionalGetThatSaysNothingAboutTheUser() {
        val source = serve { Reply(200, "{}", etag = "\"d2\"") }
        val result = source.fetch("42", etag = "\"d1\"") as FetchResult.Fresh
        assertEquals("\"d2\"", result.etag)
        assertEquals("GET /launches/42 HTTP/1.1", requests.single().requestLine)
        assertEquals("\"d1\"", requests.single().headers["if-none-match"])
        assertEquals(
            setOf("accept", "accept-encoding", "cache-control", "connection", "host", "if-none-match", "user-agent"),
            requests.single().headers.keys,
        )
    }

    @Test
    fun anUnknownLaunchIsNotFound() {
        val source = serve { Reply(404, "not found") }
        assertEquals(FetchResult.NotFound, source.fetch("999", etag = null))
    }

    @Test
    fun anIdCannotReachAnotherRoute() {
        val source = serve { Reply(404) }
        source.fetch("../health?x=1", etag = null)
        assertEquals("GET /launches/..%2Fhealth%3Fx=1 HTTP/1.1", requests.single().requestLine)
    }
}
