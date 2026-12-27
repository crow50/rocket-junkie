package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.NotificationManager
import android.os.Looper
import android.provider.Settings
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.MainActivity
import app.rocketjunkie.launchlist.MutableClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager

/**
 * Seam: what [NotificationAlertScheduler] puts on the phone. Observed through Robolectric's
 * notification manager, alarm manager and the intent a tap would start.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationAlertSchedulerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val clock = MutableClock(Instant.parse("2027-03-01T00:00:00Z"))
    private val scheduler = NotificationAlertScheduler(context, ZoneId.of("America/New_York"), clock)

    private fun reminder(lead: Duration, at: String) = Reminder("l-42", "Falcon 9 | Starlink 12-3", lead, Instant.parse(at))

    private fun alarmTimes() = shadowOf(alarms).scheduledAlarms.map { Instant.ofEpochMilli(it.triggerAtMs).toString() }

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
    fun anEventReminderNamesItsTypeAndOpensTheEventPage() {
        scheduler.showReminder("event:7", "US EVA-103", Duration.ofMinutes(10), noun = "Spacewalk")
        scheduler.showReminder("event:8", "Crew-13 Relocation", Duration.ofHours(1))

        val texts = shadowOf(notifications).allNotifications.map { it.extras.getString("android.text") }.toSet()
        assertEquals(setOf("Spacewalk starts in 10 minutes", "Event starts in 1 h"), texts)
        val shown = shadowOf(notifications).allNotifications.first { it.extras.getString("android.title") == "US EVA-103" }
        assertEquals("reminders", shown.channelId)
        // The Event's follow key is also its page key, so a tap opens its page.
        assertEquals("event:7", shadowOf(shown.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }

    @Test
    fun aMovedEventSaysItMovedNotThatItsTargetTimeDid() {
        scheduler.post(TargetTimeChanged("event:7", "US EVA-103", Instant.parse("2027-03-01T10:00:00Z"), Instant.parse("2027-03-01T15:00:00Z"), "Spacewalk"))
        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("time_changes", shown.channelId)
        assertEquals("Spacewalk moved from 05:00 to Mon 1 Mar, 10:00 EST (5 h later)", shown.extras.getString("android.text"))
    }

    @Test
    fun aScrubIsLabelledAsOurInference() {
        scheduler.post(StatusChanged("l-42", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "Scrubbed"))

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("Status: Scrubbed, inferred by us (was Go for Launch)", shown.extras.getString("android.text"))
    }

    @Test
    fun aStreamGoingLiveHasItsOwnChannelAndOpensWatchWithThatStream() {
        scheduler.post(StreamWentLive("l-42", "Falcon 9 | Starlink 12-3", streamId = "s-9", label = "SpaceX webcast", matchedByUs = false))

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("stream_live", shown.channelId)
        assertEquals("Stream is live: SpaceX webcast", shown.extras.getString("android.text"))
        val tap = shadowOf(shown.contentIntent).savedIntent
        assertEquals("l-42", tap.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
        assertEquals("s-9", tap.getStringExtra(MainActivity.EXTRA_STREAM_ID))
        // Muting the channel mutes only these alerts.
        val channels = notifications.notificationChannels.map { it.id }
        assertTrue("stream_live" in channels && channels.size > 1)
    }

    @Test
    fun aStreamWeMatchedIsSaidToBeThirdPartyAndOurs() {
        scheduler.post(StreamWentLive("l-42", "Falcon 9 | Starlink 12-3", "s-9", "Some channel", matchedByUs = true))

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("Stream is live: Some channel (third-party, matched by us)", shown.extras.getString("android.text"))
    }

    @Test
    fun aStreamEndingReplacesTheLiveAlertAndOpensTheLaunchPage() {
        scheduler.post(StreamWentLive("l-42", "Falcon 9 | Starlink 12-3", "s-9", null, matchedByUs = false))
        scheduler.post(StreamEnded("l-42", "Falcon 9 | Starlink 12-3", "s-9", null))

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("stream_live", shown.channelId)
        assertEquals("Stream ended", shown.extras.getString("android.text"))
        val tap = shadowOf(shown.contentIntent).savedIntent
        assertEquals("l-42", tap.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
        assertEquals(null, tap.getStringExtra(MainActivity.EXTRA_STREAM_ID))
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
        assertEquals("Target time moved from Fri 5 Mar, 07:00 to Sat 6 Mar, 10:30 EST (1 d 3 h later)", shown.extras.getString("android.text"))
        assertEquals("l-42", shadowOf(shown.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }

    @Test
    fun aMoveOnTheSameDayShowsTheTimeItMovedFromWithoutTheDayAndSaysByHowMuch() {
        scheduler.post(TargetTimeChanged("l-42", "Falcon 9", from = Instant.parse("2027-03-05T21:01:00Z"), to = Instant.parse("2027-03-05T21:10:00Z")))
        scheduler.post(TargetTimeChanged("l-43", "Electron", from = Instant.parse("2027-03-05T21:10:00Z"), to = Instant.parse("2027-03-05T20:55:00Z")))

        val texts = shadowOf(notifications).allNotifications.map { it.extras.getString("android.text") }
        assertEquals(
            setOf(
                "Target time moved from 16:01 to Fri 5 Mar, 16:10 EST (9 min later)",
                "Target time moved from 16:10 to Fri 5 Mar, 15:55 EST (15 min earlier)",
            ),
            texts.toSet(),
        )
    }

    @Test
    fun aPlaceholderReplacedByARealTimeSaysItIsConfirmed() {
        scheduler.post(
            TargetTimeChanged("l-42", "Starship", from = Instant.parse("2027-03-05T21:00:00Z"), to = Instant.parse("2027-03-05T21:01:35Z"), confirmed = true),
        )
        assertEquals("Target time confirmed: Fri 5 Mar, 16:01 EST", shadowOf(notifications).allNotifications.single().extras.getString("android.text"))
    }

    @Test
    fun reminderGoesOffAtItsTimeOnTheReminderChannelAndOpensTheLaunch() {
        scheduler.replaceReminders(
            "l-42",
            setOf(Reminder("l-42", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-05T11:50:00Z"))),
        )

        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertEquals(Instant.parse("2027-03-05T11:50:00Z").toEpochMilli(), alarm.triggerAtMs)

        // The alarm goes through the app's own receiver, which holds alerts in quiet hours by the real clock
        // (22:00 to 07:00 by default). This test is about the reminder, not the hour it runs at, so quiet hours are off.
        (context.applicationContext as app.rocketjunkie.RocketJunkieApp).quietHoursStore.save(QuietHoursSettings(enabled = false))

        // Robolectric 4.14 exposes the alarm's PendingIntent only through this deprecated field; its suggested
        // replacement (auto-scheduling alarms and moving the clock) would test a different thing.
        @Suppress("DEPRECATION")
        val fire = alarm.operation!!
        fire.send()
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

    @Test
    fun aReminderWhoseTimeHasPassedIsNotSet() {
        scheduler.replaceReminders(
            "l-42",
            setOf(
                reminder(Duration.ofHours(1), "2027-02-28T23:30:00Z"),
                reminder(Duration.ofMinutes(10), "2027-03-01T00:20:00Z"),
            ),
        )

        assertEquals(listOf("2027-03-01T00:20:00Z"), alarmTimes())
    }

    /** Alarms are not exact, so a reminder can still be on its way after its time. */
    @Test
    fun aDueReminderNotYetDeliveredSurvivesARefresh() {
        val reminders = setOf(reminder(Duration.ofMinutes(10), "2027-03-01T00:20:00Z"))
        scheduler.replaceReminders("l-42", reminders)
        clock.now = Instant.parse("2027-03-01T00:21:00Z")
        scheduler.replaceReminders("l-42", reminders)

        assertEquals(listOf("2027-03-01T00:20:00Z"), alarmTimes())
    }

    @Test
    fun aTargetMovedSoThatAReminderIsAlreadyPastCancelsItsOldAlarm() {
        scheduler.replaceReminders("l-42", setOf(reminder(Duration.ofHours(1), "2027-03-02T00:00:00Z")))
        scheduler.replaceReminders("l-42", setOf(reminder(Duration.ofHours(1), "2027-02-28T23:30:00Z")))

        assertEquals(emptyList<String>(), alarmTimes())
    }

    private fun theAlarm() = shadowOf(alarms).scheduledAlarms.single()

    @Test
    fun withPermissionToSetExactAlarmsAReminderIsExactAndGoesOffInDoze() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.replaceReminders("l-42", setOf(reminder(Duration.ofMinutes(10), "2027-03-05T11:50:00Z")))

        assertEquals(ShadowAlarmManager.WINDOW_EXACT, theAlarm().windowLengthMs)
        assertTrue(theAlarm().isAllowWhileIdle)
    }

    @Test
    fun withoutPermissionAReminderIsStillSetAndStillGoesOffInDozeThoughNotExactly() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        scheduler.replaceReminders("l-42", setOf(reminder(Duration.ofMinutes(10), "2027-03-05T11:50:00Z")))

        assertEquals(ShadowAlarmManager.WINDOW_HEURISTIC, theAlarm().windowLengthMs)
        assertTrue(theAlarm().isAllowWhileIdle)
    }

    @Test
    fun aReminderSetBeforePermissionWasGivenBecomesExactAtTheNextSync() {
        val reminders = setOf(reminder(Duration.ofMinutes(10), "2027-03-05T11:50:00Z"))
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        scheduler.replaceReminders("l-42", reminders)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.replaceReminders("l-42", reminders)

        assertEquals(ShadowAlarmManager.WINDOW_EXACT, theAlarm().windowLengthMs)
    }

    /** Permission can be taken away between asking and setting; the system then refuses the exact alarm. */
    @Test
    @Config(shadows = [RefusingAlarmManager::class])
    fun aReminderIsStillSetWhenPermissionWasTakenAwayJustAfterItWasChecked() {
        val staleCheck = NotificationAlertScheduler(context, ZoneId.of("America/New_York"), clock, FakeExactAlarmSetup(allowed = true))

        staleCheck.replaceReminders("l-42", setOf(reminder(Duration.ofMinutes(10), "2027-03-05T11:50:00Z")))

        assertEquals(ShadowAlarmManager.WINDOW_HEURISTIC, theAlarm().windowLengthMs)
    }

    @Test
    fun theSettingsScreenAsksForPermissionForThisApp() {
        val intent = AndroidExactAlarmSetup(context).settingsIntent()

        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, intent.action)
        assertEquals("package:app.rocketjunkie", intent.dataString)
    }

    @Test
    fun theNoticeIsRememberedAsDismissedAcrossRestarts() {
        assertFalse(AndroidExactAlarmSetup(context).promptDismissed)
        AndroidExactAlarmSetup(context).promptDismissed = true
        assertTrue(AndroidExactAlarmSetup(context).promptDismissed)
    }
}

/** An alarm manager that refuses exact alarms, as the system does once the permission has gone. */
@Implements(AlarmManager::class)
class RefusingAlarmManager : ShadowAlarmManager() {
    @Implementation
    override fun setExactAndAllowWhileIdle(type: Int, triggerAtMillis: Long, operation: PendingIntent) {
        throw SecurityException("Exact alarms are not allowed")
    }
}
