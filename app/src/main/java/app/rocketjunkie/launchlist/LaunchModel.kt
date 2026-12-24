package app.rocketjunkie.launchlist

import app.rocketjunkie.visibility.GeoPoint
import java.time.Instant

/**
 * The read API's `state` category (issue #5), which tells the row how to show its timing.
 *
 * The backend does not serve `state` yet (the merged #5 returns only `status` as Launch Library 2
 * gives it). Until it does, [fromStatus] derives the category on the phone from the status name.
 * When the API starts sending `state`, [fromWire] takes precedence and nothing else changes.
 */
enum class LaunchState {
    GO,
    TO_BE_CONFIRMED,
    HOLD,
    IN_FLIGHT,
    SUCCESS,
    FAILURE,
    SCRUBBED,
    UNKNOWN,
    ;

    /** True once the try is over: it has an outcome and no countdown. */
    val isOutcome: Boolean get() = this == SUCCESS || this == FAILURE || this == SCRUBBED

    companion object {
        /** The category names the brief gives for the API's `state` field; null for anything else. */
        fun fromWire(name: String?): LaunchState? = when (name) {
            "go" -> GO
            "to-be-confirmed" -> TO_BE_CONFIRMED
            "hold" -> HOLD
            "in-flight" -> IN_FLIGHT
            "success" -> SUCCESS
            "failure" -> FAILURE
            "scrubbed" -> SCRUBBED
            "unknown" -> UNKNOWN
            else -> null
        }

        /**
         * Maps a Launch Library 2 status name to a category. Unseen names are [UNKNOWN]; the
         * name itself is still shown as given. A scrub is ours, not LL2's, so [scrubbed] wins.
         */
        fun fromStatus(status: String?, scrubbed: Boolean): LaunchState {
            if (scrubbed) return SCRUBBED
            return when (status?.trim()?.lowercase()) {
                "go for launch" -> GO
                "to be confirmed", "to be determined" -> TO_BE_CONFIRMED
                "on hold" -> HOLD
                "launch in flight" -> IN_FLIGHT
                "launch successful", "payload deployed" -> SUCCESS
                "launch failure", "launch was a partial failure" -> FAILURE
                else -> UNKNOWN
            }
        }
    }
}

/**
 * The forecast sky cover over the Pad at the Launch's Target time (#16), fetched by our Worker from a
 * weather service. It is the weather at the Pad, not over the viewer.
 */
data class PadWeather(
    val skyCoverPercent: Int,
    /** The forecast hour it is for. */
    val forecastFor: Instant,
    /** The service it came from, for example "National Weather Service". */
    val source: String,
    /** Text the service asks to be shown with it (MET Norway's CC BY 4.0), or null. */
    val credit: String?,
)

/** One Launch as the read API returns it, with only what the list screen uses. */
data class ApiLaunch(
    val id: String,
    val name: String,
    /** Status as Launch Library 2 gives it. Shown as given, including names we do not know. */
    val status: String?,
    val targetTime: Instant?,
    /** Target time precision as given, for example "Hour", "Day" or "Month". */
    val targetTimePrecision: String?,
    val dateTbd: Boolean,
    val timeTbd: Boolean,
    val windowEnd: Instant?,
    val rocket: String?,
    val padName: String?,
    /** Where the Pad is, when the API gives both coordinates. Visibility is worked out from it. */
    val padPosition: GeoPoint? = null,
    val state: LaunchState,
    /** The API's `overdue` flag, or, until it is served, our own reading of the same rule. */
    val overdue: Boolean,
    /** The best Stream to watch, if any may be shown. */
    val watchUrl: String? = null,
    /**
     * The first Stream, in the API's ranking, that is live now and can be watched in the app: a
     * `youtube` Stream that is not hidden and is Asserted or Derived. Null when there is none; the
     * Launch's status plays no part in it.
     */
    val liveStreamId: String? = null,
    /** The id of the scrubbed try this one follows, if any. */
    val previousLaunchId: String? = null,
    /** The forecast cloud over the Pad at the Target time, when the Worker has one. */
    val padWeather: PadWeather? = null,
)

/** `GET /launches`: the Launches plus how fresh they are. */
data class LaunchListResponse(
    /** When the backend last polled successfully; null before its first poll. */
    val dataAsOf: Instant?,
    /** The server's clock when it answered; used for data age so a wrong phone clock does not matter. */
    val serverTime: Instant,
    val launches: List<ApiLaunch>,
)
