package app.rocketjunkie.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.rocketjunkie.RocketJunkieApp
import app.rocketjunkie.launchlist.resyncAlertsFromSavedList
import kotlin.concurrent.thread

/**
 * The system tells the app when the user gives it permission to set exact alarms. Reminders set before
 * that are not exact, so they are set again now, from the saved list, rather than at the next time the
 * app is opened. (Taking the permission away is not announced: Android removes the exact alarms and
 * they return when the app is next opened.)
 */
class ExactAlarmPermissionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? RocketJunkieApp ?: return
        Log.i(TAG, "the system reported a change to the exact alarm permission")
        val pending = goAsync()
        // Reading the saved list is disk work, which does not belong on the main thread.
        thread {
            try {
                app.launchListEnvironment().resyncAlertsFromSavedList()
                Log.i(TAG, "reminders set again from the saved list")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "ExactAlarmReceiver"
    }
}
