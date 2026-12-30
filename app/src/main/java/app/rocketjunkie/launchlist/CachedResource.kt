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

/** Persistence contract for one cached JSON resource with its ETag and [DataFreshness]. */
interface ResourceCache {
    fun load(): CachedLaunches?
    fun save(cached: CachedLaunches)
    fun remove() {}
}

/** Parsed body alongside the server timestamps extracted from it. */
data class ParsedResource<out T>(
    val value: T,
    val dataAsOf: Instant?,
    val serverTime: Instant,
)

/** Unified lifecycle state of any conditionally-fetched, cached read-API resource (#216). */
sealed interface ResourceState<out T> {
    data object Loading : ResourceState<Nothing>
    data object NotFound : ResourceState<Nothing>
    data class Failed(val offline: Boolean) : ResourceState<Nothing>
    data class Loaded<T>(
        val value: T,
        val freshness: DataFreshness,
        val offline: Boolean = false,
        val refreshFailed: Boolean = false,
        /** True once the server has answered (200 or 304) in this run; saved cache alone is false. */
        val confirmed: Boolean = false,
    ) : ResourceState<T>
}

/**
 * Shared conditional-GET + cache + [DataFreshness] controller used by Launches, Launch pages,
 * Events, and Event pages (#216).
 *
 * Owns serialized [restore]/[refresh] execution, ETag tracking, `304 Not Modified` freshness rollover
 * and persistence, `404 Not Found` cache/ETag eviction, retry transitions, and unchanged-value
 * identity preservation so Compose screens avoid redundant recompositions.
 */
