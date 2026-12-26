package app.rocketjunkie.visibility

import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The app's estimate that a Launch can be seen with the naked eye from Home. Never a promise. */
enum class Visibility { Likely, Possible, Unlikely }

/** Which of the agreed rules settled an estimate, and the level it gives. */
enum class VisibilityRule(val visibility: Visibility) {
    /** Sky cover at Home is over the limit, whatever else holds. */
    Overcast(Visibility.Unlikely),

    /** Near, dark and clear: the only way to Likely. */
    NearDarkClear(Visibility.Likely),

    /** Near and dark, but sky cover is unknown, which caps Likely at Possible. */
    NearDarkSkyUnknown(Visibility.Possible),

    NearDaylight(Visibility.Possible),

    /** Farther than near but still in range, and dark. */
    FartherDark(Visibility.Possible),

    /** Farther than near but still in range, in daylight. */
    FartherDaylight(Visibility.Unlikely),

    /** The Pad is out of range. */
    TooFar(Visibility.Unlikely),
}

/** An estimate together with what went into it, so the app can explain it. */
data class VisibilityEstimate(
    /** Great-circle distance from Home to the Pad. */
    val distanceKm: Double,
    /** The sun at Home at the Target time. */
    val sun: SunPosition,
    /** Sky cover at Home, or null when it is not known. */
    val skyCoverPercent: Int?,
    val rule: VisibilityRule,
    /** The thresholds it was judged by, so an explanation cannot quote others. */
    val config: VisibilityConfig,
) {
    val visibility: Visibility get() = rule.visibility
}

/**
 * Whether a Target time of this precision is known to the hour. Without the hour the sun's position
 * is unknown, so Date TBD and Time TBD get no Visibility. Precision is LL2's value as given
 * (ADR 0005); anything not known to be this fine gets none.
 */
internal fun isKnownToTheHour(targetTimePrecision: String?): Boolean =
    targetTimePrecision in PRECISIONS_KNOWN_TO_THE_HOUR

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
): VisibilityEstimate? {
    if (!isKnownToTheHour(targetTimePrecision)) return null
    val distanceKm = greatCircleKm(home, pad)
    val sun = sunPositionAt(home, targetTime, config)
    val dark = sun != SunPosition.Day
    val near = distanceKm <= config.likelyWithinKm
    val rule = when {
        skyCoverPercent != null && skyCoverPercent > config.maxSkyCoverPercent -> VisibilityRule.Overcast
        near && !dark -> VisibilityRule.NearDaylight
        near && skyCoverPercent == null -> VisibilityRule.NearDarkSkyUnknown
        near -> VisibilityRule.NearDarkClear
        distanceKm > config.possibleWithinKm -> VisibilityRule.TooFar
        dark -> VisibilityRule.FartherDark
        else -> VisibilityRule.FartherDaylight
    }
    return VisibilityEstimate(distanceKm, sun, skyCoverPercent, rule, config)
}

private val PRECISIONS_KNOWN_TO_THE_HOUR = setOf("Second", "Minute", "Hour")

private const val EARTH_RADIUS_KM = 6_371.0

internal fun greatCircleKm(a: GeoPoint, b: GeoPoint): Double {
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2).let { it * it } + cos(lat1) * cos(lat2) * sin(dLon / 2).let { it * it }
    return 2 * EARTH_RADIUS_KM * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
