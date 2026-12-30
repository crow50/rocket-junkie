package app.rocketjunkie.alerts

import android.content.Context
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * The user's quiet hours (#39): alerts that would arrive inside the window are held until it ends. A
 * Launch that is Likely or Possible to be seen from Home still alerts, if [visibleOverride] is on, so
 * someone can wake for one they could watch. The window is in the phone's own zone, wherever it is.
 */
data class QuietHoursSettings(
    val enabled: Boolean = true,
    val start: LocalTime = LocalTime.of(22, 0),
    val end: LocalTime = LocalTime.of(7, 0),
    val visibleOverride: Boolean = true,
) {
    /**
     * When the window [at] falls in ends, or null when [at] is outside it (or the window is off or empty).
     * A window can cross midnight: 22:00 to 07:00 holds 23:30 and 03:00 until the next 07:00.
     */
    fun heldUntil(at: Instant, zone: ZoneId): Instant? {
        if (!enabled || start == end) return null
        val local = at.atZone(zone)
        val time = local.toLocalTime()
        val inside = if (start < end) time >= start && time < end else time >= start || time < end
        if (!inside) return null
        // The next time the clock reads [end]: today's if it is still ahead, otherwise tomorrow's.
        var endsOn = local.toLocalDate()
        if (!time.isBefore(end)) endsOn = endsOn.plusDays(1)
        return endsOn.atTime(end).atZone(zone).toInstant()
    }
}

/** Where the settings are kept. */
interface QuietHoursStore {
    fun settings(): QuietHoursSettings

    fun save(settings: QuietHoursSettings)
}

/** Keeps them in the app's private preferences. */
class SharedPreferencesQuietHoursStore(context: Context) : QuietHoursStore {
    private val prefs = context.getSharedPreferences("quiet_hours", Context.MODE_PRIVATE)

    override fun settings(): QuietHoursSettings {
        val d = QuietHoursSettings()
        return QuietHoursSettings(
            enabled = prefs.getBoolean(ENABLED, d.enabled),
            start = LocalTime.ofSecondOfDay(prefs.getInt(START, d.start.toSecondOfDay() / 60) * 60L),
            end = LocalTime.ofSecondOfDay(prefs.getInt(END, d.end.toSecondOfDay() / 60) * 60L),
            visibleOverride = prefs.getBoolean(OVERRIDE, d.visibleOverride),
        )
    }

    override fun save(settings: QuietHoursSettings) {
        prefs.edit()
            .putBoolean(ENABLED, settings.enabled)
            .putInt(START, settings.start.toSecondOfDay() / 60)
            .putInt(END, settings.end.toSecondOfDay() / 60)
            .putBoolean(OVERRIDE, settings.visibleOverride)
            .apply()
    }

    private companion object {
        const val ENABLED = "enabled"
        const val START = "start_minute"
        const val END = "end_minute"
        const val OVERRIDE = "visible_override"
    }
}

/**
 * Decides whether an alert about a Launch is held now. [isVisible] says whether the Launch is Likely or
 * Possible to be seen from Home; it is only asked inside the window.
 */
class QuietHoursGate(
    private val store: QuietHoursStore,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val isVisible: (launchId: String) -> Boolean,
) : QuietHours {
    /** When [now]'s quiet window ends, or null when the alert should be shown at once. */
    fun heldUntil(launchId: String, now: Instant): Instant? {
        val settings = store.settings()
        val until = settings.heldUntil(now, zone()) ?: return null
        return if (settings.visibleOverride && isVisible(launchId)) null else until
    }

    override fun isQuiet(launchId: String, at: Instant): Boolean = heldUntil(launchId, at) != null
}
