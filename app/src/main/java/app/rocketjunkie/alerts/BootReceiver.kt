package app.rocketjunkie.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.rocketjunkie.RocketJunkieApp
import kotlin.concurrent.thread

/**
 * A restart, or an update of the app, removes every alarm it had set. This sets them again without
 * waiting for the app to be opened (#39): the reminder of each followed Launch from what was last heard
 * of it, and any alert that quiet hours were holding.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? RocketJunkieApp ?: return
        Log.i(TAG, "setting reminders again after ${intent.action}")
        val pending = goAsync()
        // Reading what was heard is disk work, which does not belong on the main thread.
        thread {
            try {
                app.launchListEnvironment().let { it.alerts?.rescheduleFromMemory(); it.eventAlerts?.rescheduleFromMemory() }
                NotificationAlertScheduler(context, quietHours = app.quietHoursGate).rearmHeld()
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "BootReceiver"
    }
}
