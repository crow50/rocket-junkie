package app.rocketjunkie.launches

import java.time.Instant
import org.json.JSONObject

/** A Launch as the list shows it, read from the read API (docs/api.md). */
data class Launch(
    val id: String,
    val name: String,
    val status: String?,
    val targetTime: Instant?,
    val dateTbd: Boolean,
    val timeTbd: Boolean,
    val agency: String?,
    val pad: String?,
)

/** The body of `GET /launches`. */
data class LaunchList(val dataAsOf: Instant?, val launches: List<Launch>) {
    companion object {
        /** Reads a `GET /launches` body. Throws [org.json.JSONException] for a body not in that shape. */
        fun parse(json: String): LaunchList {
            val root = JSONObject(json)
            val items = root.getJSONArray("launches")
            return LaunchList(
                dataAsOf = root.instantOrNull("dataAsOf"),
                launches = (0 until items.length()).map { launch(items.getJSONObject(it)) },
            )
        }

        private fun launch(o: JSONObject) = Launch(
            id = o.getString("id"),
            name = o.getString("name"),
            status = o.stringOrNull("status"),
            targetTime = o.instantOrNull("targetTime"),
            dateTbd = o.getBoolean("dateTbd"),
            timeTbd = o.getBoolean("timeTbd"),
            agency = o.stringOrNull("agency"),
            pad = o.optJSONObject("pad")?.stringOrNull("name"),
        )

        private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else getString(key)

        private fun JSONObject.instantOrNull(key: String): Instant? = stringOrNull(key)?.let(Instant::parse)
    }
}
