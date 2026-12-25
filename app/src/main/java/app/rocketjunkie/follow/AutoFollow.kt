package app.rocketjunkie.follow

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.weather.SkyForecast
import app.rocketjunkie.visibility.VisibilityConfig
import app.rocketjunkie.visibility.Visibility
import app.rocketjunkie.visibility.estimate
import app.rocketjunkie.visibility.launchVisibility

/** The Visibility of [launch] from [home] to follow by, or null when it has no estimate. */
fun visibilityAtHome(
    launch: ApiLaunch,
    home: GeoPoint?,
    config: VisibilityConfig = VisibilityConfig.Default,
    sky: SkyForecast? = null,
): Visibility? =
    launchVisibility(launch, home, config, sky).estimate?.visibility

/** [visibilityAtHome] for each Launch, by id. */
fun visibilitiesAtHome(
    launches: List<ApiLaunch>,
    home: GeoPoint?,
    config: VisibilityConfig = VisibilityConfig.Default,
    sky: SkyForecast? = null,
): Map<String, Visibility?> = launches.associate { it.id to visibilityAtHome(it, home, config, sky) }
