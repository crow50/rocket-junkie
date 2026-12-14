package app.rocketjunkie.launchpage

import android.content.Context
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.putCached
import app.rocketjunkie.launchlist.readCached
import app.rocketjunkie.launchlist.removeCached

/** Where one Launch's detail comes from. The real one is HTTP; tests use fixtures. */
fun interface LaunchDetailSource {
    /** Blocking. [etag] is the ETag of the copy we hold of this Launch, for a conditional GET. */
    fun fetch(id: String, etag: String?): FetchResult
}

/** The last good detail response of each Launch opened, so it can be reopened offline. */
interface LaunchDetailCache {
    fun load(id: String): CachedLaunches?
    fun save(id: String, cached: CachedLaunches)
    fun remove(id: String)
}

/**
 * Keeps them in the app's private preferences (excluded from backup): public Launch data only. Only
 * the [keep] most recently fetched Launches stay, so it cannot grow without end.
 */
class SharedPreferencesLaunchDetailCache(context: Context, private val keep: Int = 50) : LaunchDetailCache {
    private val prefs = context.getSharedPreferences("launch_detail_cache", Context.MODE_PRIVATE)

    override fun load(id: String): CachedLaunches? = prefs.readCached(prefix(id))

    override fun save(id: String, cached: CachedLaunches) {
        val edit = prefs.edit().putCached(cached, prefix(id))
        val others = prefs.all.keys.filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }.filter { it != id }
        others.sortedByDescending { prefs.readCached(prefix(it))?.freshness?.fetchedWall }
            .drop(keep - 1)
            .forEach { edit.removeCached(prefix(it)) }
        edit.apply()
    }

    override fun remove(id: String) {
        prefs.edit().removeCached(prefix(id)).apply()
    }

    private fun prefix(id: String) = "$id/"

    private companion object {
        const val SUFFIX = "/body"
    }
}
