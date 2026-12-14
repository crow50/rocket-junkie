package app.rocketjunkie.launchlist

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant

/** The last good response, kept so the list survives being offline and the app being closed. */
data class CachedLaunches(
    val body: String,
    val etag: String?,
    val freshness: DataFreshness,
)

interface LaunchCache {
    fun load(): CachedLaunches?
    fun save(cached: CachedLaunches)
}

/**
 * Keeps the cache in the app's private preferences (excluded from backup). It holds the public
 * Launch list and nothing about the user.
 */
class SharedPreferencesLaunchCache(context: Context) : LaunchCache {
    private val prefs = context.getSharedPreferences("launch_list_cache", Context.MODE_PRIVATE)

    override fun load(): CachedLaunches? = prefs.readCached()

    override fun save(cached: CachedLaunches) {
        prefs.edit().clear().putCached(cached).apply()
    }
}

private const val BODY = "body"
private const val ETAG = "etag"
private const val DATA_AS_OF = "data_as_of"
private const val SERVER_TIME = "server_time"
private const val FETCHED_ELAPSED = "fetched_elapsed"
private const val FETCHED_WALL = "fetched_wall"

/** The response saved under [prefix], or null if there is none. */
internal fun SharedPreferences.readCached(prefix: String = ""): CachedLaunches? {
    val body = getString(prefix + BODY, null) ?: return null
    if (!contains(prefix + SERVER_TIME)) return null
    val dataAsOf = if (contains(prefix + DATA_AS_OF)) Instant.ofEpochMilli(getLong(prefix + DATA_AS_OF, 0)) else null
    return CachedLaunches(
        body = body,
        etag = getString(prefix + ETAG, null),
        freshness = DataFreshness(
            dataAsOf = dataAsOf,
            serverTime = Instant.ofEpochMilli(getLong(prefix + SERVER_TIME, 0)),
            fetchedElapsedMillis = getLong(prefix + FETCHED_ELAPSED, 0),
            fetchedWall = Instant.ofEpochMilli(getLong(prefix + FETCHED_WALL, 0)),
        ),
    )
}

internal fun SharedPreferences.Editor.putCached(cached: CachedLaunches, prefix: String = ""): SharedPreferences.Editor {
    val f = cached.freshness
    removeCached(prefix)
    putString(prefix + BODY, cached.body)
    putString(prefix + ETAG, cached.etag)
    putLong(prefix + SERVER_TIME, f.serverTime.toEpochMilli())
    putLong(prefix + FETCHED_ELAPSED, f.fetchedElapsedMillis)
    putLong(prefix + FETCHED_WALL, f.fetchedWall.toEpochMilli())
    f.dataAsOf?.let { putLong(prefix + DATA_AS_OF, it.toEpochMilli()) }
    return this
}

internal fun SharedPreferences.Editor.removeCached(prefix: String): SharedPreferences.Editor {
    for (key in listOf(BODY, ETAG, DATA_AS_OF, SERVER_TIME, FETCHED_ELAPSED, FETCHED_WALL)) remove(prefix + key)
    return this
}
