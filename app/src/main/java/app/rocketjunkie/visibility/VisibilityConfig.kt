package app.rocketjunkie.visibility

/**
 * Every threshold the Visibility estimate uses, in one place. These are starting guesses; the two
 * distances are tuned on the phone from the user's "Did you see it?" answers (see [VisibilityTuning]).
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
    /** How far the two distances have been moved from their starting values by the user's answers, in percent. */
    val tunedPercent: Int = 0,
) {
    companion object {
        val Default = VisibilityConfig()
    }
}
