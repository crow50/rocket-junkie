package app.rocketjunkie.launchlist

import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.watch.StreamLanguage
import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/** Reads the body of `GET /launches` (docs/api.md). Unknown fields are ignored. */
object LaunchListJson {
    /**
     * @param fallbackServerTime used when the body has no `serverTime` (the merged API has none yet):
     * the server's `Date` header if there was one, otherwise the phone's clock.
     * @throws JSONException when the body is not a Launch list at all.
     */
    fun parse(
        body: String,
        fallbackServerTime: Instant,
        phone: List<Locale> = StreamLanguage.phoneLanguages(),
    ): LaunchListResponse {
        val root = JSONObject(body)
        val serverTime = instant(root, "serverTime") ?: fallbackServerTime
        val array = root.getJSONArray("launches")
        val launches = buildList {
            for (i in 0 until array.length()) {
                // One unreadable Launch must not hide the rest of the list.
                launch(array.optJSONObject(i) ?: continue, serverTime, phone)?.let(::add)
            }
        }
        return LaunchListResponse(dataAsOf = instant(root, "dataAsOf"), serverTime = serverTime, launches = launches)
    }

    /** One Launch object, as it appears in the list and under `launch` in the detail response. */
    internal fun launch(
        o: JSONObject,
        serverTime: Instant,
        phone: List<Locale> = StreamLanguage.phoneLanguages(),
    ): ApiLaunch? {
        val id = text(o, "id") ?: return null
        val name = text(o, "name") ?: return null
        val status = text(o, "status")
        val targetTime = instant(o, "targetTime")
        val precision = text(o, "targetTimePrecision")
        val flags = tbdFlags(o, targetTime, precision)
        // The Worker says which category a status is (#47), so a status LL2 adds later needs no app release; without it, unknown.
        val state = LaunchState.fromWire(text(o, "state")) ?: LaunchState.UNKNOWN
        val windowEnd = instant(o, "windowEnd")
        // The API gives the instant after which the Launch is overdue; by the server's time it is overdue at or after it. Null: never.
        val overdue = instant(o, "overdueAfter")?.let { !serverTime.isBefore(it) } ?: false
        val pad = o.optJSONObject("pad")
        return ApiLaunch(
            id = id,
            name = name,
            status = status,
            targetTime = targetTime,
            targetTimePrecision = precision,
            dateTbd = flags.first,
            timeTbd = flags.second,
            windowEnd = windowEnd,
            rocket = text(o, "rocket"),
            padName = pad?.let { text(it, "name") },
            padPosition = pad?.let(::position),
            state = state,
            overdue = overdue,
            watchUrl = watchUrl(o, phone),
            watchStreamId = playableStreamId(o, phone),
            liveStreamId = liveStreamId(o, phone),
            previousLaunchId = text(o, "previousLaunchId"),
            padWeather = padWeather(o),
        )
    }

    /** The API's `weather` of a Launch or of a landing, or null when there is none or it is not readable. */
    internal fun padWeather(o: JSONObject): PadWeather? {
        val w = o.optJSONObject("weather") ?: return null
        val sky = w.optDouble("skyCoverPercent", Double.NaN)
        if (sky.isNaN() || sky < 0 || sky > 100) return null
        return PadWeather(
            skyCoverPercent = Math.round(sky).toInt(),
            forecastFor = instant(w, "forecastFor") ?: return null,
            source = text(w, "source") ?: return null,
            credit = text(w, "credit"),
        )
    }

    /** The Pad's position, only when both coordinates are numbers. */
    private fun position(pad: JSONObject): GeoPoint? {
        if (pad.isNull("latitude") || pad.isNull("longitude")) return null
        val latitude = pad.optDouble("latitude", Double.NaN)
        val longitude = pad.optDouble("longitude", Double.NaN)
        return if (latitude.isNaN() || longitude.isNaN()) null else GeoPoint(latitude, longitude)
    }

    /**
     * The Streams that may be shown: not hidden, and Asserted or Derived (never Unverified). In the
     * API's ranking with the phone's language first, the same order the Launch page's picker uses.
     */
    private fun showableStreams(o: JSONObject, phone: List<Locale>): Sequence<JSONObject> {
        val streams = o.optJSONArray("streams") ?: return emptySequence()
        val showable = (0 until streams.length())
            .mapNotNull { streams.optJSONObject(it) }
            .filter { stream ->
                val provenance = stream.optJSONObject("provenance")?.let { text(it, "class") }
                !stream.optBoolean("hidden") && (provenance == "Asserted" || provenance == "Derived")
            }
        return StreamLanguage.order(showable, phone) { text(it, "language") }.asSequence()
    }

    /** The first Stream, in that order, that may be shown. */
    private fun watchUrl(o: JSONObject, phone: List<Locale>): String? =
        showableStreams(o, phone).firstNotNullOfOrNull { text(it, "url") }

    /** The id of the first showable Stream, in that order, that plays in the app: a `youtube` Stream whose address gives a video id (#90). */
    private fun playableStreamId(o: JSONObject, phone: List<Locale>): String? = showableStreams(o, phone)
        .filter { text(it, "playbackKind") == "youtube" && text(it, "url")?.let(app.rocketjunkie.watch.StreamPlayback::embeddedVideoId) != null }
        .firstNotNullOfOrNull { text(it, "id") }

    /**
     * The id of the first showable Stream that is live and plays in the app. The API's `live` is
     * already false when LL2 says the webcast is off and on a scrubbed try (docs/api.md), so it is
     * trusted as given (ADR-0006).
     */
    private fun liveStreamId(o: JSONObject, phone: List<Locale>): String? = showableStreams(o, phone)
        .filter { text(it, "playbackKind") == "youtube" && it.optBoolean("live") }
        .firstNotNullOfOrNull { text(it, "id") }

    /** (dateTbd, timeTbd): the API's flags, or, if absent, derived from the precision as given. */
    private fun tbdFlags(o: JSONObject, targetTime: Instant?, precision: String?): Pair<Boolean, Boolean> {
        val hasFlags = o.has("dateTbd") && o.has("timeTbd")
        val (dateTbd, timeTbd) = if (hasFlags) {
            o.optBoolean("dateTbd") to o.optBoolean("timeTbd")
        } else {
            when (precision?.trim()?.lowercase()) {
                "second", "minute", "hour" -> false to false
                "morning", "afternoon", "day" -> false to true
                else -> true to false
            }
        }
        // Without a target time there is nothing to count down to or to place by day.
        return if (targetTime == null) true to false else dateTbd to (timeTbd && !dateTbd)
    }

    internal fun text(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }

    internal fun instant(o: JSONObject, key: String): Instant? {
        val s = text(o, key) ?: return null
        return try {
            Instant.parse(s)
        } catch (e: DateTimeException) {
            null
        }
    }

    internal val UTC: ZoneOffset = ZoneOffset.UTC
}
