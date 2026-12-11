package app.rocketjunkie.visibility

import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The app's estimate that a Launch can be seen with the naked eye from Home. Never a promise. */
enum class Visibility { Likely, Possible, Unlikely }

/**
 * Estimates Visibility for a Launch from its [pad], seen from [home] at [targetTime], given the sky
 * cover at Home if known (null when unknown). Returns null when the Launch gets no Visibility.
 */
fun estimateVisibility(
    home: GeoPoint,
    pad: GeoPoint,
    targetTime: Instant,
    targetTimePrecision: String?,
    skyCoverPercent: Int?,
    config: VisibilityConfig = VisibilityConfig.Default,
): Visibility? {
    // Without the hour the sun's position is unknown, so Date TBD and Time TBD get no Visibility.
    // Precision is LL2's value as given (ADR 0005); anything not known to be this fine gets none.
    if (targetTimePrecision !in PRECISIONS_KNOWN_TO_THE_HOUR) return null
    val distanceKm = greatCircleKm(home, pad)
    val dark = sunPositionAt(home, targetTime, config) != SunPosition.Day
    val skyKnown = skyCoverPercent != null
    val near = distanceKm <= config.likelyWithinKm
    return when {
        skyCoverPercent != null && skyCoverPercent > config.maxSkyCoverPercent -> Visibility.Unlikely
        near && dark && skyKnown -> Visibility.Likely
        // Near but in daylight, or sky cover unknown (which caps Likely at Possible).
        near -> Visibility.Possible
        distanceKm <= config.possibleWithinKm && dark -> Visibility.Possible
        else -> Visibility.Unlikely
    }
}

private val PRECISIONS_KNOWN_TO_THE_HOUR = setOf("Second", "Minute", "Hour")

private const val EARTH_RADIUS_KM = 6_371.0

private fun greatCircleKm(a: GeoPoint, b: GeoPoint): Double {
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2).let { it * it } + cos(lat1) * cos(lat2) * sin(dLon / 2).let { it * it }
    return 2 * EARTH_RADIUS_KM * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
