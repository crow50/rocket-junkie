package app.rocketjunkie.follow

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.LaunchVisibility
import app.rocketjunkie.visibility.Visibility
import app.rocketjunkie.visibility.launchVisibility

/** The Visibility of [launch] from [home] to follow by, or null when it has no estimate. */
fun visibilityAtHome(launch: ApiLaunch, home: GeoPoint?): Visibility? =
    (launchVisibility(launch, home) as? LaunchVisibility.Estimated)?.estimate?.visibility

/** [visibilityAtHome] for each Launch, by id. */
fun visibilitiesAtHome(launches: List<ApiLaunch>, home: GeoPoint?): Map<String, Visibility?> =
    launches.associate { it.id to visibilityAtHome(it, home) }
