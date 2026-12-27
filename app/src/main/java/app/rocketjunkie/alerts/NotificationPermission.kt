package app.rocketjunkie.alerts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * When to explain notifications and then ask for leave to show them: from Android 13 alerts are silent without it (#91).
 * The system's own dialog is shown once only, so a "no" is not asked about again; before it, the app's own line says why. A
 * "Maybe later" at that line is asked about again at the next Follow, once more at most.
 */
class NotificationPermissionPrompt(private val context: Context) {
    private val prefs = context.getSharedPreferences("notification_prompt", Context.MODE_PRIVATE)

    /** True while the app should explain and then ask: the permission is missing, the system has not been asked, and "Maybe later" was said fewer than twice. */
    fun shouldExplain(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        return !prefs.getBoolean(ASKED, false) && prefs.getInt(DECLINED, 0) < MAX_DECLINES
    }

    /** The person went on to the system dialog, which is about to show; it is never asked for again. */
    fun markAsked() {
        prefs.edit().putBoolean(ASKED, true).apply()
    }

    /** The person said "Maybe later" at the app's own line. */
    fun declined() {
        prefs.edit().putInt(DECLINED, prefs.getInt(DECLINED, 0) + 1).apply()
    }

    /**
     * Whether the person has had their say, so a notice that notifications are off is fair: the system dialog was shown, or they
     * said "Maybe later", or the phone is older than Android 13 and asks nothing.
     */
    fun answered(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || prefs.getBoolean(ASKED, false) || prefs.getInt(DECLINED, 0) > 0

    private companion object {
        const val ASKED = "asked"
        const val DECLINED = "declined"
        const val MAX_DECLINES = 2
    }
}
