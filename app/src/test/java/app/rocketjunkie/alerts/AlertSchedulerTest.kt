package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import app.rocketjunkie.MainActivity
import androidx.test.core.app.ApplicationProvider
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

/** Seam: planned alerts become alarms on the phone, which post notifications when they fire. */
@RunWith(RobolectricTestRunner::class)
class AlertSchedulerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private val fireAt = Instant.parse("2027-01-10T14:00:00Z")

    @Test
    fun aPlannedAlertIsRegisteredAsAnAlarmAtItsFireTime() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        AlertScheduler(context).schedule(listOf(PlannedAlert(AlertType.Reminder, "launch-1", fireAt)))

        val alarms = shadowOf(alarmManager).scheduledAlarms
        assertEquals(listOf(fireAt.toEpochMilli()), alarms.map { it.triggerAtMs })
        assertEquals("exact when permitted", 0L, alarms.single().windowLengthMs)
    }

    @Test
    fun anAlertFallsBackToAnInexactAlarmWhenTheExactAlarmPermissionIsNotGranted() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        AlertScheduler(context).schedule(listOf(PlannedAlert(AlertType.Reminder, "launch-1", fireAt)))

        val alarms = shadowOf(alarmManager).scheduledAlarms
        assertEquals(1, alarms.size)
        assertNotEquals("must fall back to an inexact alarm", 0L, alarms.single().windowLengthMs)
        assertTrue(alarms.single().allowWhileIdle)
    }

    @Test
    fun eachAlertTypeHasItsOwnNotificationChannel() {
        NotificationChannels.create(context)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ids = manager.notificationChannels.map { it.id }.toSet()
        assertEquals(setOf("reminders", "status_changes", "target_time_changes"), ids)
    }

    @Test
    fun aFiredAlertPostsANotificationOnItsChannelThatOpensTheLaunch() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        AlertScheduler(context).schedule(listOf(PlannedAlert(AlertType.StatusChange, "launch-9", fireAt)))

        shadowOf(alarmManager).scheduledAlarms.single().operation!!.send()
        shadowOf(Looper.getMainLooper()).idle()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(manager).allNotifications.single()
        assertEquals("status_changes", posted.channelId)
        val tap = shadowOf(posted.contentIntent!!).savedIntent
        assertEquals(MainActivity::class.java.name, tap.component?.className)
        assertEquals("launch-9", tap.getStringExtra(AlertScheduler.EXTRA_LAUNCH_ID))
    }

    @Test
    fun alertsAreScheduledAgainAfterThePhoneRestarts() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        // Relative to the real clock: the restart path ignores alerts already in the past.
        val fireAt = Instant.now().plusSeconds(3600)
        AlertScheduler(context).schedule(listOf(PlannedAlert(AlertType.Reminder, "launch-1", fireAt)))
        // A restart wipes every alarm.
        shadowOf(alarmManager).scheduledAlarms.forEach { alarmManager.cancel(it.operation!!) }
        assertEquals(0, shadowOf(alarmManager).scheduledAlarms.size)

        context.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(fireAt.toEpochMilli()), shadowOf(alarmManager).scheduledAlarms.map { it.triggerAtMs })
    }

    @Test
    fun cancellingALaunchRemovesItsAlarmsEvenAfterARestart() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val soon = Instant.now().plusSeconds(3600)
        val scheduler = AlertScheduler(context)
        scheduler.schedule(
            listOf(
                PlannedAlert(AlertType.Reminder, "launch-1", soon),
                PlannedAlert(AlertType.Reminder, "launch-2", soon.plusSeconds(60)),
            ),
        )

        scheduler.cancelFor("launch-1")
        shadowOf(alarmManager).scheduledAlarms.forEach { alarmManager.cancel(it.operation!!) } // restart
        context.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(soon.plusSeconds(60).toEpochMilli()), shadowOf(alarmManager).scheduledAlarms.map { it.triggerAtMs })
    }
}
