package app.rocketjunkie.weather

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import org.json.JSONException
import org.json.JSONObject

/** One answer of a weather service: the status, the body, and when it says the answer expires. */
class HttpAnswer(val status: Int, val body: String, val expires: Instant?)

/** A blocking GET. The real one is [HttpGet.Real]; tests give fixed answers. */
fun interface HttpGet {
    @Throws(IOException::class)
    fun get(url: String, accept: String): HttpAnswer

    /** What goes out is the address, the User-Agent and nothing else: no cookies, no account, no device model. */
    class Real(private val userAgent: String) : HttpGet {
        override fun get(url: String, accept: String): HttpAnswer {
            val connection = URL(url).openConnection() as HttpURLConnection
            return try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("User-Agent", userAgent)
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                val expires = connection.getHeaderField("Expires")?.let {
                    try {
                        java.time.ZonedDateTime.parse(it, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
                    } catch (e: DateTimeParseException) {
                        null
                    }
                }
                HttpAnswer(status, body, expires)
            } finally {
                connection.disconnect()
            }
        }
    }
}

/** Where a forecast for a place comes from. Null means none could be had; the estimate then goes on without sky cover. */
fun interface SkyFetcher {
    fun forecast(latitude: Double, longitude: Double, now: Instant): SkyForecast?
}

/**
 * The National Weather Service in the US, MET Norway anywhere else or where the Service does not cover the
 * place: the same two services, and the same reading of them, as the Worker uses for launch pads. Called
 * with the place rounded to one decimal, and with a User-Agent that names the app and the project, never the
 * user. One retry after a 5xx or a dropped connection.
 */
class HttpSkyFetcher(private val http: HttpGet) : SkyFetcher {
    override fun forecast(latitude: Double, longitude: Double, now: Instant): SkyForecast? {
        val lat = roundedForWeather(latitude)
        val lon = roundedForWeather(longitude)
        return try {
            (if (inNwsArea(lat, lon)) nws(lat, lon, now) else null) ?: metNorway(lat, lon, now)
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        } catch (e: IllegalStateException) {
            null
        }
    }

    /** One GET with one retry; null for a 404, an exception for anything else that is not a 200. */
    private fun getJson(url: String, accept: String): HttpAnswer? {
        var last: IOException? = null
        repeat(2) {
            try {
                val answer = http.get(url, accept)
                when {
                    answer.status == 404 -> return null
                    answer.status in 500..599 -> last = IOException("answered ${answer.status}")
                    answer.status != 200 -> throw IllegalStateException("answered ${answer.status}")
                    else -> return answer
                }
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("no answer")
    }

    private fun nws(lat: Double, lon: Double, now: Instant): SkyForecast? {
        val point = getJson("https://api.weather.gov/points/$lat,$lon", "application/geo+json") ?: return null
        val gridUrl = JSONObject(point.body).optJSONObject("properties")?.optString("forecastGridData").orEmpty()
        // Only a link that stays on the Service's own host is followed.
        check(gridUrl.startsWith("https://api.weather.gov/gridpoints/")) { "no forecast grid" }
        val grid = getJson(gridUrl, "application/geo+json") ?: throw IllegalStateException("no grid")
        val values = JSONObject(grid.body).optJSONObject("properties")?.optJSONObject("skyCover")?.optJSONArray("values")
            ?: throw IllegalStateException("no sky cover")
        val points = mutableListOf<Pair<Long, Int>>()
        for (i in 0 until values.length()) {
            val entry = values.optJSONObject(i) ?: continue
            val percent = percent(entry.opt("value")) ?: continue
            for (at in hoursOf(entry.optString("validTime"))) points += at to percent
        }
        return build("National Weather Service", null, lat, lon, now, grid.expires, points)
    }

    private fun metNorway(lat: Double, lon: Double, now: Instant): SkyForecast? {
        val answer = getJson("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=$lat&lon=$lon", "application/json") ?: return null
        val series = JSONObject(answer.body).optJSONObject("properties")?.optJSONArray("timeseries")
            ?: throw IllegalStateException("no time series")
        val points = mutableListOf<Pair<Long, Int>>()
        for (i in 0 until series.length()) {
            val step = series.optJSONObject(i) ?: continue
            val at = try {
                Instant.parse(step.optString("time")).epochSecond
            } catch (e: DateTimeParseException) {
                continue
            }
            val percent = percent(step.optJSONObject("data")?.optJSONObject("instant")?.optJSONObject("details")?.opt("cloud_area_fraction")) ?: continue
            points += at to percent
        }
        // MET Norway's terms ask for credit under CC BY 4.0.
        return build("MET Norway", "Weather data from MET Norway, CC BY 4.0", lat, lon, now, answer.expires, points)
    }

    private fun build(source: String, credit: String?, lat: Double, lon: Double, now: Instant, expires: Instant?, points: List<Pair<Long, Int>>): SkyForecast {
        // Only the next few days matter: a Launch further off is not shown with a forecast hour.
        val from = now.minus(Duration.ofHours(1)).epochSecond
        val to = now.plus(Duration.ofDays(10)).epochSecond
        val kept = points.filter { it.first in from..to }.sortedBy { it.first }
        check(kept.isNotEmpty()) { "no usable sky cover" }
        val soonest = now.plus(Duration.ofMinutes(15))
        val latest = now.plus(Duration.ofHours(6))
        val next = (expires ?: now.plus(Duration.ofHours(1))).let { if (it < soonest) soonest else if (it > latest) latest else it }
        return SkyForecast(lat, lon, source, credit, now, next, kept)
    }

    private fun percent(value: Any?): Int? = (value as? Number)?.toDouble()?.takeIf { it in 0.0..100.0 }?.let { Math.round(it).toInt() }

    /** The hourly times (epoch seconds) an NWS interval such as "2026-12-24T16:00:00+00:00/PT3H" covers. */
    private fun hoursOf(validTime: String): List<Long> {
        val start = validTime.substringBefore('/')
        val match = DURATION.matchEntire(validTime.substringAfter('/', ""))
        val from = try {
            java.time.OffsetDateTime.parse(start).toInstant().epochSecond
        } catch (e: DateTimeParseException) {
            return emptyList()
        }
        if (match == null) return emptyList()
        val hours = ((match.groupValues[1].ifEmpty { "0" }.toInt() * 24 + match.groupValues[2].ifEmpty { "0" }.toInt()).takeIf { it > 0 } ?: 1).coerceAtMost(48)
        return List(hours) { from + it * 3600L }
    }

    private companion object {
        val DURATION = Regex("""P(?:(\d+)D)?(?:T(?:(\d+)H)?)?""")

        /** Where the National Weather Service forecasts, roughly: the states and territories. A 404 from it still means "not covered". */
        fun inNwsArea(latitude: Double, longitude: Double) = latitude in 17.0..72.0 && longitude in -180.0..-64.0
    }
}
