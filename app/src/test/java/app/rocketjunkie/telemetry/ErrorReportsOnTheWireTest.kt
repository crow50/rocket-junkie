package app.rocketjunkie.telemetry

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.sentry.Hint
import io.sentry.transport.ITransport
import io.sentry.ITransportFactory
import io.sentry.RequestDetails
import io.sentry.Sentry
import io.sentry.SentryEnvelope
import io.sentry.SentryEvent
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import io.sentry.protocol.App
import io.sentry.protocol.Device
import io.sentry.protocol.Message
import io.sentry.protocol.OperatingSystem
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackFrame
import io.sentry.protocol.SentryStackTrace
import io.sentry.protocol.User
import java.util.Date
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: what a crash report holds. The first group runs the real SDK with the app's settings and reads the
 * envelope it would send; the second runs [scrubEvent] on an event stuffed with everything it must remove.
 */
@RunWith(RobolectricTestRunner::class)
class ErrorReportsOnTheWireTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The Home the user typed, an address and a device name: none may be in a report. */
    private val private = listOf("51.50735", "-0.12776", "198.51.100.77", "Alex's Pixel", "pixel-serial-0042")

    @After
    fun closeTheSdk() {
        Sentry.close()
    }

    /** A transport that keeps each envelope's items as text, as the SDK built them. */
    private class Capture : ITransportFactory {
        val sent = mutableListOf<String>()

        override fun create(options: SentryOptions, requestDetails: RequestDetails) = object : ITransport {
            override fun send(envelope: SentryEnvelope, hint: Hint) {
                synchronized(sent) {
                    envelope.items.forEach { sent += String(it.data, Charsets.UTF_8) }
                    sent += envelope.header.toString()
                }
            }

            override fun isHealthy() = true

            override fun flush(timeoutMillis: Long) {}

            override fun close() {}

            override fun close(isRestarting: Boolean) {}

            override fun getRateLimiter() = null
        }
    }

    private fun startReporting(capture: Capture) {
        SentryAndroid.init(context) {
            configureReporting(it, "https://0123456789abcdef0123456789abcdef@glitchtip.example.com/2", "app.rocketjunkie@test", "debug", capture)
            it.isEnableDeduplication = false
        }
    }

    private fun crash(message: String) {
        Sentry.captureException(IllegalStateException(message))
    }

    @Test
    fun aCrashIsReportedByClassAndStackWithItsRelease() {
        val capture = Capture()
        startReporting(capture)

        crash("lookup failed")

        val body = synchronized(capture.sent) { capture.sent.joinToString("\n") }
        assertTrue(body, body.contains("\"type\":\"IllegalStateException\""))
        assertTrue(body, body.contains("\"release\":\"app.rocketjunkie@test\""))
        assertTrue(body, body.contains("\"environment\":\"debug\""))
        assertTrue(body, body.contains("ErrorReportsOnTheWireTest"))
        // The phone's model and Android version are what lets a crash be told by device.
        assertTrue(body, body.contains("\"model\""))
        assertTrue(body, body.contains("\"os\""))
    }

    @Test
    fun noMessageUserDeviceIdLocationOrBreadcrumbLeavesThePhone() {
        val capture = Capture()
        startReporting(capture)
        Sentry.setUser(User().apply { id = "pixel-serial-0042"; ipAddress = "198.51.100.77"; username = "Alex" })
        Sentry.setTag("home", "51.50735,-0.12776")
        Sentry.setExtra("name", "Alex's Pixel")
        Sentry.addBreadcrumb("opened 51.50735,-0.12776")

        crash("For input string: \"51.50735\" -0.12776 from 198.51.100.77, Alex's Pixel")

        val body = synchronized(capture.sent) { capture.sent.joinToString("\n") }
        assertTrue("an event was sent: $body", body.contains("IllegalStateException"))
        for (value in private) assertFalse("$value in $body", body.contains(value))
        for (key in listOf("\"user\"", "\"ip_address\"", "\"breadcrumbs\"", "\"request\"", "\"battery_level\"", "\"timezone\"", "\"locale\"", "\"boot_time\"", "\"permissions\"", "\"free_memory\"", "\"server_name\"", "\"sid\"")) {
            assertFalse("$key in $body", body.contains(key))
        }
        // A device id would be a field named id inside the device context.
        assertFalse(body, Regex("\"device\":\\{[^}]*\"id\":").containsMatchIn(body))
    }

    @Test
    fun aUsageEventHoldsItsFixedNameAndTheAppAndAndroidVersionOnly() {
        val capture = Capture()
        startReporting(capture)
        Sentry.setUser(User().apply { id = "pixel-serial-0042"; ipAddress = "198.51.100.77"; username = "Alex" })
        Sentry.setTag("home", "51.50735,-0.12776")
        Sentry.setExtra("name", "Alex's Pixel")

        SentryReporter(context, "unused", "unused", "unused").record(UsageEvent.ReminderLate5To30Min)

        val body = synchronized(capture.sent) { capture.sent.joinToString("\n") }
        assertTrue(body, body.contains("reminder_late_5_to_30_min"))
        assertTrue(body, body.contains("\"release\":\"app.rocketjunkie@test\""))
        assertTrue(body, body.contains("\"os\""))
        for (value in private) assertFalse("$value in $body", body.contains(value))
        for (key in listOf("\"user\"", "\"ip_address\"", "\"tags\"", "\"extra\"", "\"breadcrumbs\"", "\"model\"", "\"manufacturer\"", "\"timezone\"", "\"locale\"", "\"sid\"", "\"exception\"")) {
            assertFalse("$key in $body", body.contains(key))
        }
    }

    @Test
    fun aMessageThatIsNotOneOfOursNeverLeaves() {
        val capture = Capture()
        startReporting(capture)

        Sentry.captureMessage("home is 51.50735,-0.12776")

        val body = synchronized(capture.sent) { capture.sent.joinToString("\n") }
        assertFalse(body, body.contains("51.50735"))
        assertFalse(body, body.contains("\"message\""))
    }

    @Test
    fun aCrashNeverKeepsAMessageEvenIfItIsOneOfOurNames() {
        val event = SentryEvent(IllegalStateException("boom")).apply {
            message = Message().apply { formatted = UsageEvent.ReminderOnTime.eventName }
        }

        assertNull(scrubEvent(event).message)
    }

    @Test
    fun theSdkStartsNothingOnItsOwn() {
        // Only ErrorReporting starts it, and only for someone who opted in.
        assertFalse(Sentry.isEnabled())
    }

    @Test
    fun scrubbingRemovesWhatTheSdkAndTheCodeCouldPutInAnEvent() {
        val event = SentryEvent(IllegalStateException("boom")).apply {
            user = User().apply { id = "pixel-serial-0042"; ipAddress = "198.51.100.77" }
            serverName = "Alex's Pixel"
            transaction = "HomeScreen"
            message = Message().apply { formatted = "at 51.50735" }
            setTag("home", "51.50735")
            setExtra("home", "-0.12776")
            exceptions = listOf(
                SentryException().apply {
                    type = "NumberFormatException"
                    value = "For input string: \"51.50735\""
                    stacktrace = SentryStackTrace(
                        listOf(
                            SentryStackFrame().apply {
                                module = "app.rocketjunkie.home.HomeScreenKt"
                                function = "parse"
                                lineno = 42
                                absPath = "/data/app/~~random==/app.rocketjunkie/base.apk"
                                vars = mapOf("latitude" to "51.50735")
                            },
                        ),
                    )
                },
            )
            contexts.setApp(App().apply { appVersion = "0.1.0"; appBuild = "1"; appIdentifier = "app.rocketjunkie"; permissions = mapOf("ACCESS_COARSE_LOCATION" to "granted") })
            contexts.setDevice(
                Device().apply {
                    model = "SM-S928U1"; manufacturer = "samsung"; id = "pixel-serial-0042"; name = "Alex's Pixel"; modelId = "CP2A.260605.016"
                    batteryLevel = 80f; timezone = TimeZone.getTimeZone("Europe/London"); bootTime = Date(0); locale = "en_GB"
                },
            )
            contexts.setOperatingSystem(OperatingSystem().apply { name = "Android"; version = "14"; isRooted = true; build = "CP2A.260605.016.S928U1UES6EZK1" })
        }

        val scrubbed = scrubEvent(event)
        val json = json(scrubbed)

        for (value in private) assertFalse("$value in $json", json.contains(value))
        assertNull(scrubbed.user)
        assertNull(scrubbed.serverName)
        assertNull(scrubbed.transaction)
        assertNull(scrubbed.message)
        assertEquals("NumberFormatException", scrubbed.exceptions!!.single().type)
        assertNull(scrubbed.exceptions!!.single().value)
        val frame = scrubbed.exceptions!!.single().stacktrace!!.frames!!.single()
        assertEquals("parse", frame.function)
        assertEquals(42, frame.lineno)
        assertNull(frame.vars)
        assertNull(frame.absPath)
        // The allow-list of contexts: app version, phone model and Android version stay, and nothing else.
        assertEquals("0.1.0", scrubbed.contexts.app!!.appVersion)
        assertNull(scrubbed.contexts.app!!.permissions)
        assertEquals("SM-S928U1", scrubbed.contexts.device!!.model)
        assertNull(scrubbed.contexts.device!!.id)
        assertNull(scrubbed.contexts.device!!.name)
        assertNull(scrubbed.contexts.device!!.batteryLevel)
        assertNull(scrubbed.contexts.device!!.timezone)
        assertEquals("14", scrubbed.contexts.operatingSystem!!.version)
        assertNull(scrubbed.contexts.operatingSystem!!.isRooted)
        // Not the firmware: the sheet says the model and the Android version, and neither build string is either (#96).
        assertNull(scrubbed.contexts.operatingSystem!!.build)
        assertNull(scrubbed.contexts.device!!.modelId)
        assertFalse(json, json.contains("CP2A.260605"))
        assertNotNull(scrubbed.exceptions)
    }

    /** The event as the SDK would serialize it, to search what would be sent. */
    private fun json(event: SentryEvent): String {
        val out = java.io.StringWriter()
        SentryOptions().serializer.serialize(event, out)
        return out.toString()
    }
}
