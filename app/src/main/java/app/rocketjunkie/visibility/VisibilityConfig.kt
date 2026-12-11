package app.rocketjunkie.visibility

/**
 * Every threshold the Visibility estimate uses, in one place. These are starting guesses, to be
 * tuned from "Did you see it?" feedback (issue #20).
 */
data class VisibilityConfig(
    /** Likely needs the Pad at most this far from Home. */
    val likelyWithinKm: Double = 150.0,
    /** Possible at night or twilight needs the Pad at most this far from Home. */
    val possibleWithinKm: Double = 250.0,
    /** Likely needs sky cover at Home at or under this. */
    val maxSkyCoverPercent: Int = 50,
    /** The sun counts as up above this elevation: sunrise and sunset, allowing for refraction. */
    val dayAboveSunElevationDegrees: Double = -0.833,
    /** Below this elevation it is night; between this and day it is twilight (astronomical). */
    val nightBelowSunElevationDegrees: Double = -18.0,
) {
    companion object {
        val Default = VisibilityConfig()
    }
}
