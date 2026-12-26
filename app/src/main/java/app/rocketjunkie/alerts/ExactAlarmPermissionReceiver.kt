package app.rocketjunkie.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.rocketjunkie.RocketJunkieApp
import kotlin.concurrent.thread

/**
 * The system tells the app when the user gives it permission to set exact alarms. Reminders set before
 * that are not exact, so they are set again now, from what the phone last heard of each followed Launch
 * (the list or a push), rather than at the next time the app is opened. (Taking the permission away is not announced: Android removes the exact alarms and
 * they return when the app is next opened.)
 */
class ExactAlarmPermissionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? RocketJunkieApp ?: return
        Log.i(TAG, "the system reported a change to the exact alarm permission")
        val pending = goAsync()
        // Reading what was heard is disk work, which does not belong on the main thread.
        thread {
            try {
                app.launchListEnvironment().let { it.alerts?.rescheduleFromMemory(); it.eventAlerts?.rescheduleFromMemory() }
                Log.i(TAG, "reminders set again from what was last heard")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "ExactAlarmReceiver"
    }
}
