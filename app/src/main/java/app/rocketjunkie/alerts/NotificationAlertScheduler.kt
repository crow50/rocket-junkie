package app.rocketjunkie.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.rocketjunkie.MainActivity
import app.rocketjunkie.R

/** Shows alerts as Android notifications, one channel per alert type. */
class NotificationAlertScheduler(private val context: Context) : AlertScheduler {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override fun replaceReminders(launchId: String, reminders: Set<Reminder>) {
        TODO("reminders")
    }

    override fun post(alert: ChangeAlert) {
        val text = when (alert) {
            is StatusChanged -> "Status: ${alert.to} (was ${alert.from})"
            is TargetTimeChanged -> TODO("time changes")
        }
        notifications.createNotificationChannel(
            NotificationChannel(STATUS_CHANNEL, "Status changes", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val notification = Notification.Builder(context, STATUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(alert.launchName)
            .setContentText(text)
            .setContentIntent(openLaunch(alert.launchId))
            .setAutoCancel(true)
            .build()
        notifications.notify(alert.launchId, 0, notification)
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
    }
}
