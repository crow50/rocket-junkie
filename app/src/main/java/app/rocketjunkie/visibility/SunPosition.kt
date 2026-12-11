package app.rocketjunkie.visibility

import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** A place on Earth in degrees: latitude north positive, longitude east positive. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * The sun's elevation above the horizon, in degrees, seen from [place] at [at], ignoring
 * atmospheric refraction. Uses NOAA's solar position equations (good to well under a degree).
 */
fun sunElevationDegrees(place: GeoPoint, at: Instant): Double {
    val julianDay = at.epochSecond / 86_400.0 + 2_440_587.5
    val t = (julianDay - 2_451_545.0) / 36_525.0 // Julian centuries since J2000

    val meanLongitude = normalizeDegrees(280.46646 + t * (36_000.76983 + t * 0.0003032))
    val meanAnomaly = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
    val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
    val m = Math.toRadians(meanAnomaly)
    val equationOfCenter = sin(m) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
        sin(2 * m) * (0.019993 - 0.000101 * t) +
        sin(3 * m) * 0.000289
    val trueLongitude = meanLongitude + equationOfCenter
    val omega = Math.toRadians(125.04 - 1_934.136 * t)
    val apparentLongitude = Math.toRadians(trueLongitude - 0.00569 - 0.00478 * sin(omega))
    val meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
    val obliquity = Math.toRadians(meanObliquity + 0.00256 * cos(omega))
    val declination = asin(sin(obliquity) * sin(apparentLongitude))

    // Equation of time, in minutes.
    val y = tan(obliquity / 2).let { it * it }
    val l0 = Math.toRadians(meanLongitude)
    val equationOfTime = 4 * Math.toDegrees(
        y * sin(2 * l0) - 2 * eccentricity * sin(m) +
            4 * eccentricity * y * sin(m) * cos(2 * l0) -
            0.5 * y * y * sin(4 * l0) - 1.25 * eccentricity * eccentricity * sin(2 * m),
    )

    val minutesIntoUtcDay = Math.floorMod(at.epochSecond, 86_400L) / 60.0
    val trueSolarMinutes = minutesIntoUtcDay + equationOfTime + 4 * place.longitude
    val hourAngle = Math.toRadians(trueSolarMinutes / 4 - 180)

    val latitude = Math.toRadians(place.latitude)
    val sinElevation = sin(latitude) * sin(declination) + cos(latitude) * cos(declination) * cos(hourAngle)
    return Math.toDegrees(asin(sinElevation.coerceIn(-1.0, 1.0)))
}

private fun normalizeDegrees(degrees: Double): Double = ((degrees % 360) + 360) % 360

/** Whether the sun is up, just below the horizon, or well below it. */
enum class SunPosition { Day, Twilight, Night }

fun sunPositionAt(place: GeoPoint, at: Instant, config: VisibilityConfig = VisibilityConfig.Default): SunPosition {
    val elevation = sunElevationDegrees(place, at)
    return when {
        elevation > config.dayAboveSunElevationDegrees -> SunPosition.Day
        elevation >= config.nightBelowSunElevationDegrees -> SunPosition.Twilight
        else -> SunPosition.Night
    }
}
