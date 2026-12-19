package app.rocketjunkie.telemetry

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.sentry.KeyValueCollectionBehavior
import io.sentry.android.core.SentryAndroidOptions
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

        override fun record(event: UsageEvent) {
            calls += "record ${event.eventName}"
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

    @Test
    fun usageIsCountedOnlyWhileTheUserHasItOn() {
        val reporter = FakeReporter()
        val reporting = reporting(reporter)

        reporting.record(UsageEvent.ReminderOnTime)
        reporting.setEnabled(true)
        reporting.record(UsageEvent.ReminderLate5To30Min)
        reporting.setEnabled(false)
        reporting.record(UsageEvent.ReminderOnTime)

        assertEquals(listOf("start", "record reminder_late_5_to_30_min", "stop"), reporter.calls)
    }

    @Test
    fun aBuildWithoutADsnCountsNothing() {
        val reporter = FakeReporter()
        ErrorReportsStore(context).save(true)

        reporting(reporter, available = false).record(UsageEvent.ReminderOnTime)

        assertEquals(emptyList<String>(), reporter.calls)
    }

    @Test
    fun aReminderIsCountedByHowLateItCame() {
        fun counted(seconds: Long) = UsageEvent.forReminder(java.time.Duration.ofSeconds(seconds))

        assertEquals(UsageEvent.ReminderOnTime, counted(-30))
        assertEquals(UsageEvent.ReminderOnTime, counted(0))
        assertEquals(UsageEvent.ReminderOnTime, counted(59))
        assertEquals(UsageEvent.ReminderLate1To5Min, counted(60))
        assertEquals(UsageEvent.ReminderLate1To5Min, counted(299))
        assertEquals(UsageEvent.ReminderLate5To30Min, counted(300))
        assertEquals(UsageEvent.ReminderLate5To30Min, counted(1799))
        assertEquals(UsageEvent.ReminderLateOver30Min, counted(1800))
        assertEquals(UsageEvent.ReminderLateOver30Min, counted(3 * 3600))
    }

    @Test
    fun theCompositeStartsStopsAndCountsInEveryReporter() {
        val a = FakeReporter()
        val b = FakeReporter()
        val both = CompositeReporter(listOf(a, b))

        both.start()
        both.record(UsageEvent.Followed)
        both.stop()

        val expected = listOf("start", "record followed", "stop")
        assertEquals(expected, a.calls)
        assertEquals(expected, b.calls)
    }

    @Test
    fun onlyTheReminderCountsGoToGlitchTipAndEveryEventHasItsOwnName() {
        assertEquals(
            listOf("reminder_on_time", "reminder_late_1_to_5_min", "reminder_late_5_to_30_min", "reminder_late_over_30_min"),
            UsageEvent.entries.filter { it.toGlitchTip }.map { it.eventName },
        )
        assertEquals(UsageEvent.entries.size, UsageEvent.entries.map { it.eventName }.toSet().size)
        assertTrue(UsageEvent.entries.all { it.eventName.matches(Regex("[a-z0-9_]+")) })
        assertTrue(UsageEvent.entries.mapNotNull { it.page }.all { it.startsWith("/") })
    }

    @Test
    fun theSdkIsToldByNameToCollectNothingAboutTheUser() {
        val options = SentryAndroidOptions()

        configureReporting(options, "https://key@example.test/1", "release", "environment")

        // Setting one data-collection option turns every unset one back on, so each must be set, and off.
        val data = options.dataCollection
        assertEquals(false, data.userInfo)
        assertEquals(KeyValueCollectionBehavior.off(), data.cookies)
        assertEquals(KeyValueCollectionBehavior.off(), data.urlQueryParams)
        assertEquals(KeyValueCollectionBehavior.off(), data.httpHeaders.request)
        assertEquals(KeyValueCollectionBehavior.off(), data.httpHeaders.response)
        assertEquals(emptySet<Any>(), data.httpBodies)
        assertEquals(false, data.databaseQueryData)
        assertEquals(false, data.filePaths)
        assertEquals(false, data.graphql.document)
        assertEquals(false, data.graphql.variables)
    }
}
