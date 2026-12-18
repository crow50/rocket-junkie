package app.rocketjunkie.alerts

import app.rocketjunkie.launch.Launch
import app.rocketjunkie.launch.Visibility
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

enum class AlertType { Reminder, StatusChange, TargetTimeChange }

data class PlannedAlert(val type: AlertType, val launchId: String, val fireAt: Instant, val silent: Boolean = false)

data class AlertSettings(
    val quietStart: LocalTime,
    val quietEnd: LocalTime,
    val visibleLaunchesOverrideQuietHours: Boolean,
    val zone: ZoneId,
)

object AlertPlanner {
    private val reminderOffsets = listOf(Duration.ofMinutes(60), Duration.ofMinutes(10))

    /** Precisions that pin the hour. Anything else, or an unseen value, is Date TBD or Time TBD. */
    private val timeKnownPrecisions = setOf("Second", "Minute", "Hour")

    fun remindersFor(launch: Launch, settings: AlertSettings, now: Instant): List<PlannedAlert> {
        if (launch.targetTimePrecision !in timeKnownPrecisions) return emptyList()
        return reminderOffsets.map { PlannedAlert(AlertType.Reminder, launch.id, launch.targetTime.minus(it)) }
            .filter { it.fireAt.isAfter(now) }
            .map { it.copy(silent = settings.isQuiet(it.fireAt) && !settings.overrides(launch)) }
    }

    /** Alerts for what changed between two versions of a Launch, fired at [now]. */
    fun changesBetween(before: Launch, after: Launch, settings: AlertSettings, now: Instant): List<PlannedAlert> {
        val silent = settings.isQuiet(now) && !settings.overrides(after)
        return buildList {
            if (after.targetTimePrecision !in timeKnownPrecisions) return@buildList
            if (before.status != after.status) add(PlannedAlert(AlertType.StatusChange, after.id, now, silent))
            if (before.targetTime != after.targetTime) add(PlannedAlert(AlertType.TargetTimeChange, after.id, now, silent))
        }
    }
}

/** Quiet hours may wrap midnight (22:00-07:00). Start is inclusive, end exclusive. */
private fun AlertSettings.isQuiet(at: Instant): Boolean {
    val time = at.atZone(zone).toLocalTime()
    return if (quietStart <= quietEnd) time >= quietStart && time < quietEnd
    else time >= quietStart || time < quietEnd
}

private fun AlertSettings.overrides(launch: Launch): Boolean =
    visibleLaunchesOverrideQuietHours &&
        (launch.visibility == Visibility.Likely || launch.visibility == Visibility.Possible)
