package app.rocketjunkie.alerts

import android.app.AlarmManager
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
 * Seam: when the user gives the permission on the system's screen, reminders are set again from what
 * the phone last heard of each followed Launch, from the list or from push, without the app being opened.
 */
@RunWith(RobolectricTestRunner::class)
class ExactAlarmPermissionChangeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theRemindersOfFollowedLaunchesAreSetAgainFromTheirLastKnownTimes() {
        val scheduler = FakeAlertScheduler()
        val follows = FakeFollows("l-1")
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
        alerts.onUpdate(LaunchUpdate("l-1", "Falcon 9", "Go for Launch", Instant.parse("2027-03-05T12:00:00Z"), "Minute"))
        scheduler.replaceReminders("l-1", emptySet())

        alerts.rescheduleFromMemory()

        assertEquals(setOf(Instant.parse("2027-03-05T11:50:00Z")), scheduler.pendingReminders("l-1").map { it.at }.toSet())
    }

    /** What the system sends the app when the permission is granted. */
    @Test
    fun theAppHearsOfAChangeToThePermission() {
        val intent = Intent(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED).setPackage(context.packageName)

        val heardBy = context.packageManager.queryBroadcastReceivers(intent, 0).map { it.activityInfo.name }

        assertTrue(heardBy.toString(), ExactAlarmPermissionReceiver::class.java.name in heardBy)
    }
}
