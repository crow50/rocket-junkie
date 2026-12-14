package app.rocketjunkie.launchlist

import android.content.Context
import java.time.Duration

/** The list screen's settings, with the defaults the brief gives. */
data class LaunchListSettings(
    /** Data older than this gets a stale-data warning. */
    val staleAfter: Duration = Duration.ofMinutes(30),
    /** How often the list refreshes while the screen is visible. */
    val refreshEvery: Duration = Duration.ofMinutes(5),
    /** How long a flown or Scrubbed Launch stays in Recent. */
    val recentFor: Duration = Duration.ofHours(24),
)

/** Keeps [LaunchListSettings] in the app's private preferences. Nothing here reaches the network. */
class LaunchListSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("launch_list_settings", Context.MODE_PRIVATE)

    fun settings(): LaunchListSettings {
        val d = LaunchListSettings()
        return LaunchListSettings(
            staleAfter = minutes(STALE_AFTER, d.staleAfter),
            refreshEvery = minutes(REFRESH_EVERY, d.refreshEvery),
            recentFor = minutes(RECENT_FOR, d.recentFor),
        )
    }

    fun save(settings: LaunchListSettings) {
        require(!settings.staleAfter.isNegative && !settings.recentFor.isNegative) { "Durations cannot be negative" }
        require(settings.refreshEvery >= Duration.ofMinutes(1)) { "Refreshing more than once a minute is too often" }
        prefs.edit()
            .putLong(STALE_AFTER, settings.staleAfter.toMinutes())
            .putLong(REFRESH_EVERY, settings.refreshEvery.toMinutes())
            .putLong(RECENT_FOR, settings.recentFor.toMinutes())
            .apply()
    }

    private fun minutes(key: String, default: Duration): Duration =
        if (prefs.contains(key)) Duration.ofMinutes(prefs.getLong(key, 0)) else default

    private companion object {
        const val STALE_AFTER = "stale_after_minutes"
        const val REFRESH_EVERY = "refresh_every_minutes"
        const val RECENT_FOR = "recent_for_minutes"
    }
}
