package app.rocketjunkie.launchlist

import android.content.Context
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

    override fun load(): CachedLaunches? {
        val body = prefs.getString(BODY, null) ?: return null
        if (!prefs.contains(SERVER_TIME)) return null
        val dataAsOf = if (prefs.contains(DATA_AS_OF)) Instant.ofEpochMilli(prefs.getLong(DATA_AS_OF, 0)) else null
        return CachedLaunches(
            body = body,
            etag = prefs.getString(ETAG, null),
            freshness = DataFreshness(
                dataAsOf = dataAsOf,
                serverTime = Instant.ofEpochMilli(prefs.getLong(SERVER_TIME, 0)),
                fetchedElapsedMillis = prefs.getLong(FETCHED_ELAPSED, 0),
                fetchedWall = Instant.ofEpochMilli(prefs.getLong(FETCHED_WALL, 0)),
            ),
        )
    }

    override fun save(cached: CachedLaunches) {
        val f = cached.freshness
        prefs.edit().clear()
            .putString(BODY, cached.body)
            .putString(ETAG, cached.etag)
            .putLong(SERVER_TIME, f.serverTime.toEpochMilli())
            .putLong(FETCHED_ELAPSED, f.fetchedElapsedMillis)
            .putLong(FETCHED_WALL, f.fetchedWall.toEpochMilli())
            .apply { f.dataAsOf?.let { putLong(DATA_AS_OF, it.toEpochMilli()) } }
            .apply()
    }

    private companion object {
        const val BODY = "body"
        const val ETAG = "etag"
        const val DATA_AS_OF = "data_as_of"
        const val SERVER_TIME = "server_time"
        const val FETCHED_ELAPSED = "fetched_elapsed"
        const val FETCHED_WALL = "fetched_wall"
    }
}
