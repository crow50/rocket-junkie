package app.rocketjunkie.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** One channel per alert type, so the user can tune each in system settings. */
object NotificationChannels {
    fun idFor(type: AlertType): String = when (type) {
        AlertType.Reminder -> "reminders"
        AlertType.StatusChange -> "status_changes"
        AlertType.TargetTimeChange -> "target_time_changes"
    }

    fun titleFor(type: AlertType): String = when (type) {
        AlertType.Reminder -> "Launch coming up"
        AlertType.StatusChange -> "Launch status changed"
        AlertType.TargetTimeChange -> "Launch time changed"
    }

    private fun nameFor(type: AlertType): String = when (type) {
        AlertType.Reminder -> "Launch reminders"
        AlertType.StatusChange -> "Status changes"
        AlertType.TargetTimeChange -> "Target time changes"
    }

    fun create(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        AlertType.values().forEach { type ->
            manager.createNotificationChannel(
                NotificationChannel(idFor(type), nameFor(type), NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }
}
