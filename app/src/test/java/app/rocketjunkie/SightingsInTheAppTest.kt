package app.rocketjunkie

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.launchlist.FakeSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.MutableClock
import app.rocketjunkie.launchlist.MutableElapsed
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fresh
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.InMemorySightingPersistence
import app.rocketjunkie.visibility.LocalVisibility
import app.rocketjunkie.visibility.Sighting
import app.rocketjunkie.visibility.SightingAnswer
import app.rocketjunkie.visibility.SightingStore
import app.rocketjunkie.visibility.SunPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: "Did you see it?" as the user meets it. Home is near the pad, and the fixture's "Recent success"
 * (Launch 9, 06:00Z, dark) is followed and has flown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = SightingsApp::class, qualifiers = "w411dp-h5000dp")
class SightingsInTheAppTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun asksAboutTheFollowedLaunchThatFlewAndTunesTheDistancesFromTheAnswer() {
        // "In flight" lifted off five minutes before the fixture's now, so it is asked about first (#20).
        waitFor("Did you see In flight?")
        composeRule.onNodeWithText("Skip").performClick()
        waitFor("Did you see Recent success?")
        val requestsBefore = SightingsApp.source.etagsSent.size

        composeRule.onNodeWithText("Saw it").performClick()

        composeRule.onAllNodesWithText("Did you see", substring = true).assertCountEquals(0)
        val answers = SightingsApp.sightings.sightings.value
        assertEquals(listOf(Sighting("8", SightingAnswer.Skipped), Sighting("9", SightingAnswer.Saw)), answers.map { it.copy(context = null) })
        // Each answer keeps what the estimate had (#20 part 3): Home is a few km from the pad, at night, sky cover not known.
        val context = answers.last().context!!
        assertTrue("distance ${context.distanceKm} km", context.distanceKm in 1..50)
        assertEquals(SunPosition.Night, context.sun)
        assertTrue(context.sunElevationDegrees < -18)
        assertNull(context.skyCoverPercent)
        assertEquals(0, context.tunedPercent)
        assertEquals(5, SightingsApp.sightings.config.value.tunedPercent)
        // The answer stays on the phone: no request went out for it.
        assertEquals(requestsBefore, SightingsApp.source.etagsSent.size)
    }

    @Test
    fun aLaunchAnsweredBeforeIsNotAskedAboutAgain() {
        SightingsApp.sightings.answer("8", SightingAnswer.Skipped)
        SightingsApp.sightings.answer("9", SightingAnswer.DidNot)

        waitFor("Hour precision, Go")

        composeRule.onAllNodesWithText("Did you see", substring = true).assertCountEquals(0)
    }
}

/** [FixtureApp] with Home near the pad and one flown Launch followed; the answers are kept in memory. */
class SightingsApp : FixtureApp() {
    companion object {
        val sightings = SightingStore(InMemorySightingPersistence())
        lateinit var source: FakeSource
    }

    override fun onCreate() {
        super.onCreate()
        homeStore.setHome(GeoPoint(28.4, -80.6))
        sightings.reset()
        source = FakeSource(fresh("launches-synthetic.json"))
    }

    override fun launchListEnvironment() = LaunchListEnvironment(
        source = source,
        cache = MemoryCache(),
        settings = { LaunchListSettings() },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(5_000),
        follows = FollowStore(InMemoryFollowPersistence()).also { it.follow("9") },
        visibility = LocalVisibility(home = homeStore.updates, sightings = sightings),
    )
}
