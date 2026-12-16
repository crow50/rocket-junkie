package app.rocketjunkie.follow

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.Visibility
import app.rocketjunkie.visibility.estimateVisibility

/**
 * The Visibility of [launch] from [home], or null when it has none to follow by: no Home or Pad
 * position, a Date TBD or Time TBD Launch, or a try that is already over. Sky cover is not known
 * yet (#16), so none is given.
 */
fun visibilityAtHome(launch: ApiLaunch, home: GeoPoint?): Visibility? {
    val pad = launch.padPosition
    val targetTime = launch.targetTime
    if (home == null || pad == null || targetTime == null) return null
    if (launch.dateTbd || launch.timeTbd || launch.state.isOutcome || launch.overdue) return null
    return estimateVisibility(home, pad, targetTime, launch.targetTimePrecision, skyCoverPercent = null)
}

/** [visibilityAtHome] for each Launch, by id. */
fun visibilitiesAtHome(launches: List<ApiLaunch>, home: GeoPoint?): Map<String, Visibility?> =
    launches.associate { it.id to visibilityAtHome(it, home) }
