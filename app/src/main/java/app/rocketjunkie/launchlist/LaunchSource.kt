package app.rocketjunkie.launchlist

import app.rocketjunkie.launchpage.LaunchDetailSource
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

sealed interface FetchResult {
    /** `200`: a new list. [serverTime] is the server's `Date` header, if it sent one. */
    data class Fresh(val body: String, val etag: String?, val serverTime: Instant?) : FetchResult

    /** `304`: the list we hold is still current. It still tells us the server's time. */
    data class NotModified(val serverTime: Instant?) : FetchResult

    /** `404`: the server has no such Launch. */
    data object NotFound : FetchResult

    /** No answer we can use. [offline] means we could not reach the server at all. */
    data class Unavailable(val offline: Boolean) : FetchResult
}

/** Where the list comes from. The real one is HTTP; tests use fixtures. */
fun interface LaunchSource {
    /** Blocking. [etag] is the ETag of the list we hold, for a conditional GET. */
    fun fetch(etag: String?): FetchResult
}

/**
 * `GET {baseUrl}/launches`, `GET {baseUrl}/launches/{id}`, `GET {baseUrl}/events`, and `GET {baseUrl}/events/{id}`,
 * each with `If-None-Match` over standard OkHttp (#216). Sends nothing about the user: no cookies, no account, and
 * a fixed User-Agent instead of the platform default, which names the device model.
 */
class HttpLaunchSource(
    private val baseUrl: String,
    private val userAgent: String,
    connectTimeoutMillis: Int = 10_000,
    readTimeoutMillis: Int = 15_000,
) : LaunchSource, LaunchDetailSource {
    private val client = OkHttpClient.Builder()
        .connectTimeout(connectTimeoutMillis.toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMillis.toLong(), TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override fun fetch(etag: String?): FetchResult = get(listOf("launches"), etag)

    /** `GET {baseUrl}/events/{id}` (#29): one Event's page, with the same conditional GET. */
    fun fetchEvent(id: String, etag: String?): FetchResult = get(listOf("events", id), etag)

    /** `GET {baseUrl}/events` (#28), with the same conditional GET. */
    fun fetchEvents(etag: String?): FetchResult = get(listOf("events"), etag)

    // Encoded as a single path segment, so an id (which may come from an intent) can never name another route.
    override fun fetch(id: String, etag: String?): FetchResult = get(listOf("launches", id), etag)

    private fun get(segments: List<String>, etag: String?): FetchResult {
        val base = baseUrl.trimEnd('/').toHttpUrlOrNull() ?: return FetchResult.Unavailable(offline = false)
        val url = base.newBuilder().apply {
            for (segment in segments) addPathSegment(segment)
        }.build()
        val request = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val serverTime = response.headers.getInstant("Date")
                when (response.code) {
                    200 -> FetchResult.Fresh(response.body?.string().orEmpty(), response.header("ETag"), serverTime)
                    304 -> FetchResult.NotModified(serverTime)
                    404 -> FetchResult.NotFound
                    else -> FetchResult.Unavailable(offline = false)
                }
            }
        } catch (e: IOException) {
            // Could not connect or the connection dropped: from the phone this is "offline".
            FetchResult.Unavailable(offline = true)
        }
    }
}