class CachedResource<T>(
    private val source: (etag: String?) -> FetchResult,
    private val cache: ResourceCache,
    private val wallClock: Clock,
    private val elapsedRealtime: () -> Long,
    private val parse: (body: String, fallbackServerTime: Instant) -> ParsedResource<T>,
    private val supportsNotFound: Boolean = false,
    /** Optional fallback preview during [restore] (e.g., Launch page preview from the list cache). */
    private val restoreFallback: (() -> ResourceState.Loaded<T>?)? = null,
    /** Combines the cached entry and [restoreFallback] when both exist during [restore]. */
    private val mergeRestored: (saved: ResourceState.Loaded<T>?, fallback: ResourceState.Loaded<T>?) -> ResourceState.Loaded<T>? = { saved, fallback ->
        saved ?: fallback
    },
    /** When true, a 304 reloads from [cache] if needed (e.g., replacing a list preview with the full saved detail). */
    private val reloadCacheOnNotModified: Boolean = false,
) {
    private val mutex = Mutex()
    private var restored = false
    private var etag: String? = null

    private val _state = MutableStateFlow<ResourceState<T>>(ResourceState.Loading)
    val state: StateFlow<ResourceState<T>> = _state.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** Loads the saved copy off the main thread, once. [refresh] runs this first if not yet done. */
    suspend fun restore() {
        mutex.withLock { restoreOnce() }
    }

    /**
     * Fetches with a conditional GET. Overlapping calls wait on the mutex; optional [afterRefresh]
     * runs inside the same mutex lock once the primary state has been updated.
     */
    suspend fun refresh(afterRefresh: (suspend (ResourceState<T>) -> Unit)? = null) {
        mutex.withLock {
            restoreOnce()
            _refreshing.value = true
            try {
                if (_state.value is ResourceState.Failed) _state.value = ResourceState.Loading
                val result = withContext(Dispatchers.IO) { source(etag) }
                apply(result)
                afterRefresh?.invoke(_state.value)
            } finally {
                _refreshing.value = false
            }
        }
    }

    private suspend fun restoreOnce() {
        if (restored) return
        restored = true
        val initial = withContext(Dispatchers.IO) {
            val cached = cache.load()
            val saved = cached?.let(::readCached)?.also { etag = cached.etag }
            mergeRestored(saved, restoreFallback?.invoke())
        } ?: return
        if (_state.value == ResourceState.Loading) _state.value = initial
    }

    private fun readCached(cached: CachedLaunches): ResourceState.Loaded<T>? = try {
        val parsed = parse(cached.body, cached.freshness.serverTime)
        ResourceState.Loaded(parsed.value, cached.freshness)
    } catch (e: JSONException) {
        null
    }

    private suspend fun apply(result: FetchResult) {
        val wallNow = wallClock.instant()
        val elapsedNow = elapsedRealtime()
        val current = _state.value
        when (result) {
            is FetchResult.Fresh -> {
                val parsed = try {
                    parse(result.body, result.serverTime ?: wallNow)
                } catch (e: JSONException) {
                    return failed(current, offline = false)
                }
                val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, elapsedNow, wallNow)
                val previous = (current as? ResourceState.Loaded<T>)?.value
                // Keep the old instance when nothing changed, so Compose does not redraw unnecessarily.
                val value: T = if (previous != null && previous == parsed.value) previous else parsed.value
                etag = result.etag
                withContext(Dispatchers.IO) { cache.save(CachedLaunches(result.body, result.etag, freshness)) }
                _state.value = ResourceState.Loaded(value, freshness, confirmed = true)
            }
            is FetchResult.NotModified -> {
                val updated = withContext(Dispatchers.IO) {
                    if (reloadCacheOnNotModified) {
                        val cached = cache.load() ?: return@withContext null
                        val freshness = cached.freshness.copy(
                            serverTime = result.serverTime ?: wallNow,
                            fetchedElapsedMillis = elapsedNow,
                            fetchedWall = wallNow,
                        )
                        cache.save(cached.copy(freshness = freshness))
                        readCached(cached.copy(freshness = freshness))?.copy(confirmed = true)
                    } else {
                        val loaded = current as? ResourceState.Loaded<T> ?: return@withContext null
                        val freshness = loaded.freshness.copy(
                            serverTime = result.serverTime ?: wallNow,
                            fetchedElapsedMillis = elapsedNow,
                            fetchedWall = wallNow,
                        )
                        cache.load()?.let { cache.save(it.copy(freshness = freshness)) }
                        loaded.copy(freshness = freshness, offline = false, refreshFailed = false, confirmed = true)
                    }
                } ?: return failed(current, offline = false)
                _state.value = updated
            }
            FetchResult.NotFound -> {
                if (supportsNotFound) {
                    etag = null
                    withContext(Dispatchers.IO) { cache.remove() }
                    _state.value = ResourceState.NotFound
                } else {
                    failed(current, offline = false)
                }
            }
            is FetchResult.Unavailable -> failed(current, result.offline)
        }
    }

    private fun failed(current: ResourceState<T>, offline: Boolean) {
        _state.value = when (current) {
            is ResourceState.Loaded -> current.copy(offline = offline, refreshFailed = true)
            ResourceState.NotFound -> current
            else -> ResourceState.Failed(offline)
        }
    }

    companion object {
        /**
         * One-shot conditional GET + cache update for a secondary resource (such as a linked
         * scrubbed/retry Launch). Returns the freshest value, or null on 404 or when nothing is available.
         */
        fun <T> fetchAndCache(
            fetch: (etag: String?) -> FetchResult,
            cache: ResourceCache,
            wallClock: Clock,
            elapsedRealtime: () -> Long,
            parse: (body: String, fallbackServerTime: Instant) -> ParsedResource<T>,
            fallbackOnPhone: () -> T?,
        ): T? {
            val cached = cache.load()
            val result = fetch(cached?.etag)
            if (result is FetchResult.Fresh) {
                val wallNow = wallClock.instant()
                try {
                    val parsed = parse(result.body, result.serverTime ?: wallNow)
                    val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, elapsedRealtime(), wallNow)
                    cache.save(CachedLaunches(result.body, result.etag, freshness))
                    return parsed.value
                } catch (e: JSONException) {
                    // Keep what we have.
                }
            }
            if (result == FetchResult.NotFound) {
                cache.remove()
                return null
            }
            return fallbackOnPhone()
        }
    }
}

internal fun LaunchCache.asResourceCache(): ResourceCache = object : ResourceCache {
    override fun load() = this@asResourceCache.load()
    override fun save(cached: CachedLaunches) = this@asResourceCache.save(cached)
}
