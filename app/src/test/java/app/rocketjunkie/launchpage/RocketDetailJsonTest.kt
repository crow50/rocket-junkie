package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.visibility.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/**
 * Seam: reading a Launch's `rocketDetail` from `GET /launches/:id` (issue #60, docs/api.md). Expected
 * values are literals from the real Falcon 9 Block 5 | USSF-491 capture the fixture holds.
 */
@RunWith(RobolectricTestRunner::class)
class RocketDetailJsonTest {
    private val serverTime = Instant.parse("2026-12-16T12:00:00Z")
    private val detail = LaunchDetailJson.parse(fixture("launch-detail-rocket.json"), serverTime).detail.rocketDetail!!

    @Test
    fun readsTheVehicle() {
        val v = detail.vehicle!!
        assertEquals("Falcon 9 Block 5", v.fullName)
        assertEquals("Block 5", v.variant)
        assertEquals(true, v.reusable)
        assertEquals(70.0, v.lengthM!!, 0.0)
        assertEquals(3.65, v.diameterM!!, 0.0)
        assertEquals(549.0, v.liftoffMassT!!, 0.0)
        assertEquals(7607.0, v.thrustKn!!, 0.0)
        assertEquals(22800.0, v.leoCapacityKg!!, 0.0)
        assertEquals(8300.0, v.gtoCapacityKg!!, 0.0)
        assertEquals("2018-05-11", v.maidenFlight)
        assertEquals(656, v.totalLaunches)
        assertEquals(655, v.successfulLaunches)
        assertEquals(646, v.attemptedLandings)
        assertEquals(641, v.successfulLandings)
    }

    @Test
    fun readsTheBoosterAndItsLanding() {
        val b = detail.boosters!!.single()
        assertEquals("Core", b.type)
        assertEquals(true, b.reused)
        assertEquals(19, b.flightNumber)
        assertEquals("B1093", b.serialNumber)
        assertEquals(Instant.parse("2026-10-31T04:04:34Z"), b.previousFlightDate)
        assertEquals(4_054_586L, b.turnaroundSeconds)
        assertEquals(18, b.flights)
        assertEquals(18, b.successfulLandings)

        val landing = b.landing!!
        assertEquals(true, landing.attempt)
        assertNull(landing.success)
        assertEquals(574.0, landing.downrangeKm!!, 0.0)
        assertEquals(Named("Of Course I Still Love You", "OCISLY"), landing.location)
        assertNull("a drone ship has no coordinates", landing.position)
        assertNull(landing.weather)
        assertEquals(Named("Autonomous Spaceport Drone Ship", "ASDS"), landing.type)
    }

    @Test
    fun readsWhereItCameFrom() {
        assertEquals(
            Provenance(
                type = ProvenanceClass.ASSERTED, agentName = "Launch Library 2", agentVersion = null,
                method = "rocket-detail", retrievedAt = Instant.parse("2026-12-16T11:53:08.244Z"),
                sourceUrl = "https://ll.thespacedevs.com/2.3.0/launches/05ffd064-8ad7-417e-a36c-905f046c602f/",
                fields = emptyList(),
            ),
            detail.provenance,
        )
    }

    @Test
    fun aLaunchWithNoRocketDetailHasNone() {
        assertNull(LaunchDetailJson.parse(fixture("launch-detail-normal.json"), serverTime).detail.rocketDetail)
    }

    @Test
    fun aValueOfTheWrongTypeOrMissingIsLeftOutNotGuessed() {
        val body = fixture("launch-detail-rocket.json")
            .replace("\"lengthM\": 70,", "\"lengthM\": \"seventy\",")
            .replace("\"serialNumber\": \"B1093\"", "\"serialNumber\": null")
            .replace("\"turnaroundSeconds\": 4054586", "\"turnaroundSeconds\": \"P46D\"")
        val parsed = LaunchDetailJson.parse(body, serverTime).detail.rocketDetail!!
        assertNull(parsed.vehicle!!.lengthM)
        assertNull(parsed.boosters!!.single().serialNumber)
        assertNull(parsed.boosters.single().turnaroundSeconds)
        assertEquals(3.65, parsed.vehicle.diameterM!!, 0.0)
    }

