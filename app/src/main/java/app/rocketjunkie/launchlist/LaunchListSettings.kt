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
    /** How many of the next Launches the "Live now / Next up" strip shows after the live ones. */
    val stripNextUp: Int = LiveStrip.DEFAULT_NEXT_COUNT,
    /** How long before the Target time each reminder for a followed Launch comes; none turns them off. */
    /** How long after a followed Launch's Target time the list asks "Did you see it?" (issue #20). */
    val askAfter: Duration = Duration.ofMinutes(30),
    val reminderPoints: List<Duration> = listOf(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10)),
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
            stripNextUp = prefs.getInt(STRIP_NEXT_UP, d.stripNextUp).coerceAtLeast(0),
            askAfter = minutes(ASK_AFTER, d.askAfter),
            reminderPoints = prefs.getStringSet(REMINDER_POINTS, null)
                ?.mapNotNull { it.toLongOrNull()?.let(Duration::ofMinutes) }
                ?.sortedDescending()
                ?: d.reminderPoints,
        )
    }

    fun save(settings: LaunchListSettings) {
        require(!settings.staleAfter.isNegative && !settings.recentFor.isNegative) { "Durations cannot be negative" }
        require(!settings.askAfter.isNegative) { "Durations cannot be negative" }
        require(settings.stripNextUp >= 0) { "The strip cannot show fewer than none" }
        require(settings.reminderPoints.all { it >= Duration.ofMinutes(1) }) { "A reminder comes before the Launch" }
        require(settings.refreshEvery >= Duration.ofMinutes(1)) { "Refreshing more than once a minute is too often" }
        prefs.edit()
            .putLong(STALE_AFTER, settings.staleAfter.toMinutes())
            .putLong(REFRESH_EVERY, settings.refreshEvery.toMinutes())
            .putLong(RECENT_FOR, settings.recentFor.toMinutes())
            .putInt(STRIP_NEXT_UP, settings.stripNextUp)
            .putLong(ASK_AFTER, settings.askAfter.toMinutes())
            .putStringSet(REMINDER_POINTS, settings.reminderPoints.map { it.toMinutes().toString() }.toSet())
            .apply()
    }

    private fun minutes(key: String, default: Duration): Duration =
        if (prefs.contains(key)) Duration.ofMinutes(prefs.getLong(key, 0)) else default

    private companion object {
        const val STALE_AFTER = "stale_after_minutes"
        const val REFRESH_EVERY = "refresh_every_minutes"
        const val RECENT_FOR = "recent_for_minutes"
        const val STRIP_NEXT_UP = "strip_next_up"
        const val ASK_AFTER = "ask_after_minutes"
        const val REMINDER_POINTS = "reminder_points_minutes"
    }
}
