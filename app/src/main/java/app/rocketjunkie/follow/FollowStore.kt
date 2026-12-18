package app.rocketjunkie.follow

import android.content.Context

/** Follow choices kept on the device only; they never leave the phone (ADR-0002). */
class FollowStore(context: Context) {
    private val prefs = context.getSharedPreferences("follows", Context.MODE_PRIVATE)

    fun choiceFor(launchId: String): FollowChoice? =
        prefs.getString(launchId, null)?.let { FollowChoice.valueOf(it) }

    fun setChoice(launchId: String, choice: FollowChoice) {
        prefs.edit().putString(launchId, choice.name).commit()
    }

    fun clearChoice(launchId: String) {
        prefs.edit().remove(launchId).commit()
    }
}
