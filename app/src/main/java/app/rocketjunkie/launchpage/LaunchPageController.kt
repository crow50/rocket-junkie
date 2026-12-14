package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.LaunchCache
import app.rocketjunkie.launchlist.CachedLaunches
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

/** What the Launch page is showing. */
sealed interface LaunchPageState {
    data object Loading : LaunchPageState

    /** The server has no such Launch. */
    data object NotFound : LaunchPageState

    /** Nothing is saved for this Launch and the fetch failed: [offline] (no connection) or an error. */
    data class Unavailable(val offline: Boolean) : LaunchPageState

    data class Loaded(
        val detail: LaunchDetail,
        val freshness: DataFreshness,
        /** The last refresh could not reach the server: show the Offline banner. */
        val offline: Boolean = false,
        /** The last refresh failed, whatever the reason. */
        val refreshFailed: Boolean = false,
        /** The Scrubbed try this one follows, when the phone has or could fetch it. */
        val previous: LaunchDetail? = null,
        /** The try that followed this one after its scrub, likewise. */
        val next: LaunchDetail? = null,
    ) : LaunchPageState
}

/**
 * Holds one Launch's page: shows what the phone already has, then fetches the detail with a
 * conditional GET and caches it. Runs without any UI so every state can be tested.
 *
 * @param listCache the list's saved response, which may hold this Launch before it was ever opened.
 */
class LaunchPageController(
    private val id: String,
    private val source: LaunchDetailSource,
    private val cache: LaunchDetailCache,
    private val listCache: LaunchCache,
    private val wallClock: Clock,
    private val elapsedRealtime: () -> Long,
) {
    private val mutex = Mutex()
    private var restored = false
    private var etag: String? = null
    private val _state = MutableStateFlow<LaunchPageState>(LaunchPageState.Loading)
    val state: StateFlow<LaunchPageState> = _state.asStateFlow()

    /** Shows what is saved on the phone. [refresh] does it first if it has not been done. */
    suspend fun restore() {
        mutex.withLock { restoreOnce() }
    }

    private suspend fun restoreOnce() {
        if (restored) return
        restored = true
        _state.value = withContext(Dispatchers.IO) {
            val cached = cache.load(id)
            val saved = cached?.let(::read)?.also { etag = cached.etag }
            val shown = newest(saved, fromList(id)) ?: return@withContext null
            shown.copy(
                previous = shown.detail.previousLaunchId?.let(::onPhone),
                next = shown.detail.nextLaunchId?.let(::onPhone),
            )
        } ?: return
    }

    /** The saved detail or the list's row, whichever is newer. */
    private fun newest(saved: LaunchPageState.Loaded?, listed: LaunchPageState.Loaded?): LaunchPageState.Loaded? {
        if (saved == null) return listed
        if (listed == null || !listed.freshness.isNewerThan(saved.freshness)) return saved
        // The list is newer, but only the detail has the mission summary.
        return listed.copy(detail = listed.detail.copy(missionDescription = saved.detail.missionDescription))
    }

    private fun DataFreshness.isNewerThan(other: DataFreshness): Boolean =
        (dataAsOf ?: Instant.EPOCH) > (other.dataAsOf ?: Instant.EPOCH)

    private fun read(cached: CachedLaunches): LaunchPageState.Loaded? = try {
        val detail = LaunchDetailJson.parse(cached.body, cached.freshness.serverTime).detail
        LaunchPageState.Loaded(detail, cached.freshness)
    } catch (e: JSONException) {
        null
    }

    private fun fromList(launchId: String): LaunchPageState.Loaded? {
        val cached = listCache.load() ?: return null
        val detail = try {
            LaunchDetailJson.fromList(cached.body, launchId, cached.freshness.serverTime)
        } catch (e: JSONException) {
            null
        } ?: return null
        return LaunchPageState.Loaded(detail, cached.freshness)
    }

    /** A linked try as the phone has it. */
    private fun onPhone(launchId: String): LaunchDetail? =
        (cache.load(launchId)?.let(::read) ?: fromList(launchId))?.detail

    /** A linked try, brought up to date; whatever the phone has if the server cannot be asked. */
    private fun fetchLinked(launchId: String): LaunchDetail? {
        val cached = cache.load(launchId)
        val result = source.fetch(launchId, cached?.etag)
        if (result is FetchResult.Fresh) {
            val now = result.serverTime ?: wallClock.instant()
            try {
                val parsed = LaunchDetailJson.parse(result.body, now)
                val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, elapsedRealtime(), wallClock.instant())
                cache.save(launchId, CachedLaunches(result.body, result.etag, freshness))
                return parsed.detail
            } catch (e: JSONException) {
                // Keep what we have.
            }
        }
        if (result == FetchResult.NotFound) {
            cache.remove(launchId)
            return null
        }
        return onPhone(launchId)
    }

    /** Fetches the detail, then the tries it links to. Calls overlap safely: a second call waits. */
    suspend fun refresh() {
        mutex.withLock {
            restoreOnce()
            if (_state.value is LaunchPageState.Unavailable) _state.value = LaunchPageState.Loading
            apply(withContext(Dispatchers.IO) { source.fetch(id, etag) })
            refreshLinked()
        }
    }

    private suspend fun refreshLinked() {
        val loaded = _state.value as? LaunchPageState.Loaded ?: return
        if (loaded.refreshFailed) return
        _state.value = withContext(Dispatchers.IO) {
            loaded.copy(
                previous = loaded.detail.previousLaunchId?.let(::fetchLinked),
                next = loaded.detail.nextLaunchId?.let(::fetchLinked),
            )
        }
    }

    private suspend fun apply(result: FetchResult) {
        val wallNow = wallClock.instant()
        val elapsedNow = elapsedRealtime()
        when (result) {
            is FetchResult.Fresh -> {
                val parsed = try {
                    LaunchDetailJson.parse(result.body, result.serverTime ?: wallNow)
                } catch (e: JSONException) {
                    return failed(offline = false)
                }
                val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, elapsedNow, wallNow)
                etag = result.etag
                withContext(Dispatchers.IO) { cache.save(id, CachedLaunches(result.body, result.etag, freshness)) }
                show(LaunchPageState.Loaded(parsed.detail, freshness))
            }
            // The saved detail is still current: show it, even if the list gave us a newer preview.
            is FetchResult.NotModified -> {
                val kept = withContext(Dispatchers.IO) {
                    val cached = cache.load(id) ?: return@withContext null
                    // A 304 still tells us the server's time, which is what moves the data age.
                    val freshness = cached.freshness.copy(
                        serverTime = result.serverTime ?: wallNow,
                        fetchedElapsedMillis = elapsedNow,
                        fetchedWall = wallNow,
                    )
                    cache.save(id, cached.copy(freshness = freshness))
                    read(cached.copy(freshness = freshness))
                } ?: return failed(offline = false)
                show(kept)
            }
            FetchResult.NotFound -> {
                etag = null
                withContext(Dispatchers.IO) { cache.remove(id) }
                _state.value = LaunchPageState.NotFound
            }
            is FetchResult.Unavailable -> failed(result.offline)
        }
    }

    private fun show(page: LaunchPageState.Loaded) {
        val old = _state.value as? LaunchPageState.Loaded
        _state.value = page.copy(previous = old?.previous, next = old?.next)
    }

    private fun failed(offline: Boolean) {
        _state.value = when (val current = _state.value) {
            is LaunchPageState.Loaded -> current.copy(offline = offline, refreshFailed = true)
            LaunchPageState.NotFound -> current
            else -> LaunchPageState.Unavailable(offline)
        }
    }
}
