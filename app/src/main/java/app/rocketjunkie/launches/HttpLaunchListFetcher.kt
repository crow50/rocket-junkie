package app.rocketjunkie.launches

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Sends `GET /launches` to the read API at [baseUrl] (docs/api.md). */
class HttpLaunchListFetcher(private val baseUrl: String) : LaunchListFetcher {
    override fun fetch(ifNoneMatch: String?): FetchResult {
        val connection = try {
            URL("${baseUrl.trimEnd('/')}/launches").openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return FetchResult.Unreachable(e)
        }
        return try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            ifNoneMatch?.let { connection.setRequestProperty("If-None-Match", it) }
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> FetchResult.Ok(
                    body = connection.inputStream.bufferedReader().use { it.readText() },
                    etag = connection.getHeaderField("ETag"),
                )
                HttpURLConnection.HTTP_NOT_MODIFIED -> FetchResult.NotModified
                else -> FetchResult.HttpError(code)
            }
        } catch (e: IOException) {
            FetchResult.Unreachable(e)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 15_000
    }
}
