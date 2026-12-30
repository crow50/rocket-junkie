package app.rocketjunkie.launchlist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock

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
 * response via [CachedResource]. Runs without any UI so every state can be tested.
 *
 * @param elapsedRealtime the monotonic clock, in milliseconds.
 */
class LaunchListController(
    source: LaunchSource,
    cache: LaunchCache,
    wallClock: Clock,
    elapsedRealtime: () -> Long,
) {
    private val resource = CachedResource(
        source = source::fetch,
        cache = cache.asResourceCache(),
        wallClock = wallClock,
        elapsedRealtime = elapsedRealtime,
        parse = { body, fallback ->
            val parsed = LaunchListJson.parse(body, fallback)
            ParsedResource(parsed.launches, parsed.dataAsOf, parsed.serverTime)
        },
        supportsNotFound = false,
    )

    private val _state = MutableStateFlow<LaunchListState>(LaunchListState.Loading)
    val state: StateFlow<LaunchListState> = _state.asStateFlow()

    val refreshing: StateFlow<Boolean> = resource.refreshing

    /**
     * Shows the saved list, read off the main thread. Call it once at start; [refresh] does it first
     * if it has not been done, so the saved list is never skipped.
     */
    suspend fun restore() {
        resource.restore()
        publish()
    }

    /** Fetches the list. Calls overlap safely: a second call waits for the first. */
    suspend fun refresh() {
        resource.refresh { publish() }
    }

    private fun publish() {
        _state.value = when (val s = resource.state.value) {
            ResourceState.Loading -> LaunchListState.Loading
            ResourceState.NotFound -> LaunchListState.Failed(offline = false)
            is ResourceState.Failed -> LaunchListState.Failed(s.offline)
            is ResourceState.Loaded -> LaunchListState.Loaded(s.value, s.freshness, s.offline, s.refreshFailed, s.confirmed)
        }
    }
}
