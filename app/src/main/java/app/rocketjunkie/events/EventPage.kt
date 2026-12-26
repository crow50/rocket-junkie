package app.rocketjunkie.events

import app.rocketjunkie.imagery.NasaImage
import app.rocketjunkie.imagery.NasaImagesJson
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.LaunchListJson
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.LaunchDetailCache
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.LaunchDetailSource
import app.rocketjunkie.launchpage.Provenance
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** A page LL2 lists for an Event (its `info_urls`), with where it came from. */
data class EventReference(
    val id: String,
    val url: String,
    val title: String?,
    /** LL2's own name for the kind of page, for example "Official Press Kit". */
    val typeName: String?,
    val provenance: Provenance,
)

/** One Event with everything its page shows. */
data class EventDetail(
    /** The same model the list uses, so the page and the row time and label an Event the same way. */
    val event: ApiEvent,
    val description: String?,
    /** Ranked by the API, best first: the same shape as a Launch's, so Watch treats them alike. */
    val streams: List<ApiStream>,
    val references: List<EventReference>,
    val provenance: Provenance?,
    /** Pictures from NASA's library that matched this Event, newest first (#31). */
    val images: List<NasaImage> = emptyList(),
)

class ParsedEvent(val dataAsOf: Instant?, val serverTime: Instant, val detail: EventDetail)

/** Reads the body of `GET /events/:id` (docs/api.md). */
object EventDetailJson {
    @Throws(JSONException::class)
    fun parse(body: String, fallbackServerTime: Instant): ParsedEvent {
        val root = JSONObject(body)
        val o = root.getJSONObject("event")
        val event = EventsJson.event(o) ?: throw JSONException("not an Event")
        val streams = o.optJSONArray("streams")
        val references = o.optJSONArray("references")
        return ParsedEvent(
            dataAsOf = LaunchListJson.instant(root, "dataAsOf"),
            serverTime = LaunchListJson.instant(root, "serverTime") ?: fallbackServerTime,
            detail = EventDetail(
                event = event,
                description = LaunchListJson.text(o, "description"),
                streams = LaunchDetailJson.streamsOf(streams),
                references = List(references?.length() ?: 0) { i ->
                    val r = references!!.optJSONObject(i)
                    if (r == null) null else {
                        val id = LaunchListJson.text(r, "id")
                        val url = LaunchListJson.text(r, "url")
                        val provenance = LaunchDetailJson.provenance(r.optJSONObject("provenance"))
                        if (id == null || url == null || provenance == null) null
                        else EventReference(id, url, LaunchListJson.text(r, "title"), LaunchListJson.text(r, "typeName"), provenance)
                    }
                }.filterNotNull(),
                provenance = LaunchDetailJson.provenance(o.optJSONObject("provenance")),
                images = NasaImagesJson.parse(o.optJSONArray("images")),
            ),
        )
    }
}

/** What the Event page is showing. */
sealed interface EventPageState {
    data object Loading : EventPageState

    /** The server has no such Event. */
    data object NotFound : EventPageState

    /** Nothing is saved for this Event and the fetch failed: [offline] (no connection) or an error. */
    data class Unavailable(val offline: Boolean) : EventPageState

    data class Loaded(
        val detail: EventDetail,
        val freshness: DataFreshness,
        /** The last refresh could not reach the server: the saved page is shown. */
        val offline: Boolean = false,
        val refreshFailed: Boolean = false,
    ) : EventPageState
}

/**
 * One Event's page: shows what the phone already has (a page opened before can be reopened offline), then fetches the
 * detail with a conditional GET and keeps it. Without any UI, so every state can be tested. The saved copies share the
 * Launch pages' cache under a key of their own ("event-<id>"), so an Event can never be taken for a Launch.
 */
class EventPageController(
    private val id: String,
    private val source: LaunchDetailSource,
    private val cache: LaunchDetailCache,
    private val wallClock: Clock,
    private val elapsedRealtime: () -> Long,
) {
    private val mutex = Mutex()
    private var restored = false
    private var etag: String? = null
    private val _state = MutableStateFlow<EventPageState>(EventPageState.Loading)
    val state: StateFlow<EventPageState> = _state.asStateFlow()

    suspend fun restore() = mutex.withLock { restoreOnce() }

    private suspend fun restoreOnce() {
        if (restored) return
        restored = true
        val loaded = withContext(Dispatchers.IO) {
            cache.load(KEY_PREFIX + id)?.let { cached ->
                try {
                    val parsed = EventDetailJson.parse(cached.body, cached.freshness.serverTime)
                    etag = cached.etag
                    EventPageState.Loaded(parsed.detail, cached.freshness)
                } catch (e: JSONException) {
                    null
                }
            }
        }
        if (loaded != null) _state.value = loaded
    }

    suspend fun refresh() = mutex.withLock {
        restoreOnce()
        val result = withContext(Dispatchers.IO) { source.fetch(id, etag) }
        when (result) {
            is FetchResult.Fresh -> try {
                val now = result.serverTime ?: wallClock.instant()
                val parsed = EventDetailJson.parse(result.body, now)
                val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, elapsedRealtime(), wallClock.instant())
                withContext(Dispatchers.IO) { cache.save(KEY_PREFIX + id, CachedLaunches(result.body, result.etag, freshness)) }
                etag = result.etag
                _state.value = EventPageState.Loaded(parsed.detail, freshness)
            } catch (e: JSONException) {
                failed(offline = false)
            }
            is FetchResult.NotModified -> (_state.value as? EventPageState.Loaded)?.let { _state.value = it.copy(offline = false, refreshFailed = false) }
            FetchResult.NotFound -> {
                withContext(Dispatchers.IO) { cache.remove(KEY_PREFIX + id) }
                _state.value = EventPageState.NotFound
            }
            is FetchResult.Unavailable -> failed(result.offline)
        }
    }

    private fun failed(offline: Boolean) {
        _state.value = when (val current = _state.value) {
            is EventPageState.Loaded -> current.copy(offline = offline, refreshFailed = true)
            EventPageState.NotFound -> current
            else -> EventPageState.Unavailable(offline)
        }
    }

    companion object {
        /** The cache key of an Event's saved page, apart from every Launch's. */
        const val KEY_PREFIX = "event-"
    }
}
