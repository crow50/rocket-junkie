package app.rocketjunkie.telemetry

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: crash reports are the user's choice, off until made, and never started without it. */
@RunWith(RobolectricTestRunner::class)
class ErrorReportingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private class FakeReporter : Reporter {
        val calls = mutableListOf<String>()

        override fun start() {
            calls += "start"
        }

        override fun stop() {
            calls += "stop"
        }
    }

    private fun reporting(reporter: Reporter, available: Boolean = true) =
        ErrorReporting(ErrorReportsStore(context), reporter, available)

    @Test
    fun isOffUntilTheUserTurnsItOnAndStartsNothingAtLaunch() {
        val reporter = FakeReporter()
        val reporting = reporting(reporter)

        reporting.start()

        assertFalse(reporting.enabled)
        assertEquals(emptyList<String>(), reporter.calls)
    }

    @Test
    fun turningItOnStartsReportingAndIsRememberedForTheNextLaunch() {
        val first = FakeReporter()
        reporting(first).setEnabled(true)
        assertEquals(listOf("start"), first.calls)

        val nextLaunch = FakeReporter()
        val reporting = reporting(nextLaunch)
        reporting.start()

        assertTrue(reporting.enabled)
        assertEquals(listOf("start"), nextLaunch.calls)
    }

    @Test
    fun turningItOffStopsReportingAtOnceAndStaysOffAtTheNextLaunch() {
        val reporter = FakeReporter()
        val reporting = reporting(reporter)
        reporting.setEnabled(true)

        reporting.setEnabled(false)

        assertEquals(listOf("start", "stop"), reporter.calls)
        val nextLaunch = FakeReporter()
        reporting(nextLaunch).start()
        assertEquals(emptyList<String>(), nextLaunch.calls)
    }

    @Test
    fun aBuildWithoutADsnNeverStartsAndKeepsNoChoice() {
        val reporter = FakeReporter()
        val reporting = reporting(reporter, available = false)

        reporting.setEnabled(true)
        reporting.start()

        assertFalse(reporting.enabled)
        assertEquals(emptyList<String>(), reporter.calls)
        // Nothing was saved, so a later build that has a DSN does not start on a choice never offered.
        assertFalse(ErrorReportsStore(context).enabled())
    }

    @Test
    fun aChoiceMadeInAnotherBuildDoesNotStartReportingWithoutADsn() {
        ErrorReportsStore(context).save(true)
        val reporter = FakeReporter()

        reporting(reporter, available = false).start()

        assertEquals(emptyList<String>(), reporter.calls)
    }
}
