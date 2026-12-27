package app.rocketjunkie.launchpage

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.PadWeather
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.launchlist.fixture
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

/**
 * Seam: what the Launch page shows of a rocket (issue #60), from fixtures. The rocket is the real Falcon 9
 * Block 5 | USSF-491 capture; its variants are SYNTHETIC edits. Expected strings are literals.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h5000dp")
class RocketSectionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val phoneZone = TimeZone.getDefault()

    @Before
    fun useUtc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(phoneZone)

    private val base = LaunchDetailJson.parse(fixture("launch-detail-rocket.json"), NOW).detail
    private val rocket = base.rocketDetail!!
    private val core = rocket.boosters!!.single()

    private fun show(detail: LaunchDetail = base) {
        val state = LaunchPageState.Loaded(detail, DataFreshness(NOW, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW))
        composeRule.setContent {
            LaunchPageScreen(state, Moment(NOW, 5_000), LaunchListSettings(), onBack = {}, onRetry = {}, onOpenLaunch = {})
        }
    }

    private fun with(rocketDetail: ApiRocketDetail?) = base.copy(rocketDetail = rocketDetail)
    private fun withBooster(change: ApiBooster.() -> ApiBooster) = with(rocket.copy(boosters = listOf(core.change())))
    private fun withLanding(change: ApiLanding.() -> ApiLanding) = withBooster { copy(landing = landing!!.change()) }

    private fun texts() = composeRule.allTexts().map { it.replace(' ', ' ') }
    private fun assertShows(vararg expected: String) {
        val shown = texts()
        for (e in expected) assertTrue("\"$e\" not in $shown", e in shown)
    }
    private fun assertNowhere(vararg parts: String) {
        val shown = texts()
        for (p in parts) assertTrue("\"$p\" in $shown", shown.none { p in it })
    }

    // Landing-site weather (#16).

    private val sky = PadWeather(skyCoverPercent = 56, forecastFor = java.time.Instant.parse("2026-12-14T06:00:00Z"), source = "National Weather Service", credit = null)
    private val elsewhere = GeoPoint(28.4858, -80.5444) // a landing zone about 8 km from the Cape's pads

    @Test
    fun aLandingSiteElsewhereShowsItsOwnCloudWithTheSourceAndTime() {
        show(withLanding { copy(position = elsewhere, weather = sky) })
        assertShows("Cloud over the landing site: 56% (forecast by National Weather Service for 06:00 UTC)")
        assertNowhere("Lands at the launch site")
    }

    @Test
    fun aLandingAtThePadIsOneAndSaysSoInsteadOfAnotherReadingOfTheSamePlace() {
        val pad = base.launch.padPosition!!
        // 0.4 km away: the same place by the Worker's rule, so the cloud is the pad's and is not shown twice.
        show(withLanding { copy(position = GeoPoint(pad.latitude + 0.0036, pad.longitude), weather = sky) })
        assertShows("Lands at the launch site. Its cloud forecast is the pad's, under the visibility chip.")
        assertNowhere("Cloud over the landing site")
    }

    @Test
    fun aDroneShipShowsNoCloudAndNoLaunchSiteNote() {
        show(withLanding { copy(position = null, weather = null) })
        assertNowhere("Cloud over", "Lands at the launch site")
    }

    @Test
    fun aLandingSiteWithoutAForecastShowsNoCloud() {
        show(withLanding { copy(position = elsewhere, weather = null) })
        assertNowhere("Cloud over")
    }

    @Test
    fun metNorwaysCreditIsShownWithItsLandingForecast() {
        show(withLanding { copy(position = elsewhere, weather = sky.copy(source = "MET Norway", credit = "Weather data from MET Norway, CC BY 4.0")) })
        assertShows("Weather data from MET Norway, CC BY 4.0")
    }

    @Test
    fun theVehicleBoosterAndLandingAreShownInMetricUnits() {
        show()

        assertShows(
            "The rocket", "Specifications",
            "70 m tall · 3.65 m wide",
            "Liftoff mass 549 t · thrust 7,607 kN",
            "To low Earth orbit 22,800 kg · to geostationary transfer orbit 8,300 kg",
            "Reusable",
            "Rocket type first launched 11 May 2018",
            "656 launches, 655 successful",
            "641 landings in 646 attempts",
            "Core booster", "B1093", "Flight 19 · reused",
            "Last flew 31 Oct 2026 · 46 d 22 h turnaround",
            "Flown 18 times · 18 of 18 landings succeeded",
            "Landing", "Of Course I Still Love You", "Autonomous Spaceport Drone Ship (ASDS)", "Landing planned", "574 km downrange",
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h5000dp")
    fun theSameInFeetAndPoundsForAPhoneThatUsesThem() {
        show()

        assertShows(
            "230 ft tall · 12 ft wide",
            "Liftoff mass 1,210,000 lb · thrust 1,710,000 lbf",
            "To low Earth orbit 50,300 lb · to geostationary transfer orbit 18,300 lb",
            "Reusable",
            "Rocket type first launched May 11, 2018",
            "Last flew Oct 31, 2026 · 46 d 22 h turnaround",
            "357 mi downrange",
        )
    }

    // #176: "Not reusable · first flew <date>" read as if this rocket had flown before.
    @Test
    fun reuseAndTheRocketTypesFirstLaunchAreTwoLinesAndASingleUseRocketSaysSingleUse() {
        show(with(rocket.copy(vehicle = rocket.vehicle!!.copy(reusable = false, maidenFlight = "2022-12-09"))))

        assertShows("Single use", "Rocket type first launched 9 Dec 2022")
        assertNowhere("Not reusable", "first flew", "·  first", "Single use ·")
    }

    @Test
    fun eachOfTheTwoLinesShowsAloneWhenTheOtherIsNotKnown() {
        show(with(rocket.copy(vehicle = rocket.vehicle!!.copy(reusable = null, maidenFlight = "2018-05-11"))))
        assertShows("Rocket type first launched 11 May 2018")
        assertNowhere("Reusable", "Single use")
    }

    @Test
    fun aFirstLaunchStillAheadSaysItIsPlannedNotLaunched() {
        show(with(rocket.copy(vehicle = rocket.vehicle!!.copy(reusable = true, maidenFlight = "2099-01-02"))))
        assertShows("Reusable")
        assertNowhere("first launched")
        assertTrue(texts().any { it.startsWith("Rocket type first launch planned ") })
    }

    @Test
    fun aRocketWithNeitherShowsNeitherLine() {
        show(with(rocket.copy(vehicle = rocket.vehicle!!.copy(reusable = null, maidenFlight = null))))
        assertNowhere("Reusable", "Single use", "Rocket type first")
    }

    // #177: Starship's ship has its own landing, under the booster's, named for the ship.
    private val shipLanding = ApiLanding(
        attempt = true, success = true, description = "Ship 43 has returned to its launch site at Starbase.", downrangeKm = 0.0,
        location = Named("Orbital Launch Mount B", "OLM-B"), position = null, type = Named("Return to Launch Site", "RTLS"),
    )

    @Test
    fun aShipsLandingIsItsOwnCardNamedForTheShipAndTheBoostersIsNamedForTheBooster() {
        show(with(rocket.copy(spacecraft = listOf(ApiSpacecraft("Ship 43", "S43", shipLanding)))))

        assertShows("Landing · Ship 43", "Orbital Launch Mount B", "Return to Launch Site (RTLS)", "Landed", "Landing · B1093")
        assertNowhere("Booster S43", "Ship 43 booster")
    }

    @Test
    fun aShipsPlannedLandingBeforeItLandsSaysPlanned() {
        show(with(rocket.copy(spacecraft = listOf(ApiSpacecraft("Ship 43", "S43", shipLanding.copy(success = null))))))
        assertShows("Landing · Ship 43")
        assertTrue(texts().count { it == "Landing planned" } >= 1)
    }

    @Test
    fun aLaunchWithoutASpacecraftLandingKeepsTheSingleLandingCardAsItWas() {
        show()
        assertShows("Landing")
        assertNowhere("Landing · ")
    }

    @Test
    fun aLaunchWithNoRocketDetailShowsNoneOfIt() {
        show(with(null))

        assertNowhere("The rocket", "Specifications", "Booster", "Landing")
        composeRule.onAllNodesWithContentDescription("Where this came from: Rocket details").assertCountEquals(0)
    }

    @Test
    fun aBoosterOnItsFirstFlightHasNoPreviousFlight() {
        show(withBooster { copy(reused = false, flightNumber = 1, previousFlightDate = null, turnaroundSeconds = null) })

        assertShows("First flight")
        assertNowhere("Last flew", "reused", "turnaround")
    }

    @Test
    fun aBoosterNotMarkedReusedButOnALaterFlightSaysWhichFlightNotFirst() {
        show(withBooster { copy(reused = false, flightNumber = 3) })

        assertShows("Flight 3")
        assertNowhere("First flight")
    }

    @Test
    fun aRecordOfNothingIsLeftOutRatherThanShownAsZero() {
        show(
            with(
                rocket.copy(
                    vehicle = rocket.vehicle!!.copy(attemptedLandings = 0, successfulLandings = 0),
                    boosters = listOf(core.copy(flights = 0, attemptedLandings = 0, successfulLandings = 0)),
                ),
            ),
        )

        assertNowhere("0 landings", "Flown 0 times", "0 of 0")
        assertShows("656 launches, 655 successful")
    }

    @Test
    fun aMissingValueLeavesOutItsLineAndAnEmptyCardIsNotDrawn() {
        show(
            with(
                rocket.copy(
                    vehicle = RocketVehicle(
                        "Falcon 9 Block 5", "Block 5", null, null, null, null, null, null, null, null, null, null, null, null, null,
                    ),
                    boosters = emptyList(),
                ),
            ),
        )

        assertNowhere("Specifications", "Booster", "Landing", "tall", "Liftoff", "launches,")
    }

    @Test
    fun aSuccessfulLandingSaysLanded() {
        show(withLanding { copy(success = true) })
        assertShows("Landed")
        assertNowhere("Landing planned")
    }

    @Test
    fun aLandingWithNoOutcomeAfterLiftoffSaysTheResultIsNotReportedNotThatItIsPlanned() {
        val flown = base.copy(launch = base.launch.copy(state = LaunchState.SUCCESS))
        show(flown)

        assertShows("Landing result not reported")
        assertNowhere("Landing planned")
    }

    @Test
    fun aLandingInFlightIsNotYetPlannedEither() {
        show(base.copy(launch = base.launch.copy(state = LaunchState.IN_FLIGHT)))
        assertShows("Landing result not reported")
    }

    @Test
    fun aFailedLandingSaysSo() {
        show(withLanding { copy(success = false) })
        assertShows("Landing failed")
    }

    @Test
    fun aLandingLLTwoSaysIsNotPlannedSaysThat() {
        show(withLanding { copy(attempt = false, success = null, location = null, type = null, downrangeKm = null) })
        assertShows("No landing planned")
        assertNowhere("downrange", "Of Course")
    }

    @Test
    fun aLandingWithNoStatedPlanOrOutcomeSaysNeither() {
        show(withLanding { copy(attempt = null, success = null) })
        assertShows("Of Course I Still Love You")
        assertNowhere("Landing planned", "Landed", "No landing planned", "Landing failed")
    }

    @Test
    fun aBoosterWithNoLandingHasNoLandingCard() {
        show(withBooster { copy(landing = null) })
        assertShows("B1093")
        assertNowhere("Landing", "downrange")
    }

    @Test
    fun aTypeAndPlaceNotSeenBeforeAreShownAsGiven() {
        show(withLanding { copy(type = Named("Hovercraft Of The Future", null), location = Named("Somewhere New", null)) })
        assertShows("Somewhere New", "Hovercraft Of The Future")
    }

    @Test
    fun everyBoosterOfASideBoosterRocketHasItsOwnCardsNamedByItsPart() {
        val side = core.copy(type = "Strap-on Booster", serialNumber = "B1086")
        val side2 = core.copy(type = "Strap-on Booster", serialNumber = "B1087")
        show(with(rocket.copy(boosters = listOf(core, side, side2))))

        assertShows("Core booster", "B1093", "B1086", "B1087")
        assertTrue(texts().count { it == "Side booster" } == 2)
        // Each landing says which booster it is for once there are several.
        assertShows("Landing · B1093", "Landing · B1086", "Landing · B1087")
    }

    @Test
    fun theInfoControlOnEachCardSaysWhereTheRocketDetailCameFrom() {
        show()

        // One for the specifications, one for the booster and one for its landing.
        composeRule.onAllNodesWithContentDescription("Where this came from: Rocket details").assertCountEquals(3)
        composeRule.onAllNodesWithContentDescription("Where this came from: Rocket details").onFirst().performClick()

        assertShows(
            "Where this came from", "Listed by Launch Library 2",
            "It's what they list for this launch's rocket and booster.",
        )
    }
}
