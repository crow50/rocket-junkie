package app.rocketjunkie.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.rocketjunkie.MainActivity
import app.rocketjunkie.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shows alerts as Android notifications, one channel per alert type. */
class NotificationAlertScheduler(
    private val context: Context,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : AlertScheduler {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override fun replaceReminders(launchId: String, reminders: Set<Reminder>) {
        TODO("reminders")
    }

    override fun post(alert: ChangeAlert) {
        val (channel, text) = when (alert) {
            is StatusChanged -> STATUS_CHANNEL to "Status: ${alert.to} (was ${alert.from})"
            is TargetTimeChanged -> TIME_CHANNEL to "Target time moved to ${TIME_FORMAT.format(alert.to.atZone(zone))}"
        }
        ensureChannels()
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(alert.launchName)
            .setContentText(text)
            .setContentIntent(openLaunch(alert.launchId))
            .setAutoCancel(true)
            .build()
        notifications.notify(alert.launchId, channel.hashCode(), notification)
    }

    private fun ensureChannels() {
        notifications.createNotificationChannels(
            listOf(
                NotificationChannel(STATUS_CHANNEL, "Status changes", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(TIME_CHANNEL, "Target time changes", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun openLaunch(launchId: String): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction("app.rocketjunkie.OPEN_LAUNCH/$launchId")
            .putExtra(MainActivity.EXTRA_LAUNCH_ID, launchId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val STATUS_CHANNEL = "status_changes"
        const val TIME_CHANNEL = "time_changes"

        private val TIME_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm zzz", Locale.ENGLISH)
    }
}
