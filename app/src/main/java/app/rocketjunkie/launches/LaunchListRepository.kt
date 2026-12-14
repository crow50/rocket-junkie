package app.rocketjunkie.launches

import android.content.Context
import java.io.IOException
import org.json.JSONException

/** What the read API answered to `GET /launches`. */
sealed interface FetchResult {
    data class Ok(val body: String, val etag: String?) : FetchResult

    /** `304`: the body is the one the sent ETag names. */
    data object NotModified : FetchResult

    /** No answer at all: no network, or the backend cannot be reached. */
    data class Unreachable(val cause: IOException) : FetchResult

    /** An answer other than `200` or `304`. */
    data class HttpError(val code: Int) : FetchResult
}

/** Sends `GET /launches`, with `If-None-Match` when [ifNoneMatch] is set. */
fun interface LaunchListFetcher {
    fun fetch(ifNoneMatch: String?): FetchResult
}

/** What the Launch list screen shows. */
sealed interface LaunchListState {
    data object Loading : LaunchListState

    /** [offline]: the backend could not be reached, so this is the last good response kept on the phone. */
    data class Loaded(val list: LaunchList, val offline: Boolean) : LaunchListState

    /** Nothing to show: the load failed and no response was kept. */
    data class Failed(val offline: Boolean) : LaunchListState
}

/** The last good `GET /launches` response, kept on the phone in the app's private preferences. */
class LaunchListCache(context: Context) {
    private val prefs = context.getSharedPreferences("launch_list", Context.MODE_PRIVATE)

    fun save(body: String, etag: String?) {
        prefs.edit().putString(BODY, body).putString(ETAG, etag).apply()
    }

    fun body(): String? = prefs.getString(BODY, null)

    fun etag(): String? = prefs.getString(ETAG, null)

    private companion object {
        const val BODY = "body"
        const val ETAG = "etag"
    }
}

class LaunchListRepository(private val fetcher: LaunchListFetcher, private val cache: LaunchListCache) {
    /** Loads the list from the backend, falling back to the last good response. Blocks: call off the main thread. */
    fun load(): LaunchListState = when (val result = fetcher.fetch(cache.etag())) {
        is FetchResult.Ok -> try {
            val list = LaunchList.parse(result.body)
            cache.save(result.body, result.etag)
            LaunchListState.Loaded(list, offline = false)
        } catch (e: JSONException) {
            saved(offline = false)
        }
        is FetchResult.Unreachable -> saved(offline = true)
        else -> saved(offline = false)
    }

    /**
     * The last good response. [offline] says why it is shown: the backend could not be reached. On a
     * server error the saved list is shown as is; its `dataAsOf` tells the viewer how old it is.
     */
    private fun saved(offline: Boolean): LaunchListState {
        val body = cache.body() ?: return LaunchListState.Failed(offline)
        return LaunchListState.Loaded(LaunchList.parse(body), offline)
    }
}
