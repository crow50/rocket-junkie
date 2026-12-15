package app.rocketjunkie.launchlist

import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset

/** Reads the body of `GET /launches` (docs/api.md). Unknown fields are ignored. */
object LaunchListJson {
    /**
     * @param fallbackServerTime used when the body has no `serverTime` (the merged API has none yet):
     * the server's `Date` header if there was one, otherwise the phone's clock.
     * @throws JSONException when the body is not a Launch list at all.
     */
    fun parse(body: String, fallbackServerTime: Instant): LaunchListResponse {
        val root = JSONObject(body)
        val serverTime = instant(root, "serverTime") ?: fallbackServerTime
        val array = root.getJSONArray("launches")
        val launches = buildList {
            for (i in 0 until array.length()) {
                // One unreadable Launch must not hide the rest of the list.
                launch(array.optJSONObject(i) ?: continue, serverTime)?.let(::add)
            }
        }
        return LaunchListResponse(dataAsOf = instant(root, "dataAsOf"), serverTime = serverTime, launches = launches)
    }

    /** One Launch object, as it appears in the list and under `launch` in the detail response. */
    internal fun launch(o: JSONObject, serverTime: Instant): ApiLaunch? {
        val id = text(o, "id") ?: return null
        val name = text(o, "name") ?: return null
        val status = text(o, "status")
        val targetTime = instant(o, "targetTime")
        val precision = text(o, "targetTimePrecision")
        val flags = tbdFlags(o, targetTime, precision)
        val scrubbed = !o.isNull("scrub") && o.has("scrub")
        val state = LaunchState.fromWire(text(o, "state")) ?: LaunchState.fromStatus(status, scrubbed)
        val windowEnd = instant(o, "windowEnd")
        val overdue = if (o.has("overdue") && !o.isNull("overdue")) {
            o.optBoolean("overdue")
        } else {
            LaunchTiming.isOverdue(state, flags.first, flags.second, targetTime, windowEnd, serverTime)
        }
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
            state = state,
            overdue = overdue,
            watchUrl = watchUrl(o),
            liveStreamId = liveStreamId(o),
        )
    }

    /** The first Stream, in the API's ranking, that may be shown: not hidden, not Unverified. */
    private fun watchUrl(o: JSONObject): String? {
        val streams = o.optJSONArray("streams") ?: return null
        for (i in 0 until streams.length()) {
            val stream = streams.optJSONObject(i) ?: continue
            val provenance = stream.optJSONObject("provenance")?.let { text(it, "class") }
            if (stream.optBoolean("hidden") || (provenance != "Asserted" && provenance != "Derived")) continue
            return text(stream, "url") ?: continue
        }
        return null
    }

    /** The id of the first Stream, in the API's ranking, that is live and may be watched in the app. */
    private fun liveStreamId(o: JSONObject): String? {
        val streams = o.optJSONArray("streams") ?: return null
        for (i in 0 until streams.length()) {
            val stream = streams.optJSONObject(i) ?: continue
            val provenance = stream.optJSONObject("provenance")?.let { text(it, "class") }
            if (stream.optBoolean("hidden") || (provenance != "Asserted" && provenance != "Derived")) continue
            if (text(stream, "playbackKind") != "youtube" || !stream.optBoolean("live")) continue
            return text(stream, "id") ?: continue
        }
        return null
    }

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
