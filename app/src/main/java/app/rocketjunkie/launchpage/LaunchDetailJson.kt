package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.LaunchListJson
import app.rocketjunkie.launchlist.LaunchListJson.instant
import app.rocketjunkie.launchlist.LaunchListJson.text
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant

/** `GET /launches/:id`: the Launch plus how fresh it is. */
data class LaunchDetailResponse(val dataAsOf: Instant?, val serverTime: Instant, val detail: LaunchDetail)

/** Reads the body of `GET /launches/:id` (docs/api.md). Unknown fields are ignored. */
object LaunchDetailJson {
    /** @throws JSONException when the body is not a Launch at all. */
    fun parse(body: String, fallbackServerTime: Instant): LaunchDetailResponse {
        val root = JSONObject(body)
        val serverTime = instant(root, "serverTime") ?: fallbackServerTime
        val detail = detail(root.getJSONObject("launch"), serverTime) ?: throw JSONException("Not a Launch")
        return LaunchDetailResponse(instant(root, "dataAsOf"), serverTime, detail)
    }

    /**
     * The Launch with [id] as the list's body holds it, to show while the detail loads. The mission
     * summary comes from the detail only, so it is left out.
     */
    fun fromList(body: String, id: String, serverTime: Instant): LaunchDetail? {
        val array = JSONObject(body).optJSONArray("launches") ?: return null
        val o = (0 until array.length()).firstNotNullOfOrNull { i -> array.optJSONObject(i)?.takeIf { text(it, "id") == id } }
        return o?.let { detail(it, serverTime) }?.copy(missionDescription = null)
    }

    private fun detail(o: JSONObject, serverTime: Instant): LaunchDetail? {
        val launch = LaunchListJson.launch(o, serverTime) ?: return null
        val scrub = o.optJSONObject("scrub")
        return LaunchDetail(
            launch = launch,
            agency = text(o, "agency"),
            mission = text(o, "mission"),
            missionDescription = text(o, "missionDescription"),
            windowStart = instant(o, "windowStart"),
            streams = items(o.optJSONArray("streams"), ::stream),
            references = items(o.optJSONArray("references"), ::reference),
            scrub = scrub?.let { ApiScrub(text(it, "evidence"), provenance(it.optJSONObject("provenance"))) },
            previousLaunchId = text(o, "previousLaunchId"),
            nextLaunchId = text(o, "nextLaunchId"),
        )
    }

    private fun <T : Any> items(array: JSONArray?, read: (JSONObject) -> T?): List<T> = buildList {
        for (i in 0 until (array?.length() ?: 0)) {
            add(read(array?.optJSONObject(i) ?: continue) ?: continue)
        }
    }

    private fun stream(o: JSONObject): ApiStream? {
        return ApiStream(
            id = text(o, "id") ?: return null,
            url = text(o, "url") ?: return null,
            title = text(o, "title"),
            publisher = text(o, "publisher"),
            language = text(o, "language"),
            ll2Type = o.optJSONObject("ll2Type")?.let { text(it, "name") },
            playbackKind = text(o, "playbackKind"),
            hidden = o.optBoolean("hidden"),
            live = o.optBoolean("live"),
            provenance = provenance(o.optJSONObject("provenance")) ?: return null,
        )
    }

    private fun reference(o: JSONObject): ApiReference? {
        return ApiReference(
            id = text(o, "id") ?: return null,
            url = text(o, "url") ?: return null,
            title = text(o, "title"),
            kind = text(o, "kind"),
            about = text(o, "about"),
            aboutName = text(o, "aboutName"),
            provenance = provenance(o.optJSONObject("provenance")) ?: return null,
        )
    }

    /** Null for anything that is not Asserted or Derived: such a match is Unverified to us. */
    private fun provenance(o: JSONObject?): Provenance? {
        if (o == null) return null
        val type = when (text(o, "class")) {
            "Asserted" -> ProvenanceClass.ASSERTED
            "Derived" -> ProvenanceClass.DERIVED
            else -> return null
        }
        val agent = o.optJSONObject("agent")
        val fields = o.optJSONArray("fields")
        return Provenance(
            type = type,
            agentName = agent?.let { text(it, "name") },
            agentVersion = agent?.let { text(it, "version") },
            method = text(o, "method"),
            retrievedAt = instant(o, "retrievedAt"),
            sourceUrl = text(o, "sourceUrl"),
            fields = (0 until (fields?.length() ?: 0)).mapNotNull { fields?.optString(it)?.takeIf(String::isNotEmpty) },
        )
    }
}
