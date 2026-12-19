package app.rocketjunkie.telemetry

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Seam: what the app sends to Umami, on a real HTTP server on this machine. No Android is needed for it, and
 * the whole request is pinned, so a field cannot be added to it without a test saying so.
 */
class UmamiReporterTest {
    private class Received(val method: String, val path: String, val contentType: String?, val userAgent: String?, val body: String)

    private val received = LinkedBlockingQueue<Received>()
    private lateinit var server: HttpServer

    private val phone = UmamiClient(
        appVersion = "0.1.0", debug = true, androidRelease = "14", sdkInt = 34,
        manufacturer = "Google", model = "Pixel 8", language = "en-US", screen = "1080x2400",
    )

    @Before
    fun startServer() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            received += Received(
                exchange.requestMethod,
                exchange.requestURI.path,
                exchange.requestHeaders.getFirst("Content-Type"),
                exchange.requestHeaders.getFirst("User-Agent"),
                exchange.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
    }

    @After
    fun stopServer() {
        server.stop(0)
    }

    private fun reporter(client: UmamiClient = phone): UmamiReporter {
        val config = UmamiConfig.of("http://127.0.0.1:${server.address.port}", "site-id")
        assertNotNull(config)
        return UmamiReporter(config!!, client)
    }

    private fun next(): Received = checkNotNull(received.poll(5, TimeUnit.SECONDS)) { "Nothing was sent" }

    private fun nothingIsSent() = assertNull(received.poll(300, TimeUnit.MILLISECONDS))

    private val facts =
        """"data":{"app_version":"0.1.0","build":"debug","android":"14","sdk":34,"manufacturer":"Google","model":"Pixel 8"}}}"""

    @Test
    fun aScreenIsAPageViewAndAnActionIsANamedEventOnTheLastScreen() {
        val reporter = reporter()
        reporter.start()

        reporter.record(UsageEvent.ScreenList)
        reporter.record(UsageEvent.Followed)

        val pageView = next()
        assertEquals("POST", pageView.method)
        assertEquals("/api/send", pageView.path)
        assertEquals("application/json", pageView.contentType)
        assertEquals(
            """{"type":"event","payload":{"website":"site-id","hostname":"app.rocketjunkie","url":"/list",""" +
                """"language":"en-US","screen":"1080x2400",$facts""",
            pageView.body,
        )
        assertEquals(
            """{"type":"event","payload":{"website":"site-id","hostname":"app.rocketjunkie","url":"/list",""" +
                """"language":"en-US","screen":"1080x2400","name":"followed",$facts""",
            next().body,
        )
    }

    @Test
    fun aRequestLooksLikeABrowsersToUmamiAndNamesTheApp() {
        val reporter = reporter()
        reporter.start()

        reporter.record(UsageEvent.AppOpened)

        // Umami drops a user agent that does not start like a browser's: the event would be accepted and never stored.
        assertEquals("Mozilla/5.0 (Linux; Android 14; Pixel 8) RocketJunkie/0.1.0", next().userAgent)
    }

    @Test
    fun nothingIsSentBeforeItIsStartedOrAfterItIsStopped() {
        val reporter = reporter()

        reporter.record(UsageEvent.AppOpened)
        nothingIsSent()

        reporter.start()
        reporter.record(UsageEvent.AppOpened)
        next()

        reporter.stop()
        reporter.record(UsageEvent.Followed)
        nothingIsSent()
    }

    @Test
    fun aValueFromThePhoneCannotBreakOutOfTheRequest() {
        val reporter = reporter(
            UmamiClient("0.1.0", true, "14", 34, "Google", "Pixel \"8\"\nPro", "en-US", "1080x2400"),
        )
        reporter.start()

        reporter.record(UsageEvent.AppOpened)

        val request = next()
        assertTrue(request.body, request.body.contains(""""model":"Pixel \"8\"\u000aPro""""))
        assertEquals("Mozilla/5.0 (Linux; Android 14; Pixel 8Pro) RocketJunkie/0.1.0", request.userAgent)
    }

    @Test
    fun aServerThatCannotBeReachedCostsTheAppNothing() {
        val closed = ServerSocket(0, 0, InetAddress.getLoopbackAddress()).use { it.localPort }
        val reporter = UmamiReporter(UmamiConfig.of("http://127.0.0.1:$closed", "site-id")!!, phone)
        reporter.start()

        reporter.record(UsageEvent.Followed)
        reporter.record(UsageEvent.Unfollowed)
        reporter.stop()

        nothingIsSent()
    }

    @Test
    fun onlyAnHttpsAddressWithASiteIsUsedExceptOnThePhoneItself() {
        assertEquals("https://umami.example/api/send", UmamiConfig.of("https://umami.example/", "id")!!.sendUrl.toString())
        assertEquals("http://127.0.0.1:3000/api/send", UmamiConfig.of("http://127.0.0.1:3000", "id")!!.sendUrl.toString())
        assertNull(UmamiConfig.of("http://umami.example", "id"))
        assertNull(UmamiConfig.of("http://192.168.1.60:3000", "id"))
        assertNull(UmamiConfig.of("https://umami.example", ""))
        assertNull(UmamiConfig.of("", "id"))
        assertNull(UmamiConfig.of("not a url", "id"))
    }
}