    @Test
    fun noBoostersAndNoVehicleAreDifferentFromEachOther() {
        val none = fixture("launch-detail-rocket.json").replace("\"boosters\": [", "\"boostersGone\": [")
        assertNull(LaunchDetailJson.parse(none, serverTime).detail.rocketDetail!!.boosters)
        assertTrue(detail.boosters!!.isNotEmpty())
        assertFalse(detail.vehicle == null)
    }

    @Test
    fun theListsEntryOfALaunchCarriesItToo() {
        val list = """{"launches":[${fixture("launch-detail-rocket.json").let { org.json.JSONObject(it).getJSONObject("launch") }}]}"""
        assertEquals("B1093", LaunchDetailJson.fromList(list, "1", serverTime)!!.rocketDetail!!.boosters!!.single().serialNumber)
    }

    @Test
    fun aLandingWithCoordinatesAndAForecastKeepsBoth() {
        val body = fixture("launch-detail-rocket.json").replace(
            Regex(""""type": \{\s*"name": "Autonomous Spaceport Drone Ship""""),
            """"latitude": 28.4858, "longitude": -80.5444,
              "weather": {"skyCoverPercent": 55.6, "forecastFor": "2026-12-14T06:00:00.000Z", "source": "MET Norway", "credit": "Weather data from MET Norway, CC BY 4.0"},
              "type": {"name": "Autonomous Spaceport Drone Ship"""",
        )
        val landing = LaunchDetailJson.parse(body, serverTime).detail.rocketDetail!!.boosters!!.single().landing!!
        assertEquals(GeoPoint(28.4858, -80.5444), landing.position)
        assertEquals(56, landing.weather!!.skyCoverPercent)
        assertEquals("Weather data from MET Norway, CC BY 4.0", landing.weather!!.credit)
    }

    // #177: the ship's landing, in the shape docs/api.md gives (a SYNTHETIC edit of the Falcon 9 fixture, with Flight 16's ship from the capture).
    private fun withShip(): ApiRocketDetail {
        val root = org.json.JSONObject(fixture("launch-detail-rocket.json"))
        val rocket = root.getJSONObject("launch").getJSONObject("rocketDetail")
        rocket.put(
            "spacecraft",
            org.json.JSONArray().put(
                org.json.JSONObject()
                    .put("name", "Ship 43").put("serialNumber", "S43")
                    .put(
                        "landing",
                        org.json.JSONObject()
                            .put("attempt", true).put("success", true).put("description", "Ship 43 has returned to its launch site at Starbase.")
                            .put("downrangeKm", 0.0)
                            .put("location", org.json.JSONObject().put("name", "Orbital Launch Mount B").put("abbrev", "OLM-B"))
                            .put("latitude", 25.996603).put("longitude", -97.158251)
                            .put("type", org.json.JSONObject().put("name", "Return to Launch Site").put("abbrev", "RTLS")),
                    ),
            ),
        )
        return LaunchDetailJson.parse(root.toString(), serverTime).detail.rocketDetail!!
    }

    @Test
    fun readsTheShipAndItsLanding() {
        val ship = withShip().spacecraft!!.single()
        assertEquals("Ship 43", ship.name)
        assertEquals("S43", ship.serialNumber)
        assertEquals(true, ship.landing!!.success)
        assertEquals(Named("Orbital Launch Mount B", "OLM-B"), ship.landing!!.location)
        assertEquals(GeoPoint(25.996603, -97.158251), ship.landing!!.position)
    }

    @Test
    fun aWorkerThatSaysNothingOfSpacecraftLeavesThemNull() {
        assertNull(detail.spacecraft)
    }
}
