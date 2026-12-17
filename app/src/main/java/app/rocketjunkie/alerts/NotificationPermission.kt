package app.rocketjunkie.alerts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Whether to ask for leave to show notifications now: from Android 13 alerts are silent without it.
 * Asked once only, so a "no" is not asked about again at every start.
 */
class NotificationPermissionPrompt(private val context: Context) {
    private val prefs = context.getSharedPreferences("notification_prompt", Context.MODE_PRIVATE)

    /** True the first time it is called while the permission is missing. */
    fun claim(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        if (prefs.getBoolean(ASKED, false)) return false
        prefs.edit().putBoolean(ASKED, true).apply()
        return true
    }

    private companion object {
        const val ASKED = "asked"
    }
}
