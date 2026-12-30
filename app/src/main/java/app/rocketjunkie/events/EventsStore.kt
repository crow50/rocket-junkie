package app.rocketjunkie.events

import android.content.Context
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.CachedResource
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.ParsedResource
import app.rocketjunkie.launchlist.ResourceCache
import app.rocketjunkie.launchlist.ResourceState
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where Events come from. The real one is HTTP ([app.rocketjunkie.launchlist.HttpLaunchSource]); tests use fixtures. */
fun interface EventSource {
    /** Blocking. [etag] is the ETag of the list we hold, for a conditional GET. */
    fun fetch(etag: String?): FetchResult
}

/** The last good response, kept so the Events show at once the next time. */
interface EventsCache {
    fun load(): Pair<String, String?>?

    fun save(body: String, etag: String?)
}

class InMemoryEventsCache : EventsCache {
    private var saved: Pair<String, String?>? = null

    override fun load() = saved

    override fun save(body: String, etag: String?) {
        saved = body to etag
    }
}

class SharedPreferencesEventsCache(context: Context) : EventsCache {
    private val prefs = context.getSharedPreferences("events_cache", Context.MODE_PRIVATE)

    override fun load(): Pair<String, String?>? = prefs.getString(BODY, null)?.let { it to prefs.getString(ETAG, null) }

    override fun save(body: String, etag: String?) {
        prefs.edit().putString(BODY, body).apply { if (etag == null) remove(ETAG) else putString(ETAG, etag) }.apply()
    }

    private companion object {
        const val BODY = "body"
        const val ETAG = "etag"
    }
}

/**
 * The Events for the list. Best effort: they refresh with the list via [CachedResource], and a failure
 * keeps what is held and says nothing, since an Event is a bonus beside the Launches and the list's own
 * banners already say when the backend is down.
 */
class EventsStore(
    source: EventSource,
    cache: EventsCache = InMemoryEventsCache(),
    wallClock: Clock = Clock.systemUTC(),
    elapsedRealtime: () -> Long = { 0L },
) {
    private val resource = CachedResource(
        source = source::fetch,
        cache = cache.asResourceCache(),
        wallClock = wallClock,
        elapsedRealtime = elapsedRealtime,
        parse = { body, fallback -> ParsedResource(EventsJson.parse(body), dataAsOf = null, serverTime = fallback) },
        supportsNotFound = false,
    )

    private val _events = MutableStateFlow<List<ApiEvent>>(emptyList())
    val events: StateFlow<List<ApiEvent>> = _events.asStateFlow()

    private val _confirmed = MutableStateFlow(false)

    /** Whether the server has answered in this run, so the Events held are no older than that (the saved copy may be). */
    val confirmed: StateFlow<Boolean> = _confirmed.asStateFlow()

    /** Loads the saved copy, once. A copy that cannot be read is ignored. */
    suspend fun restore() {
        resource.restore()
        publish()
    }

    suspend fun refresh() {
        resource.refresh { publish() }
    }

    private fun publish() {
        val loaded = resource.state.value as? ResourceState.Loaded ?: return
        if (loaded.value !== _events.value) _events.value = loaded.value
        if (loaded.confirmed) _confirmed.value = true
    }
}

private fun EventsCache.asResourceCache(): ResourceCache = object : ResourceCache {
    override fun load(): CachedLaunches? = this@asResourceCache.load()?.let { (body, etag) ->
        CachedLaunches(body, etag, DataFreshness(dataAsOf = null, serverTime = Instant.EPOCH, fetchedElapsedMillis = 0L, fetchedWall = Instant.EPOCH))
    }

    override fun save(cached: CachedLaunches) {
        this@asResourceCache.save(cached.body, cached.etag)
    }
}
