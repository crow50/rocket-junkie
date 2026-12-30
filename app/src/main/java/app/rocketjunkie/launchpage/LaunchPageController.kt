package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.CachedResource
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchCache
import app.rocketjunkie.launchlist.ParsedResource
import app.rocketjunkie.launchlist.ResourceCache
import app.rocketjunkie.launchlist.ResourceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * conditional GET via [CachedResource] and refreshes its linked scrubbed/retry tries.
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
    private val resource = CachedResource(
        source = { etag -> source.fetch(id, etag) },
        cache = cache.forKey(id),
        wallClock = wallClock,
        elapsedRealtime = elapsedRealtime,
        parse = ::parseDetail,
        supportsNotFound = true,
        restoreFallback = { fromList(id) },
        mergeRestored = ::newest,
        reloadCacheOnNotModified = true,
    )

    private val _state = MutableStateFlow<LaunchPageState>(LaunchPageState.Loading)
    val state: StateFlow<LaunchPageState> = _state.asStateFlow()

    /** Shows what is saved on the phone. [refresh] does it first if it has not been done. */
    suspend fun restore() {
        resource.restore()
        val s = resource.state.value
        if (s is ResourceState.Loaded) {
            val (previous, next) = withContext(Dispatchers.IO) {
                s.value.previousLaunchId?.let(::onPhone) to s.value.nextLaunchId?.let(::onPhone)
            }
            _state.value = LaunchPageState.Loaded(s.value, s.freshness, s.offline, s.refreshFailed, previous, next)
        }
    }

    /** Fetches the detail, then the tries it links to. Calls overlap safely: a second call waits. */
    suspend fun refresh() {
        resource.refresh { s ->
            publish(s)
            refreshLinked()
        }
    }

    private fun publish(s: ResourceState<LaunchDetail>) {
        val old = _state.value as? LaunchPageState.Loaded
        _state.value = when (s) {
            ResourceState.Loading -> LaunchPageState.Loading
            ResourceState.NotFound -> LaunchPageState.NotFound
            is ResourceState.Failed -> LaunchPageState.Unavailable(s.offline)
            is ResourceState.Loaded -> LaunchPageState.Loaded(
                detail = s.value,
                freshness = s.freshness,
                offline = s.offline,
                refreshFailed = s.refreshFailed,
                previous = old?.previous ?: s.value.previousLaunchId?.let(::onPhone),
                next = old?.next ?: s.value.nextLaunchId?.let(::onPhone),
            )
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

    /** The saved detail or the list's row, whichever is newer. */
    private fun newest(
        saved: ResourceState.Loaded<LaunchDetail>?,
        listed: ResourceState.Loaded<LaunchDetail>?,
    ): ResourceState.Loaded<LaunchDetail>? {
        if (saved == null) return listed
        if (listed == null || !listed.freshness.isNewerThan(saved.freshness)) return saved
        // The list is newer, but only the detail has the mission summary.
        return listed.copy(value = listed.value.copy(missionDescription = saved.value.missionDescription))
    }

    private fun DataFreshness.isNewerThan(other: DataFreshness): Boolean =
        (dataAsOf ?: Instant.EPOCH) > (other.dataAsOf ?: Instant.EPOCH)

    private fun parseDetail(body: String, fallback: Instant): ParsedResource<LaunchDetail> {
        val parsed = LaunchDetailJson.parse(body, fallback)
        return ParsedResource(parsed.detail, parsed.dataAsOf, parsed.serverTime)
    }

    private fun fromList(launchId: String): ResourceState.Loaded<LaunchDetail>? {
        val cached = listCache.load() ?: return null
        val detail = try {
            LaunchDetailJson.fromList(cached.body, launchId, cached.freshness.serverTime)
        } catch (e: JSONException) {
            null
        } ?: return null
        return ResourceState.Loaded(detail, cached.freshness)
    }

    /** A linked try as the phone has it. */
    private fun onPhone(launchId: String): LaunchDetail? {
        val saved = cache.load(launchId)?.let { cached ->
            try {
                LaunchDetailJson.parse(cached.body, cached.freshness.serverTime).detail
            } catch (e: JSONException) {
                null
            }
        }
        return saved ?: fromList(launchId)?.value
    }

    /** A linked try, brought up to date; whatever the phone has if the server cannot be asked. */
    private fun fetchLinked(launchId: String): LaunchDetail? = CachedResource.fetchAndCache(
        fetch = { etag -> source.fetch(launchId, etag) },
        cache = cache.forKey(launchId),
        wallClock = wallClock,
        elapsedRealtime = elapsedRealtime,
        parse = ::parseDetail,
        fallbackOnPhone = { onPhone(launchId) },
    )
}

internal fun LaunchDetailCache.forKey(key: String): ResourceCache = object : ResourceCache {
    override fun load(): CachedLaunches? = this@forKey.load(key)
    override fun save(cached: CachedLaunches) = this@forKey.save(key, cached)
    override fun remove() = this@forKey.remove(key)
}
