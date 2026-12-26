package app.rocketjunkie.launchpage

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import java.util.TimeZone
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: the planned timeline on the Launch page (#107), as the API gives it (docs/api.md, Timeline) and as the user sees it. The fixture is the
 * normal Launch (Hour precision, 15:00 UTC) with the 38 steps of the real Starship Flight 16 capture; the other cases are edits of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class TimelineTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val phoneZone = TimeZone.getDefault()

    @Before
    fun useUtc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(phoneZone)

    private fun body(edit: JSONObject.() -> Unit = {}): String = JSONObject(fixture("launch-detail-timeline.json")).also { it.edit() }.toString()

    private fun launchOf(root: JSONObject) = root.getJSONObject("launch")

    private fun state(json: String): LaunchPageState.Loaded {
        val response = LaunchDetailJson.parse(json, NOW)
        return LaunchPageState.Loaded(
            detail = response.detail,
            freshness = DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW),
            offline = false,
            refreshFailed = false,
            previous = null,
            next = null,
        )
    }

    private fun show(json: String = body()) = composeRule.setContent {
        CompositionLocalProvider(LocalUriHandler provides object : UriHandler { override fun openUri(uri: String) = Unit }) {
            LaunchPageScreen(
                state = state(json), moment = Moment(NOW, elapsedMillis = 5_000), settings = LaunchListSettings(),
                onBack = {}, onRetry = {}, onOpenLaunch = {},
            )
        }
    }

    private fun texts() = composeRule.allTexts().map { it.replace(' ', ' ') }
    private fun shown(vararg t: String) = texts().let { all -> t.forEach { assertTrue("\"$it\" not in $all", it in all) } }
    private fun absent(vararg t: String) = texts().let { all -> t.forEach { assertTrue("\"$it\" in $all", it !in all) } }

    // Reading the API.

    @Test
    fun theStepsAreReadInTheApisOrderWithTheirProvenance() {
        val timeline = LaunchDetailJson.parse(body(), NOW).detail.timeline!!
        assertEquals(38, timeline.steps.size)
        assertEquals(TimelineStep(-3_000, "GO for Prop Load", "Launch director verifies go for propellant load"), timeline.steps.first())
        assertEquals(81_129L, timeline.steps.last().offsetSeconds)
        assertEquals(ProvenanceClass.ASSERTED, timeline.provenance.type)
        assertEquals("Launch Library 2", timeline.provenance.agentName)
    }

    @Test
    fun noTimelineMeansNull_andAnEmptyListMeansNoSteps_andASourcelessOneIsNotShown() {
        assertNull(LaunchDetailJson.parse(body { launchOf(this).remove("timeline") }, NOW).detail.timeline)
        assertNull(LaunchDetailJson.parse(body { launchOf(this).put("timeline", JSONObject.NULL) }, NOW).detail.timeline)
        assertEquals(emptyList<TimelineStep>(), LaunchDetailJson.parse(body { launchOf(this).getJSONObject("timeline").put("steps", org.json.JSONArray()) }, NOW).detail.timeline!!.steps)
        assertNull(LaunchDetailJson.parse(body { launchOf(this).getJSONObject("timeline").remove("provenance") }, NOW).detail.timeline)
    }

    @Test
    fun aStepWithoutAWholeOffsetOrANameIsLeftOut() {
        val json = body {
            val steps = launchOf(this).getJSONObject("timeline").getJSONArray("steps")
            steps.put(JSONObject().put("offsetSeconds", "soon").put("name", "Bad"))
            steps.put(JSONObject().put("offsetSeconds", 5))
        }
        assertEquals(38, LaunchDetailJson.parse(json, NOW).detail.timeline!!.steps.size)
    }

    // The words of an offset, and which steps come first.

    @Test
    fun anOffsetIsSaidInItsLargestUnits() {
        assertEquals("T-7m", TimelineView.offsetLabel(-420))
        assertEquals("T+8m24s", TimelineView.offsetLabel(504))
        assertEquals("T-50m", TimelineView.offsetLabel(-3_000))
        assertEquals("T+1h6m7s", TimelineView.offsetLabel(3_967))
        assertEquals("T+1h", TimelineView.offsetLabel(3_600))
        assertEquals("T+1h0m5s", TimelineView.offsetLabel(3_605))
        assertEquals("T-7s", TimelineView.offsetLabel(-7))
        assertEquals("T+22h32m9s", TimelineView.offsetLabel(81_129))
        assertEquals("T+0", TimelineView.offsetLabel(0))
    }

    @Test
    fun theFirstViewIsTMinusAnHourThroughTPlusFifteenMinutes() {
        fun at(s: Long) = TimelineStep(s, "s$s", null)
        val steps = listOf(-3_601L, -3_600L, 0L, 900L, 901L).map(::at)
        assertEquals(listOf(-3_600L, 0L, 900L), TimelineView.firstView(steps).map { it.offsetSeconds })
        assertEquals(steps, TimelineView.shown(steps, expanded = true))
        assertTrue(TimelineView.hasMore(steps))
        // Nothing in the first view: all of it is shown, with nothing to fold.
        val late = listOf(2_000L, 3_000L).map(::at)
        assertEquals(late, TimelineView.shown(late, expanded = false))
        assertFalse(TimelineView.hasMore(late))
        assertFalse(TimelineView.hasMore(listOf(0L, 10L).map(::at)))
    }

    // On the page.

    @Test
    fun theSectionSaysItIsPlannedAndShowsOffsetsWithClockTimesInThePhonesZone() {
        show()

        shown("Timeline", "Planned: the steps Launch Library 2 lists for this launch, from liftoff. A plan, not a report of what happened.")
        // 15:00 UTC minus 50 minutes.
        shown("T-50m", "GO for Prop Load", "2:10 PM UTC")
        shown("T+0")
    }

    @Test
    fun theFirstViewIsShownAndTheRestIsBehindShowAllWithTheCount() {
        show()

        composeRule.onAllNodesWithText("Show all 38 steps").assertCountEquals(1)
        absent("T+22h32m9s", "Starship Catch")

        composeRule.onNodeWithTag(TimelineTags.SHOW_ALL).performScrollTo().performClick()
        // The last step is on the next day, so it carries its date.
        shown("T+22h32m9s", "Starship Catch", "Show fewer steps")
        assertTrue(texts().any { it.contains("Dec 15, 2026") && it.contains("1:32 PM") })

        composeRule.onNodeWithTag(TimelineTags.SHOW_ALL).performScrollTo().performClick()
        absent("Starship Catch")
        shown("Show all 38 steps")
    }

    @Test
    fun aTimeTbdLaunchShowsOffsetsOnly() {
        show(body { launchOf(this).put("timeTbd", true).put("targetTimePrecision", "Day") })

        shown("T-50m", "GO for Prop Load")
        // No step has a clock time: neither the first (2:10 PM) nor the one at T+0 (3:00 PM) is said beside its offset.
        absent("2:10 PM UTC", "3:00 PM UTC")
    }

    @Test
    fun aDateTbdLaunchShowsOffsetsOnly() {
        show(body { launchOf(this).put("dateTbd", true).put("timeTbd", true).put("targetTimePrecision", "Month") })

        shown("T-50m")
        absent("2:10 PM UTC", "3:00 PM UTC")
    }

    @Test
    fun aMovedTargetTimeMovesTheClockTimes() {
        // Delayed by an hour and a half: the same step, T-50m, is now at 3:40 PM.
        show(body { launchOf(this).put("targetTime", "2026-12-14T16:30:00Z") })

        shown("T-50m", "3:40 PM UTC")
        absent("2:10 PM UTC")
    }

    @Test
    fun noSectionWhenThereIsNoTimelineOrAnEmptyOne() {
        show(body { launchOf(this).remove("timeline") })
        absent("Timeline", "T-50m")
        composeRule.onAllNodesWithTag(TimelineTags.SECTION).assertCountEquals(0)
    }

    @Test
    fun noSectionForAnEmptyList() {
        show(body { launchOf(this).getJSONObject("timeline").put("steps", org.json.JSONArray()) })
        absent("Timeline")
        composeRule.onAllNodesWithTag(TimelineTags.SECTION).assertCountEquals(0)
    }

    @Test
    fun everyShownStepHasWhyAmISeeingThisAndItSaysWhereTheListCameFrom() {
        show()

        // 21 steps in the first view, each with its own control (the whole page has others for the Streams and the rest).
        val controls = composeRule.onAllNodesWithContentDescription("Where this came from: Timeline")
        controls.assertCountEquals(21)

        controls[0].performScrollTo().performClick()
        shown("Listed by Launch Library 2", "It's the steps they list as planned for this launch, measured from liftoff. A plan, not a report of what happened.")
    }

    @Test
    fun aStepsOwnWordsAreShownAsTheyAre() {
        // A name never seen before is passed through.
        show(body { launchOf(this).getJSONObject("timeline").getJSONArray("steps").put(0, JSONObject().put("offsetSeconds", -60).put("name", "Brand New Step")) })
        shown("Brand New Step", "T-1m")
    }
}
