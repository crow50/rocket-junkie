package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.weather.SkyForecast
import java.time.Duration
import java.time.Instant

/** The user's answer to "Did you see it?" for a Launch they followed. */
enum class SightingAnswer { Saw, DidNot, Skipped }

/**
 * Why a Launch was not seen, asked after "Didn't" (#20). Only [TooFar] says the distance estimate was
 * wrong; with no sky cover data, clouds and not looking say nothing about distance.
 */
enum class SightingReason { TooFar, Clouds, NotLooking }

/**
 * What the estimate had when the question was answered (#20 part 3): the numbers a later change could tune
 * from, such as the sky cover threshold. Kept on the phone with the answer and nowhere else.
 */
data class SightingContext(
    /** Great-circle distance from Home to the Pad, to the nearest kilometre. */
    val distanceKm: Int,
    /** The sun at Home at the Target time, in degrees, to the nearest degree. */
    val sunElevationDegrees: Int,
    val sun: SunPosition,
    /** Forecast sky cover at Home from "Weather where you are", or null when that is off or did not reach. */
    val skyCoverPercent: Int?,
    /** How far the distances had been tuned from their start when the answer was given, in percent. */
    val tunedPercent: Int,
)

/**
 * One answer, for one Launch. Kept only on this phone and never sent to our server. A [reason] is
 * only given with [SightingAnswer.DidNot]; answers saved before the reason was asked have none, and
 * answers saved before the [context] was kept have none.
 */
data class Sighting(
    val launchId: String,
    val answer: SightingAnswer,
    val reason: SightingReason? = null,
    val context: SightingContext? = null,
)

/**
 * The context of an answer about [launch] from [home]: what the estimate had, judged by [config] (the
 * thresholds as tuned so far) with the sky cover from [sky] when the user opted in to it. Null when it has
 * no estimate, such as a Launch with no Pad position or without a Target time known to the hour.
 */
fun sightingContext(launch: ApiLaunch, home: GeoPoint?, config: VisibilityConfig, sky: SkyForecast?): SightingContext? {
    val pad = launch.padPosition ?: return null
    val target = launch.targetTime ?: return null
    if (home == null) return null
    val estimate = estimateVisibility(home, pad, target, launch.targetTimePrecision, sky?.skyCoverAt(target), config) ?: return null
    return SightingContext(
        distanceKm = Math.round(estimate.distanceKm).toInt(),
        sunElevationDegrees = Math.round(sunElevationDegrees(home, target)).toInt(),
        sun = estimate.sun,
        skyCoverPercent = estimate.skyCoverPercent,
        tunedPercent = config.tunedPercent,
    )
}

/**
 * How answers move the Visibility distances (issue #20). Each "Saw it" widens both distances, each
 * "Didn't, too far or too low" narrows them, by [STEP_PERCENT] of their starting values, and they never
 * go further than [LIMIT_PERCENT] from it either way. Skipping changes nothing, and neither does "Didn't"
 * because of clouds or because nobody was looking. An older "Didn't" with no reason still narrows. Sky cover and the sun's thresholds
 * stay as they started.
 */
object VisibilityTuning {
    const val STEP_PERCENT = 5
    const val LIMIT_PERCENT = 30

    /** The thresholds after [sightings], applied in order, so an answer at a limit is a step back off it. */
    fun config(sightings: List<Sighting>): VisibilityConfig {
        val start = VisibilityConfig.Default
        var percent = 0
        for (sighting in sightings) {
            val step = when (sighting.answer) {
                SightingAnswer.Saw -> STEP_PERCENT
                SightingAnswer.DidNot -> when (sighting.reason) {
                    null, SightingReason.TooFar -> -STEP_PERCENT
                    SightingReason.Clouds, SightingReason.NotLooking -> 0
                }
                SightingAnswer.Skipped -> 0
            }
            percent = (percent + step).coerceIn(-LIMIT_PERCENT, LIMIT_PERCENT)
        }
        if (percent == 0) return start
        val scale = 1 + percent / 100.0
        return start.copy(
            likelyWithinKm = start.likelyWithinKm * scale,
            possibleWithinKm = start.possibleWithinKm * scale,
            tunedPercent = percent,
        )
    }
}

/**
 * The Launch to ask "Did you see it?" about, or null. Only a Launch the user follows that has lifted off
 * (In flight, or flown with an outcome; not a scrub, not Date TBD or Time TBD), once its Target time plus [askAfter] has passed and until
 * it is no longer recent ([recentFor], when the list drops it), that was Likely or Possible to be seen
 * from Home by the thresholds in [config], and that has not been answered before. When there are
 * several, the most recent.
 */
fun launchToAskAbout(
    launches: List<ApiLaunch>,
    followed: Set<String>,
    home: GeoPoint?,
    sightings: List<Sighting>,
    now: Instant,
    askAfter: Duration,
    recentFor: Duration,
    config: VisibilityConfig,
): ApiLaunch? {
    if (home == null) return null
    val answered = sightings.mapTo(HashSet()) { it.launchId }
    return launches
        .filter { it.id in followed && it.id !in answered && it.state.hasLiftedOff() && !it.dateTbd && !it.timeTbd }
        .filter { launch ->
            val target = launch.targetTime ?: return@filter false
            val pad = launch.padPosition ?: return@filter false
            if (now.isBefore(target.plus(askAfter)) || target.isBefore(now.minus(recentFor))) return@filter false
            // The estimate it had: sky cover was never known, as for the chip.
            val estimate = estimateVisibility(home, pad, target, launch.targetTimePrecision, skyCoverPercent = null, config = config)
            estimate?.visibility == Visibility.Likely || estimate?.visibility == Visibility.Possible
        }
        .maxByOrNull { it.targetTime!! }
}

private fun LaunchState.hasLiftedOff() = this == LaunchState.IN_FLIGHT || this == LaunchState.SUCCESS || this == LaunchState.FAILURE
