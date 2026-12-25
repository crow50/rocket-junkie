package app.rocketjunkie.weather

import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/**
 * Forecast sky cover for the user's own place (issue #16, part 3), fetched from a weather service only
 * if the user switched on "Weather where you are". [place] is Home rounded to one decimal, which is all
 * that was ever sent: about 11 km.
 */
data class SkyForecast(
    val latitude: Double,
    val longitude: Double,
    /** For example "National Weather Service". */
    val source: String,
    /** Text the service asks to be shown with it (MET Norway's CC BY 4.0), or null. */
    val credit: String?,
    val retrievedAt: Instant,
    /** When it should be fetched again. */
    val expiresAt: Instant,
    /** Epoch seconds and percent, hourly, oldest first. */
    val points: List<Pair<Long, Int>>,
) {
    /** The forecast hour nearest [time], or null when the forecast does not reach within 90 minutes of it. */
    fun skyCoverAt(time: Instant): Int? {
        val nearest = points.minByOrNull { abs(it.first - time.epochSecond) } ?: return null
        return nearest.second.takeIf { abs(nearest.first - time.epochSecond) <= NEAR.seconds }
    }

    private companion object {
        val NEAR: Duration = Duration.ofMinutes(90)
    }
}

/** A degree rounded to one decimal: about 11 km, which is what leaves the phone when the user opts in. */
fun roundedForWeather(degrees: Double): Double = Math.round(degrees * 10.0) / 10.0
