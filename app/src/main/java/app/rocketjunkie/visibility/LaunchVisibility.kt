package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.ApiLaunch

/** What a Launch has to show about Visibility; a Launch with nothing to show has none of these. */
sealed interface LaunchVisibility {
    /** It would have an estimate if the user had set Home. */
    data object NeedsHome : LaunchVisibility

    data class Estimated(val estimate: VisibilityEstimate) : LaunchVisibility
}

/** The estimate, when there is one to show. */
val LaunchVisibility?.estimate: VisibilityEstimate?
    get() = (this as? LaunchVisibility.Estimated)?.estimate

/**
 * The Visibility of [launch] from [home], or null when it has none: no Pad position, a Date TBD or
 * Time TBD Launch, or a try that is already over. Sky cover is not known yet (#16), so none is given.
 */
fun launchVisibility(launch: ApiLaunch, home: GeoPoint?, config: VisibilityConfig = VisibilityConfig.Default): LaunchVisibility? {
    val pad = launch.padPosition ?: return null
    val targetTime = launch.targetTime ?: return null
    if (launch.dateTbd || launch.timeTbd || launch.state.isOutcome || launch.overdue) return null
    if (!isKnownToTheHour(launch.targetTimePrecision)) return null
    if (home == null) return LaunchVisibility.NeedsHome
    return estimateVisibility(home, pad, targetTime, launch.targetTimePrecision, skyCoverPercent = null, config = config)
        ?.let(LaunchVisibility::Estimated)
}
