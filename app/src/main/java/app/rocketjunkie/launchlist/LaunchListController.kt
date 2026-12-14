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
    private val _state = MutableStateFlow<LaunchListState>(restore())
    val state: StateFlow<LaunchListState> = _state.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private fun restore(): LaunchListState {
        val cached = cache.load() ?: return LaunchListState.Loading
        return try {
            val parsed = LaunchListJson.parse(cached.body, cached.freshness.serverTime)
            etag = cached.etag
            LaunchListState.Loaded(parsed.launches, cached.freshness)
        } catch (e: JSONException) {
            LaunchListState.Loading
        }
    }

    /** Fetches the list. Calls overlap safely: a second call waits for the first. */
    suspend fun refresh() {
        mutex.withLock {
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

    private fun apply(result: FetchResult) {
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
                cache.save(CachedLaunches(result.body, result.etag, freshness))
                _state.value = LaunchListState.Loaded(launches, freshness)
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
                cache.load()?.let { cache.save(it.copy(freshness = freshness)) }
                _state.value = current.copy(freshness = freshness, offline = false, refreshFailed = false)
            }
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
