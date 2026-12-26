package app.rocketjunkie.launchlist

import app.rocketjunkie.launchpage.LaunchDetailSource
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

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
 * `GET {baseUrl}/launches` and `GET {baseUrl}/launches/{id}`, each with `If-None-Match`. Sends nothing about the user: no cookies, no
 * account, and a fixed User-Agent instead of the platform default, which names the device model.
 */
class HttpLaunchSource(
    private val baseUrl: String,
    private val userAgent: String,
    private val connectTimeoutMillis: Int = 10_000,
    private val readTimeoutMillis: Int = 15_000,
) : LaunchSource, LaunchDetailSource {
    override fun fetch(etag: String?): FetchResult = get("/launches", etag)

    /** `GET {baseUrl}/events/{id}` (#29): one Event's page, with the same conditional GET. */
    fun fetchEvent(id: String, etag: String?): FetchResult = get("/events/" + URLEncoder.encode(id, "UTF-8"), etag)

    /** `GET {baseUrl}/events` (#28), with the same conditional GET. */
    fun fetchEvents(etag: String?): FetchResult = get("/events", etag)

    // Encoded, so an id (which may come from an intent) can never name another route.
    override fun fetch(id: String, etag: String?): FetchResult = get("/launches/" + URLEncoder.encode(id, "UTF-8"), etag)

    private fun get(path: String, etag: String?): FetchResult {
        val connection = try {
            URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return FetchResult.Unavailable(offline = false)
        }
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", userAgent)
            if (etag != null) connection.setRequestProperty("If-None-Match", etag)
            val serverTime = connection.getHeaderField("Date")?.let(::parseHttpDate)
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    FetchResult.Fresh(body, connection.getHeaderField("ETag"), serverTime)
                }
                HttpURLConnection.HTTP_NOT_MODIFIED -> FetchResult.NotModified(serverTime)
                HttpURLConnection.HTTP_NOT_FOUND -> FetchResult.NotFound
                else -> FetchResult.Unavailable(offline = false)
            }
        } catch (e: IOException) {
            // Could not connect or the connection dropped: from the phone this is "offline".
            FetchResult.Unavailable(offline = true)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseHttpDate(value: String): Instant? = try {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
    } catch (e: DateTimeParseException) {
        null
    }
}
