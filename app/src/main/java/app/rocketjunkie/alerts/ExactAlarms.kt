package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Permission to set exact alarms, which only the user can give. Without it a reminder can arrive up to
 * an hour after its time, so the app asks, and keeps working if the answer is no.
 */
interface ExactAlarmSetup {
    fun canSetExactAlarms(): Boolean

    /** The system screen where the user turns "Alarms and reminders" on for this app. */
    fun settingsIntent(): Intent

    /** The user chose "Not now" on the notice, so it is not shown again. */
    var promptDismissed: Boolean
}

class AndroidExactAlarmSetup(private val context: Context) : ExactAlarmSetup {
    private val prefs = context.getSharedPreferences("exact_alarm_setup", Context.MODE_PRIVATE)

    // Before Android 12 exact alarms need no permission.
    override fun canSetExactAlarms(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    override fun settingsIntent(): Intent =
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))

    override var promptDismissed: Boolean
        get() = prefs.getBoolean(DISMISSED, false)
        set(value) = prefs.edit().putBoolean(DISMISSED, value).apply()

    private companion object {
        const val DISMISSED = "prompt_dismissed"
    }
}
