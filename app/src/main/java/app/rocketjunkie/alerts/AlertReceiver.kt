package app.rocketjunkie.alerts

import androidx.core.app.NotificationCompat
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.rocketjunkie.MainActivity
import app.rocketjunkie.R

/** Posts the notification for an alarm that has fired. Tapping it opens the Launch. */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val launchId = intent.getStringExtra(AlertScheduler.EXTRA_LAUNCH_ID) ?: return
        val type = intent.getStringExtra(AlertScheduler.EXTRA_TYPE)
            ?.let { runCatching { AlertType.valueOf(it) }.getOrNull() } ?: return
        val silent = intent.getBooleanExtra(AlertScheduler.EXTRA_SILENT, false)

        NotificationChannels.create(context)
        val open = Intent(context, MainActivity::class.java)
            .putExtra(AlertScheduler.EXTRA_LAUNCH_ID, launchId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(
            context, launchId.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, NotificationChannels.idFor(type))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(NotificationChannels.titleFor(type))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setSilent(silent)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify("$launchId|$type".hashCode(), notification)
    }
}
