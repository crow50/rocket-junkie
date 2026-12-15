package app.rocketjunkie.theme

import android.content.Context

/** The theme the viewer wants. [SYSTEM] follows the phone's setting. */
enum class ThemeChoice {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/** Keeps the [ThemeChoice] in the app's private preferences. */
class ThemeStore(context: Context) {
    private val prefs = context.getSharedPreferences("theme", Context.MODE_PRIVATE)

    fun choice(): ThemeChoice =
        ThemeChoice.entries.firstOrNull { it.name == prefs.getString(CHOICE, null) } ?: ThemeChoice.SYSTEM

    fun save(choice: ThemeChoice) {
        prefs.edit().putString(CHOICE, choice.name).apply()
    }

    private companion object {
        const val CHOICE = "choice"
    }
}
