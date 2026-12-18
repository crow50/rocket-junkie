package app.rocketjunkie.launchlist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.time.Clock
import java.time.Instant

/** What the list screen is showing. Each of these looks different on screen. */
sealed interface LaunchListState {
    /** No saved list yet and the first fetch is under way. */
    data object Loading : LaunchListState

    /** No saved list and the fetch failed: [offline] (no connection) or an error. */
    data class Failed(val offline: Boolean) : LaunchListState

    /**
     * A list to show, which may be empty (nothing upcoming, or the backend has not polled yet:
     * [DataFreshness.dataAsOf] is then null).
     *
     * [launches] is the same instance across a `304` or an unchanged `200`, so the list is not
     * redrawn when only the data age moved.
     */
    data class Loaded(
        val launches: List<ApiLaunch>,
        val freshness: DataFreshness,
        /** The last refresh could not reach the server: show the Offline banner. */
        val offline: Boolean = false,
        /** The last refresh failed, whatever the reason: the saved list stays and we say so. */
        val refreshFailed: Boolean = false,
        /**
         * The server has answered, with this list or that it is unchanged, since the app started. A list
         * read only from the saved copy may be older than what push has told the phone since.
         */
        val confirmed: Boolean = false,
    ) : LaunchListState
}

/**
 * Holds the list: loads the saved copy, refreshes with a conditional GET, and caches the last good
 * response. Runs without any UI so every state can be tested.
 *
 * @param elapsedRealtime the monotonic clock, in milliseconds.
 */
class LaunchListController(
    private val source: LaunchSource,
    private val cache: LaunchCache,
    private val wallClock: Clock,
    private val elapsedRealtime: () -> Long,
) {
    private val mutex = Mutex()
    private var etag: String? = null
    private var restored = false
    private val _state = MutableStateFlow<LaunchListState>(LaunchListState.Loading)
    val state: StateFlow<LaunchListState> = _state.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /**
     * Shows the saved list, read off the main thread. Call it once at start; [refresh] does it first
     * if it has not been done, so the saved list is never skipped.
     */
    suspend fun restore() {
        mutex.withLock { restoreOnce() }
    }

    private suspend fun restoreOnce() {
        if (restored) return
        restored = true
        val saved = withContext(Dispatchers.IO) {
            val cached = cache.load() ?: return@withContext null
            try {
                cached to LaunchListJson.parse(cached.body, cached.freshness.serverTime)
            } catch (e: JSONException) {
                null
            }
        } ?: return
        if (_state.value != LaunchListState.Loading) return
        val (cached, parsed) = saved
        etag = cached.etag
        _state.value = LaunchListState.Loaded(parsed.launches, cached.freshness)
    }

    /** Fetches the list. Calls overlap safely: a second call waits for the first. */
    suspend fun refresh() {
        mutex.withLock {
            restoreOnce()
            _refreshing.value = true
            try {
                if (_state.value is LaunchListState.Failed) _state.value = LaunchListState.Loading
                val result = withContext(Dispatchers.IO) { source.fetch(etag) }
                apply(result)
            } finally {
                _refreshing.value = false
            }
        }
    }

    private suspend fun apply(result: FetchResult) {
        val wallNow = wallClock.instant()
        val elapsedNow = elapsedRealtime()
        val current = _state.value
        when (result) {
            is FetchResult.Fresh -> {
                val parsed = try {
                    LaunchListJson.parse(result.body, result.serverTime ?: wallNow)
                } catch (e: JSONException) {
                    return failed(current, offline = false)
                }
                val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, elapsedNow, wallNow)
                val previous = (current as? LaunchListState.Loaded)?.launches
                // Keep the old instance when nothing in the list changed, so it is not redrawn.
                val launches = if (previous == parsed.launches) previous else parsed.launches
                etag = result.etag
                withContext(Dispatchers.IO) { cache.save(CachedLaunches(result.body, result.etag, freshness)) }
                _state.value = LaunchListState.Loaded(launches, freshness, confirmed = true)
            }
            is FetchResult.NotModified -> {
                if (current !is LaunchListState.Loaded) return failed(current, offline = false)
                // A 304 still tells us the server's time, which is what moves the data age.
                val freshness = current.freshness.copy(
                    serverTime = result.serverTime ?: wallNow,
                    fetchedElapsedMillis = elapsedNow,
                    fetchedWall = wallNow,
                )
                // Only the body's own `dataAsOf` and the ETag identify the data we hold.
                withContext(Dispatchers.IO) { cache.load()?.let { cache.save(it.copy(freshness = freshness)) } }
                _state.value = current.copy(freshness = freshness, offline = false, refreshFailed = false, confirmed = true)
            }
            // The list has no "not found": a 404 here means something is wrong with the server.
            FetchResult.NotFound -> failed(current, offline = false)
            is FetchResult.Unavailable -> failed(current, result.offline)
        }
    }

    private fun failed(current: LaunchListState, offline: Boolean) {
        _state.value = when (current) {
            is LaunchListState.Loaded -> current.copy(offline = offline, refreshFailed = true)
            else -> LaunchListState.Failed(offline)
        }
    }
}
