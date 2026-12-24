package app.rocketjunkie.alerts

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: a restart removes the app's alarms, and the app is told when the phone has started again (#39).
 * Setting the reminders again from what was last heard is [LaunchAlerts.rescheduleFromMemory]; this
 * checks that the same call is what a restart triggers.
 */
@RunWith(RobolectricTestRunner::class)
class BootReceiverTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theAppHearsOfARestartAndOfItsOwnUpdate() {
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            val heardBy = context.packageManager
                .queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0)
                .map { it.activityInfo.name }

            assertTrue("$action: $heardBy", BootReceiver::class.java.name in heardBy)
        }
    }

    @Test
    fun afterASimulatedRestartEveryPendingReminderIsSetAgain() {
        val scheduler = FakeAlertScheduler()
        val alerts = LaunchAlerts(FakeFollows("l-1", "l-2"), scheduler, InMemoryLaunchMemory()) {
            listOf(Duration.ofHours(24), Duration.ofMinutes(10))
        }
        alerts.onUpdate(LaunchUpdate("l-1", "Falcon 9", "Go for Launch", Instant.parse("2027-03-05T12:00:00Z"), "Minute"))
        alerts.onUpdate(LaunchUpdate("l-2", "Electron", "Go for Launch", Instant.parse("2027-03-06T12:00:00Z"), "Minute"))
        // The restart: every alarm is gone.
        scheduler.replaceReminders("l-1", emptySet())
        scheduler.replaceReminders("l-2", emptySet())

        alerts.rescheduleFromMemory()

        assertEquals(2, scheduler.pendingReminders("l-1").size)
        assertEquals(2, scheduler.pendingReminders("l-2").size)
    }
}
