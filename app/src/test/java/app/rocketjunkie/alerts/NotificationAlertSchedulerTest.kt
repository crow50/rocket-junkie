package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.NotificationManager
import android.os.Looper
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.MainActivity
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Seam: what [NotificationAlertScheduler] puts on the phone. Observed through Robolectric's
 * notification manager, alarm manager and the intent a tap would start.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationAlertSchedulerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val scheduler = NotificationAlertScheduler(context, ZoneId.of("America/New_York"))

    @Test
    fun statusChangeIsShownOnTheStatusChannelAndOpensTheLaunch() {
        scheduler.post(StatusChanged("l-42", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "On Hold"))

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("status_changes", shown.channelId)
        assertEquals("Falcon 9 | Starlink 12-3", shown.extras.getString("android.title"))
        assertEquals("Status: On Hold (was Go for Launch)", shown.extras.getString("android.text"))

        val tap = shadowOf(shown.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, tap.component?.className)
        assertEquals("l-42", tap.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }

    @Test
    fun targetTimeChangeIsShownOnTheTimeChannelInTheUsersZoneAndOpensTheLaunch() {
        scheduler.post(
            TargetTimeChanged(
                "l-42",
                "Falcon 9 | Starlink 12-3",
                from = Instant.parse("2027-03-05T12:00:00Z"),
                to = Instant.parse("2027-03-06T15:30:00Z"),
            ),
        )

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("time_changes", shown.channelId)
        assertEquals("Target time moved to Sat 6 Mar, 10:30 EST", shown.extras.getString("android.text"))
        assertEquals("l-42", shadowOf(shown.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }

    @Test
    fun reminderGoesOffAtItsTimeOnTheReminderChannelAndOpensTheLaunch() {
        scheduler.replaceReminders(
            "l-42",
            setOf(Reminder("l-42", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-05T11:50:00Z"))),
        )

        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertEquals(Instant.parse("2027-03-05T11:50:00Z").toEpochMilli(), alarm.triggerAtMs)

        alarm.operation!!.send()
        shadowOf(Looper.getMainLooper()).idle()

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("reminders", shown.channelId)
        assertEquals("Falcon 9 | Starlink 12-3", shown.extras.getString("android.title"))
        assertEquals("T-10 min", shown.extras.getString("android.text"))
        assertEquals("l-42", shadowOf(shown.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }

    @Test
    fun replacingRemindersCancelsAlarmsNoLongerWanted() {
        scheduler.replaceReminders(
            "l-42",
            setOf(
                Reminder("l-42", "Falcon 9 | Starlink 12-3", Duration.ofHours(24), Instant.parse("2027-03-04T12:00:00Z")),
                Reminder("l-42", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-05T11:50:00Z")),
            ),
        )
        scheduler.replaceReminders(
            "l-42",
            setOf(Reminder("l-42", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-06T15:20:00Z"))),
        )

        assertEquals(
            listOf(Instant.parse("2027-03-06T15:20:00Z").toEpochMilli()),
            shadowOf(alarms).scheduledAlarms.map { it.triggerAtMs },
        )

        scheduler.replaceReminders("l-42", emptySet())

        assertEquals(0, shadowOf(alarms).scheduledAlarms.size)
    }
}
