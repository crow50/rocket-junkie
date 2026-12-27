package app.rocketjunkie.weather

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seam: which places go to the National Weather Service first (#169). Only a place in the US does; any other goes to
 * MET Norway alone and nothing about it reaches the Service. The outline is coarse near a border (see [UsArea]), so
 * the border pairs below are towns a few kilometres either side, not the border itself.
 */
class UsAreaTest {
    private class Place(val name: String, val latitude: Double, val longitude: Double)

    private val us = listOf(
        Place("New York", 40.7128, -74.0060),
        Place("Seattle", 47.6062, -122.3321),
        Place("Honolulu", 21.3069, -157.8583),
        Place("Anchorage", 61.2181, -149.9003),
        Place("San Juan", 18.4663, -66.1057),
        Place("Guam (Hagatna)", 13.4745, 144.7504),
        Place("Washington DC", 38.9072, -77.0369),
        Place("Miami", 25.7617, -80.1918),
        Place("Key West", 24.5551, -81.7800),
        Place("Fairbanks", 64.8378, -147.7164),
        Place("Nome", 64.5011, -165.4064),
        Place("Attu (the Aleutians)", 52.9, 173.0),
        Place("Pago Pago (American Samoa)", -14.2756, -170.7020),
        Place("Saipan (Northern Mariana Islands)", 15.1850, 145.7467),
        Place("Charlotte Amalie (US Virgin Islands)", 18.3419, -64.9307),
        Place("Cape Canaveral", 28.5619, -80.5773),
        Place("Brownsville, a few km from Matamoros", 25.9, -97.45),
        // Near the Canadian border, on the US side
        Place("Buffalo", 42.8864, -78.8784),
        Place("Detroit", 42.3314, -83.0458),
        Place("Burlington, Vermont", 44.4759, -73.2121),
        Place("Duluth", 46.7867, -92.1005),
        Place("Port Angeles", 48.1181, -123.4307),
        // Near the Mexican border, on the US side
        Place("San Diego", 32.7157, -117.1611),
        Place("Calexico", 32.6789, -115.4989),
        Place("Nogales, Arizona", 31.3404, -110.9343),
    )

    private val elsewhere = listOf(
        Place("Toronto", 43.6532, -79.3832),
        Place("Vancouver", 49.2827, -123.1207),
        Place("Mexico City", 19.4326, -99.1332),
        Place("Havana", 23.1136, -82.3666),
        Place("Montreal", 45.5017, -73.5673),
        Place("Halifax", 44.6488, -63.5752),
        Place("Victoria, British Columbia", 48.4284, -123.3656),
        Place("Whitehorse", 60.7212, -135.0568),
        Place("Nassau", 25.0443, -77.3504),
        Place("Santo Domingo", 18.4861, -69.9312),
        // Near the Canadian border, on the other side
        Place("Windsor, Ontario", 42.3149, -83.0364),
        Place("Niagara Falls, Ontario", 43.0896, -79.0849),
        Place("Abbotsford", 49.0504, -122.3045),
        Place("Sault Ste. Marie, Ontario", 46.5219, -84.3333),
        // Near the Mexican border, on the other side
        Place("Tijuana", 32.5149, -117.0382),
        Place("Nuevo Laredo", 27.4763, -99.5164),
        Place("Matamoros", 25.8697, -97.5029),
        Place("Ciudad Juarez", 31.6904, -106.4245),
        Place("Nogales, Sonora", 31.3086, -110.9460),
        // Open sea, far from any land
        Place("the middle of the Atlantic", 35.0, -45.0),
        Place("the middle of the Pacific", 30.0, -140.0),
    )

    @Test
    fun placesInTheUsAreInTheNationalWeatherServicesArea() {
        for (p in us) assertTrue("${p.name} is in the US", UsArea.contains(p.latitude, p.longitude))
    }

    @Test
    fun placesOutsideTheUsAreNot() {
        for (p in elsewhere) assertFalse("${p.name} is not in the US", UsArea.contains(p.latitude, p.longitude))
    }

    /** What the Service is sent: every address the fetcher asks for, with nothing answered, so MET Norway is tried after a 404. */
    private fun urlsAskedFor(place: Place): List<String> {
        val urls = mutableListOf<String>()
        HttpSkyFetcher { url, _ ->
            urls += url
            HttpAnswer(404, "{}", null)
        }.forecast(place.latitude, place.longitude, Instant.parse("2026-12-10T12:00:00Z"))
        return urls
    }

    @Test
    fun aPlaceInTheUsGoesToTheServiceFirstAndThenFallsBackToMetNorwayOn404() {
        for (p in us) {
            val urls = urlsAskedFor(p)
            assertTrue("${p.name}: the Service first", urls.first().startsWith("https://api.weather.gov/points/"))
            assertTrue("${p.name}: MET Norway after its 404", urls.last().startsWith("https://api.met.no/"))
            assertEquals("${p.name}: one place, two asks", 2, urls.size)
        }
    }

    @Test
    fun aPlaceOutsideTheUsGoesToMetNorwayAloneAndNothingReachesTheService() {
        for (p in elsewhere) {
            val urls = urlsAskedFor(p)
            assertEquals("${p.name}: MET Norway only", 1, urls.size)
            assertTrue("${p.name}: MET Norway", urls.single().startsWith("https://api.met.no/"))
            assertFalse("${p.name}: nothing to the Service", urls.any { "weather.gov" in it })
        }
    }

    /** Rounded to 11 km for the ask, but the border is decided on the place itself, or Windsor would round into Detroit. */
    @Test
    fun theBorderIsDecidedOnTheUnroundedPlace() {
        val windsor = elsewhere.first { it.name.startsWith("Windsor") }
        val detroit = us.first { it.name == "Detroit" }
        // They round to the same tenth of a degree...
        assertEquals(roundedForWeather(windsor.latitude), roundedForWeather(detroit.latitude), 0.0)
        assertEquals(roundedForWeather(windsor.longitude), roundedForWeather(detroit.longitude), 0.0)
        // ...and are still told apart.
        assertTrue(urlsAskedFor(detroit).first().contains("weather.gov"))
        assertFalse(urlsAskedFor(windsor).any { it.contains("weather.gov") })
    }
}
