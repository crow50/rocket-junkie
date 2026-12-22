package app.rocketjunkie.about

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONException
import org.json.JSONObject

/** `GET {baseUrl}/health`: the commit the Worker was deployed from. Sends nothing about the user. */
class HttpServerVersion(private val baseUrl: String, private val userAgent: String) {
    /** Blocking. The short commit, `dev` for a deploy that named none, or null if there is no usable answer. */
    fun fetch(): String? {
        return try {
            val connection = URL(baseUrl.trimEnd('/') + "/health").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", userAgent)
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
                val body = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                val version = JSONObject(body).optString("version")
                // Only a commit id or "dev" is shown, so nothing else a server says reaches the screen.
                version.takeIf { it == "dev" || it.matches(Regex("[0-9a-f]{7,64}")) }?.let(AppAbout::shortCommit)
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        }
    }
}
