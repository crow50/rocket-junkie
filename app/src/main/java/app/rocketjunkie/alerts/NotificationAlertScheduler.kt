package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.rocketjunkie.MainActivity
import app.rocketjunkie.R
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Shows alerts as Android notifications, one channel per alert type. Reminders are alarms that go
 * off at their time and are shown by [ReminderReceiver]. Quiet hours and surviving reboot and Doze
 * are #39.
 */
class NotificationAlertScheduler(
    private val context: Context,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : AlertScheduler {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Which reminder leads (in seconds) have an alarm set, per Launch, so stale ones can be cancelled. */
    private val pending = context.getSharedPreferences("reminder_alarms", Context.MODE_PRIVATE)

    override fun replaceReminders(launchId: String, reminders: Set<Reminder>) {
        val wanted = reminders.map { it.lead.seconds.toString() }.toSet()
        for (stale in pending.getStringSet(launchId, emptySet()).orEmpty() - wanted) {
            alarms.cancel(reminderAlarm(launchId, "", stale.toLong()))
        }
        for (reminder in reminders) {
            val alarm = reminderAlarm(reminder.launchId, reminder.launchName, reminder.lead.seconds)
            alarms.set(AlarmManager.RTC_WAKEUP, reminder.at.toEpochMilli(), alarm)
        }
        pending.edit().apply { if (wanted.isEmpty()) remove(launchId) else putStringSet(launchId, wanted) }.apply()
    }

    override fun post(alert: ChangeAlert) {
        when (alert) {
            is StatusChanged ->
                show(alert.launchId, alert.launchName, STATUS_CHANNEL, "Status: ${alert.to} (was ${alert.from})")
            is TargetTimeChanged ->
                show(
                    alert.launchId,
                    alert.launchName,
                    TIME_CHANNEL,
                    "Target time moved to ${TIME_FORMAT.format(alert.to.atZone(zone))}",
                )
        }
    }

    internal fun showReminder(launchId: String, launchName: String, lead: Duration) {
        val text = if (lead.toMinutes() % 60 == 0L) "T-${lead.toHours()} h" else "T-${lead.toMinutes()} min"
        show(launchId, launchName, REMINDER_CHANNEL, text)
    }

    private fun show(launchId: String, launchName: String, channel: String, text: String) {
        ensureChannels()
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(launchName)
            .setContentText(text)
            .setContentIntent(openLaunch(launchId))
            .setAutoCancel(true)
            .build()
        notifications.notify(launchId, channel.hashCode(), notification)
    }

    private fun ensureChannels() {
        notifications.createNotificationChannels(
            listOf(
                NotificationChannel(REMINDER_CHANNEL, "Launch reminders", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(STATUS_CHANNEL, "Status changes", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(TIME_CHANNEL, "Target time changes", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun reminderAlarm(launchId: String, launchName: String, leadSeconds: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ReminderReceiver::class.java)
                // The data makes each reminder's alarm distinct, so one can be replaced or cancelled alone.
                .setData(Uri.parse("rocketjunkie://reminder/${Uri.encode(launchId)}/$leadSeconds"))
                .putExtra(EXTRA_LAUNCH_ID, launchId)
                .putExtra(EXTRA_LAUNCH_NAME, launchName)
                .putExtra(EXTRA_LEAD_SECONDS, leadSeconds),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openLaunch(launchId: String): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction("app.rocketjunkie.OPEN_LAUNCH/$launchId")
            .putExtra(MainActivity.EXTRA_LAUNCH_ID, launchId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val REMINDER_CHANNEL = "reminders"
        const val STATUS_CHANNEL = "status_changes"
        const val TIME_CHANNEL = "time_changes"

        internal const val EXTRA_LAUNCH_ID = "app.rocketjunkie.alerts.LAUNCH_ID"
        internal const val EXTRA_LAUNCH_NAME = "app.rocketjunkie.alerts.LAUNCH_NAME"
        internal const val EXTRA_LEAD_SECONDS = "app.rocketjunkie.alerts.LEAD_SECONDS"

        private val TIME_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm zzz", Locale.ENGLISH)
    }
}

/** Shows a reminder when its alarm goes off. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationAlertScheduler(context).showReminder(
            launchId = intent.getStringExtra(NotificationAlertScheduler.EXTRA_LAUNCH_ID) ?: return,
            launchName = intent.getStringExtra(NotificationAlertScheduler.EXTRA_LAUNCH_NAME) ?: return,
            lead = Duration.ofSeconds(intent.getLongExtra(NotificationAlertScheduler.EXTRA_LEAD_SECONDS, 0)),
        )
    }
}
