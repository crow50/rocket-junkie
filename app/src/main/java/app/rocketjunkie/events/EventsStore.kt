package app.rocketjunkie.events

import android.content.Context
import app.rocketjunkie.launchlist.FetchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException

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
 * The Events for the list. Best effort: they refresh with the list, and a failure keeps what is held and says nothing,
 * since an Event is a bonus beside the Launches and the list's own banners already say when the backend is down.
 */
class EventsStore(private val source: EventSource, private val cache: EventsCache = InMemoryEventsCache()) {
    private val mutex = Mutex()
    private var etag: String? = null
    private val _events = MutableStateFlow<List<ApiEvent>>(emptyList())
    val events: StateFlow<List<ApiEvent>> = _events.asStateFlow()

    private val _confirmed = MutableStateFlow(false)

    /** Whether the server has answered in this run, so the Events held are no older than that (the saved copy may be). */
    val confirmed: StateFlow<Boolean> = _confirmed.asStateFlow()

    /** Loads the saved copy, once. A copy that cannot be read is ignored. */
    suspend fun restore() = mutex.withLock {
        if (_events.value.isNotEmpty()) return@withLock
        val saved = withContext(Dispatchers.IO) { cache.load() } ?: return@withLock
        try {
            _events.value = EventsJson.parse(saved.first)
            etag = saved.second
        } catch (e: JSONException) {
            // Dropped: the next refresh replaces it.
        }
    }

    suspend fun refresh() = mutex.withLock {
        val result = withContext(Dispatchers.IO) { source.fetch(etag) }
        when (result) {
            is FetchResult.Fresh -> try {
                val parsed = EventsJson.parse(result.body)
                withContext(Dispatchers.IO) { cache.save(result.body, result.etag) }
                etag = result.etag
                // The same instance when nothing changed, so the list is not redrawn.
                if (parsed != _events.value) _events.value = parsed
                _confirmed.value = true
            } catch (e: JSONException) {
                // Not a list we can read: keep what we have.
            }
            is FetchResult.NotModified -> _confirmed.value = true
            // No such route yet (an older Worker), or unreachable: what is held stands.
            else -> Unit
        }
    }
}
