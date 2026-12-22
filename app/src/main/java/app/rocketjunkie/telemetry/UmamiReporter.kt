package app.rocketjunkie.telemetry

import android.content.Context
import android.os.Build
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Where the owner's Umami takes events and which of its sites they belong to (docs/error-reporting.md). Both come
 * from the build, not the repository, so a build without them has no usage events at all.
 */
class UmamiConfig private constructor(val sendUrl: URL, val websiteId: String) {
    companion object {
        /**
         * The config for [baseUrl] (Umami's address, without `/api/send`) and [websiteId], or null if either is
         * missing or the address is not `https`. A loopback `http` address is allowed for tests and for a phone
         * reaching a server through `adb reverse`; nothing else crosses a network unencrypted.
         */
        fun of(baseUrl: String, websiteId: String): UmamiConfig? {
            val id = websiteId.trim()
            val base = baseUrl.trim().trimEnd('/')
            if (id.isEmpty() || base.isEmpty()) return null
            return try {
                val uri = URI(base)
                val loopback = uri.host == "127.0.0.1" || uri.host == "localhost"
                val allowed = uri.host != null && (uri.scheme == "https" || (uri.scheme == "http" && loopback))
                if (allowed) UmamiConfig(URL("$base/api/send"), id) else null
            } catch (e: java.net.URISyntaxException) {
                null
            } catch (e: java.net.MalformedURLException) {
                null
            }
        }
    }
}

/**
 * What a phone says about itself with every event: the app, the Android version, the phone's make and model, its
 * language and screen size. Umami reads the operating system and device kind from the user agent built from them.
 * It is no ID: two phones of one model, version and language look the same. [of] reads this phone.
 */
class UmamiClient(
    val appVersion: String,
    val debug: Boolean,
    val androidRelease: String,
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
    val language: String,
    val screen: String,
) {
    /** Umami drops a request whose user agent does not look like a browser's, so this starts the way one does. */
    val userAgent: String
        get() = "Mozilla/5.0 (Linux; Android ${header(androidRelease)}; ${header(model)}) RocketJunkie/${header(appVersion)}"

    companion object {
        fun of(context: Context, appVersion: String, debug: Boolean): UmamiClient {
            val metrics = context.resources.displayMetrics
            return UmamiClient(
                appVersion = appVersion,
                debug = debug,
                androidRelease = Build.VERSION.RELEASE.orEmpty(),
                sdkInt = Build.VERSION.SDK_INT,
                manufacturer = Build.MANUFACTURER.orEmpty(),
                model = Build.MODEL.orEmpty(),
                language = Locale.getDefault().toLanguageTag(),
                screen = "${metrics.widthPixels}x${metrics.heightPixels}",
            )
        }

        /** A value that is safe inside a header: letters, digits, space, dot, dash, underscore and plus only. */
        private fun header(value: String) = value.filter { it.isLetterOrDigit() || it in " ._-+" }
    }
}

/**
 * Sends [UsageEvent]s to Umami's event endpoint (`POST /api/send`), started and stopped only through
 * [ErrorReporting], so it runs only for someone who turned the switch on. It is best effort and keeps nothing:
 * an event that cannot be sent is dropped, and turning the switch off drops any not yet sent.
 *
 * An event with a page is a page view; the others are named events on the last page seen. Each carries
 * [UmamiClient]'s facts. It never carries a Launch, an ID, a place or a time, and Umami, which gets the
 * connection, works out a country from it and keeps no IP address.
 *
 * [post] is for tests, to see what would be sent.
 */
class UmamiReporter(
    private val config: UmamiConfig,
    private val client: UmamiClient,
    private val post: (url: URL, userAgent: String, body: String) -> Unit = ::postJson,
) : Reporter {
    private val lock = Any()
    private var executor: ExecutorService? = null

    @Volatile
    private var page = "/"

    override fun start() {
        synchronized(lock) {
            if (executor == null) executor = Executors.newSingleThreadExecutor { Thread(it, "umami").apply { isDaemon = true } }
        }
    }

    override fun stop() {
        synchronized(lock) {
            executor?.shutdownNow()
            executor = null
        }
    }

    override fun record(event: UsageEvent) {
        val body = body(event)
        synchronized(lock) {
            try {
                executor?.execute { send(body) }
            } catch (e: RejectedExecutionException) {
                // Stopped meanwhile: the event is dropped, as it should be.
            }
        }
    }

    private fun send(body: String) {
        try {
            post(config.sendUrl, client.userAgent, body)
        } catch (e: Exception) {
            // Best effort, and never a log of what was in it.
        }
    }

    /** The request body for [event]. Fixed in shape, so a test can pin all of it. */
    internal fun body(event: UsageEvent): String {
        event.page?.let { page = it }
        val named = if (event.page == null) ""","name":${quote(event.eventName)}""" else ""
        return buildString {
            append("""{"type":"event","payload":{""")
            append(""""website":${quote(config.websiteId)}""")
            append(""","hostname":"$HOSTNAME"""")
            append(""","url":${quote(page)}""")
            append(""","language":${quote(client.language)}""")
            append(""","screen":${quote(client.screen)}""")
            append(named)
            append(""","data":{""")
            append(""""app_version":${quote(client.appVersion)}""")
            append(""","build":"${if (client.debug) "debug" else "release"}"""")
            append(""","android":${quote(client.androidRelease)}""")
            append(""","sdk":${client.sdkInt}""")
            append(""","manufacturer":${quote(client.manufacturer)}""")
            append(""","model":${quote(client.model)}""")
            append("}}}")
        }
    }

    private companion object {
        const val HOSTNAME = "app.rocketjunkie"

        /** A JSON string: quotes, backslashes and control characters escaped. */
        fun quote(value: String): String = buildString {
            append('"')
            for (c in value) {
                when {
                    c == '"' -> append("\\\"")
                    c == '\\' -> append("\\\\")
                    c < ' ' -> append("\\u%04x".format(c.code))
                    else -> append(c)
                }
            }
            append('"')
        }
    }
}

/** One POST of JSON to Umami. Throws on any failure; the caller drops the event. */
internal fun postJson(url: URL, userAgent: String, body: String) {
    val bytes = body.toByteArray(Charsets.UTF_8)
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("User-Agent", userAgent)
        connection.outputStream.use { it.write(bytes) }
        // Reading the status is what completes the request.
        connection.responseCode
    } finally {
        connection.disconnect()
    }
}
