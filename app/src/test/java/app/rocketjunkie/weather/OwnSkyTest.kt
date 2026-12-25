package app.rocketjunkie.weather

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.LaunchVisibility
import app.rocketjunkie.visibility.Visibility
import app.rocketjunkie.visibility.VisibilityRule
import app.rocketjunkie.visibility.estimate
import app.rocketjunkie.visibility.launchVisibility
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: "Weather where you are" (#16, part 3): what is asked of the weather services and when, that nothing is
 * asked unless the user opted in, and that the forecast feeds the Visibility estimate as the sky cover at Home.
 */
@RunWith(RobolectricTestRunner::class)
class OwnSkyTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val hour = 3600L

    private class Http(val answers: MutableMap<String, MutableList<() -> HttpAnswer>>) : HttpGet {
        val urls = mutableListOf<String>()
        override fun get(url: String, accept: String): HttpAnswer {
            urls += url
            val key = answers.keys.firstOrNull { url.startsWith(it) } ?: return HttpAnswer(404, "{}", null)
            val list = answers[key]!!
            return (if (list.size > 1) list.removeAt(0) else list[0])()
        }
    }

    private fun ok(body: String, expires: Instant? = null) = { HttpAnswer(200, body, expires) }

    private fun nwsGrid(values: List<Pair<Long, Int?>>) = """{"properties":{"skyCover":{"values":[${
        values.joinToString(",") { """{"validTime":"${Instant.ofEpochSecond(it.first).toString().replace("Z", "+00:00")}/PT1H","value":${it.second}}""" }
    }]}}}"""

    private val point = """{"properties":{"forecastGridData":"https://api.weather.gov/gridpoints/MLB/57,72"}}"""

    private fun florida(http: Http) = HttpSkyFetcher(http).forecast(28.5619, -80.5773, now)

    @Test
    fun usesTheNationalWeatherServiceInTheUsWithThePlaceRoundedToOneDecimal() {
        val start = now.epochSecond
        val http = Http(mutableMapOf(
            "https://api.weather.gov/points/" to mutableListOf(ok(point)),
            "https://api.weather.gov/gridpoints/" to mutableListOf(ok(nwsGrid(listOf(start to 56, start + hour to 80, start + 2 * hour to null)))),
        ))

        val forecast = florida(http)!!

        assertEquals("https://api.weather.gov/points/28.6,-80.6", http.urls.first())
        assertEquals("National Weather Service", forecast.source)
        assertNull(forecast.credit)
        assertEquals(listOf(start to 56, start + hour to 80), forecast.points)
        assertEquals(28.6, forecast.latitude, 0.0)
        assertEquals(-80.6, forecast.longitude, 0.0)
    }

    @Test
    fun usesMetNorwayOutsideTheUsWithItsCredit() {
        val body = """{"properties":{"timeseries":[{"time":"2026-12-10T12:00:00Z","data":{"instant":{"details":{"cloud_area_fraction":89.8}}}},{"time":"2026-12-10T13:00:00Z","data":{"instant":{"details":{"cloud_area_fraction":"x"}}}}]}}"""
        val http = Http(mutableMapOf("https://api.met.no/" to mutableListOf(ok(body, now.plus(Duration.ofHours(2))))))

        val forecast = HttpSkyFetcher(http).forecast(5.2391, -52.7687, now)!!

        assertEquals("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=5.2&lon=-52.8", http.urls.single())
        assertEquals("MET Norway", forecast.source)
        assertEquals("Weather data from MET Norway, CC BY 4.0", forecast.credit)
        assertEquals(listOf(now.epochSecond to 90), forecast.points)
        assertEquals(now.plus(Duration.ofHours(2)), forecast.expiresAt)
    }

    @Test
    fun fallsBackToMetNorwayWhereTheServiceDoesNotCoverThePlace() {
        val body = """{"properties":{"timeseries":[{"time":"2026-12-10T12:00:00Z","data":{"instant":{"details":{"cloud_area_fraction":10}}}}]}}"""
        val http = Http(mutableMapOf(
            "https://api.weather.gov/points/" to mutableListOf({ HttpAnswer(404, "{}", null) }),
            "https://api.met.no/" to mutableListOf(ok(body)),
        ))

        assertEquals("MET Norway", florida(http)!!.source)
    }

    @Test
    fun aServiceThatFailsGivesNoForecastAndNothingElseIsTried() {
        val down = Http(mutableMapOf("https://api.weather.gov/points/" to mutableListOf({ HttpAnswer(503, "", null) })))
        assertNull(florida(down))
        assertEquals(2, down.urls.size) // one retry

        val broken = Http(mutableMapOf("https://api.weather.gov/points/" to mutableListOf(ok("<html>"))))
        assertNull(florida(broken))

        val dropped = Http(mutableMapOf("https://api.weather.gov/points/" to mutableListOf({ throw IOException("no route") })))
        assertNull(florida(dropped))

        val elsewhere = Http(mutableMapOf("https://api.weather.gov/points/" to mutableListOf(ok("""{"properties":{"forecastGridData":"https://evil.example/gridpoints/x"}}"""))))
        assertNull(florida(elsewhere))
        assertEquals(1, elsewhere.urls.size)
    }

    // The store: opt-in, cache, and forgetting.

    private class CountingFetcher(var result: SkyForecast?) : SkyFetcher {
        var calls = 0
        override fun forecast(latitude: Double, longitude: Double, now: Instant): SkyForecast? {
            calls++
            return result
        }
    }

    private fun forecastAt(lat: Double, lon: Double, expires: Instant) =
        SkyForecast(lat, lon, "National Weather Service", null, now, expires, listOf(now.epochSecond to 30))

    private val home = GeoPoint(28.5619, -80.5773)

    @Test
    fun nothingIsFetchedUnlessTheUserOptedIn() = runBlocking {
        val fetcher = CountingFetcher(forecastAt(28.6, -80.6, now.plusSeconds(3600)))
        val sky = OwnSky(InMemoryOwnSkyPersistence(), fetcher, Clock.fixed(now, ZoneOffset.UTC))

        sky.refresh(home)

        assertEquals(0, fetcher.calls)
        assertFalse(sky.enabled.value)
        assertNull(sky.forecast.value)
    }

    @Test
    fun onceOptedInItFetchesForHomeKeepsItUntilItExpiresAndFetchesAgainForAnotherPlace() = runBlocking {
        val fetcher = CountingFetcher(forecastAt(28.6, -80.6, now.plusSeconds(3600)))
        val sky = OwnSky(InMemoryOwnSkyPersistence(), fetcher, Clock.fixed(now, ZoneOffset.UTC))
        sky.setEnabled(true)

        sky.refresh(home)
        sky.refresh(home) // still current
        assertEquals(1, fetcher.calls)
        assertNotNull(sky.forecast.value)

        // The same rounded place is the same forecast; another place is another fetch.
        sky.refresh(GeoPoint(28.5801, -80.5901))
        assertEquals(1, fetcher.calls)
        fetcher.result = forecastAt(40.7, -74.0, now.plusSeconds(3600))
        sky.refresh(GeoPoint(40.71, -74.01))
        assertEquals(2, fetcher.calls)
        assertEquals(40.7, sky.forecast.value!!.latitude, 0.0)
    }

    @Test
    fun anExpiredForecastIsFetchedAgainAndAFailureKeepsNothingPastItsExpiry() = runBlocking {
        val persistence = InMemoryOwnSkyPersistence()
        val fetcher = CountingFetcher(forecastAt(28.6, -80.6, now.plusSeconds(60)))
        var later = now
        val clock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant() = later
        }
        val sky = OwnSky(persistence, fetcher, clock)
        sky.setEnabled(true)
        sky.refresh(home)

        later = now.plusSeconds(120)
        fetcher.result = null
        sky.refresh(home) // expired, and the service failed

        assertEquals(2, fetcher.calls)
        assertNull(sky.forecast.value)
        assertNull(persistence.loadForecast())
    }

    @Test
    fun turningItOffForgetsTheForecastAndClearingHomeDoesToo() = runBlocking {
        val persistence = InMemoryOwnSkyPersistence()
        val sky = OwnSky(persistence, CountingFetcher(forecastAt(28.6, -80.6, now.plusSeconds(3600))), Clock.fixed(now, ZoneOffset.UTC))
        sky.setEnabled(true)
        sky.refresh(home)
        assertNotNull(persistence.loadForecast())

        sky.refresh(null)
        assertNull(sky.forecast.value)
        assertNull(persistence.loadForecast())

        sky.refresh(home)
        sky.setEnabled(false)
        assertNull(sky.forecast.value)
        assertNull(persistence.loadForecast())
        assertFalse(persistence.enabled())
    }

    // The estimate.

    private val launch = ApiLaunch(
        id = "1", name = "Falcon 9", status = "Go for Launch",
        targetTime = Instant.parse("2026-12-11T06:00:00Z"), targetTimePrecision = "Minute",
        dateTbd = false, timeTbd = false, windowEnd = null, rocket = null, padName = "SLC-40",
        padPosition = GeoPoint(28.56, -80.57), state = LaunchState.GO, overdue = false,
    )

    private fun sky(percent: Int) = SkyForecast(28.6, -80.6, "National Weather Service", null, now, now.plusSeconds(3600), listOf(launch.targetTime!!.epochSecond to percent))

    @Test
    fun theForecastIsTheSkyCoverAtHomeForTheEstimate() {
        val without = launchVisibility(launch, GeoPoint(28.5, -80.6))!!.estimate!!
        val clear = launchVisibility(launch, GeoPoint(28.5, -80.6), sky = sky(10))!!.estimate!!
        val cloudy = launchVisibility(launch, GeoPoint(28.5, -80.6), sky = sky(90))!!.estimate!!

        assertNull(without.skyCoverPercent)
        assertEquals(Visibility.Possible, without.visibility) // capped without sky cover
        assertEquals(10, clear.skyCoverPercent)
        assertEquals(Visibility.Likely, clear.visibility)
        assertEquals(VisibilityRule.Overcast, cloudy.rule)
        assertEquals(Visibility.Unlikely, cloudy.visibility)
    }

    @Test
    fun aForecastThatDoesNotReachTheLaunchGivesNoSkyCover() {
        val far = SkyForecast(28.6, -80.6, "MET Norway", null, now, now.plusSeconds(3600), listOf(launch.targetTime!!.epochSecond + 5 * hour to 10))

        assertNull(launchVisibility(launch, GeoPoint(28.5, -80.6), sky = far)!!.estimate!!.skyCoverPercent)
        assertTrue(launchVisibility(launch, null, sky = far) is LaunchVisibility.NeedsHome)
    }
}
