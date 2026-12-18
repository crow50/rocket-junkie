package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant

/** Turns planned alerts into alarms on the phone. Alerts are scheduled on-device (ADR-0002). */
class AlertScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private val prefs = context.getSharedPreferences("scheduled_alerts", Context.MODE_PRIVATE)

    fun schedule(alerts: List<PlannedAlert>) {
        persist(alerts)
        register(alerts)
    }

    /** Alarms do not survive a restart, so the boot receiver registers the saved alerts again. */
    fun rescheduleAfterRestart(now: Instant = Instant.now()) {
        register(saved().filter { it.fireAt.isAfter(now) })
    }

    /** Drops every saved alert for a Launch, for example when its Target time moves or it is unfollowed. */
    fun cancelFor(launchId: String) {
        val (gone, kept) = saved().partition { it.launchId == launchId }
        gone.forEach { alarmManager.cancel(pendingIntentFor(it)) }
        prefs.edit().putStringSet(KEY, kept.map(::encode).toSet()).commit()
    }

    private fun persist(alerts: List<PlannedAlert>) {
        val all = saved() + alerts
        prefs.edit().putStringSet(KEY, all.map(::encode).toSet()).commit()
    }

    private fun saved(): List<PlannedAlert> =
        prefs.getStringSet(KEY, emptySet()).orEmpty().map(::decode)

    private fun encode(a: PlannedAlert) = "${a.type}|${a.launchId}|${a.fireAt.toEpochMilli()}|${a.silent}"

    private fun decode(s: String): PlannedAlert {
        val (type, id, at, silent) = s.split("|")
        return PlannedAlert(AlertType.valueOf(type), id, Instant.ofEpochMilli(at.toLong()), silent.toBoolean())
    }

    private fun register(alerts: List<PlannedAlert>) {
        alerts.forEach { alert ->
            val at = alert.fireAt.toEpochMilli()
            val pending = pendingIntentFor(alert)
            // Exact alarms need a permission the user can revoke (Android 12+); degrade, don't crash.
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }
    }

    private fun canScheduleExact() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun pendingIntentFor(alert: PlannedAlert): PendingIntent {
        val intent = Intent().setClassName(context, "app.rocketjunkie.alerts.AlertReceiver")
            .putExtra(EXTRA_LAUNCH_ID, alert.launchId)
            .putExtra(EXTRA_TYPE, alert.type.name)
            .putExtra(EXTRA_SILENT, alert.silent)
        val requestCode = "${alert.launchId}|${alert.type}|${alert.fireAt}".hashCode()
        return PendingIntent.getBroadcast(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val KEY = "alerts"
        const val EXTRA_LAUNCH_ID = "launchId"
        const val EXTRA_TYPE = "type"
        const val EXTRA_SILENT = "silent"
    }
}
