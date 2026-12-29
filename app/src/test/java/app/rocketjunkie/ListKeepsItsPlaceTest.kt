package app.rocketjunkie

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import app.rocketjunkie.launchlist.LaunchListTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Events the list shows in these tests: one with a Stream, one Press event. SYNTHETIC, in the shape of docs/api.md's example. */
class FixtureAppWithEvents : FixtureApp() {
    override val eventsBody = """{"dataAsOf":"2026-12-14T12:00:00.000Z","events":[
      {"id":"e1","name":"Cygnus Berthing","type":{"name":"Docking"},"group":"always","date":"2026-12-14T20:00:00Z","datePrecision":"Minute",
       "dateTbd":false,"timeTbd":false,"durationSeconds":3600,"location":"ISS","webcastLive":false,"launchIds":[],
       "streams":[{"url":"https://www.youtube.com/watch?v=aaaaaaaaaaa","hidden":false,"live":false,"publisher":"NASA","playbackKind":"youtube"}]},
      {"id":"p1","name":"Crew Briefing","type":{"name":"Press Event"},"group":"press","date":"2026-12-14T22:00:00Z","datePrecision":"Minute",
       "dateTbd":false,"timeTbd":false,"durationSeconds":3600,"location":"JSC","webcastLive":false,"launchIds":[],"streams":[]}
    ]}"""
}

/**
 * Seam: Back from a card returns to the list as it was (#157): the chips (Followed, Launches, Events, Press events) and the place in the list
 * are kept through opening a Launch or an Event and through Settings, and a new session starts clean.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = FixtureAppWithEvents::class, qualifiers = "w411dp-h5000dp")
class ListKeepsItsPlaceTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun shown(vararg names: String) = names.forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }
    private fun absent(vararg names: String) = names.forEach { composeRule.onAllNodesWithText(it).assertCountEquals(0) }

    /** How many chips are on: each selected chip draws a tick. */
    private fun chipsOn(count: Int) = composeRule.onAllNodesWithText("✓").assertCountEquals(count)

    private fun openLaunchAndGoBack() {
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").performClick()
        waitFor("A synthetic batch of test satellites.")
        composeRule.onNodeWithText("Back").performClick()
    }

    /** [tag] is the Event's row, or its spotlight card when it is the next item (#156). */
    private fun openEventAndGoBack(tag: String) {
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.onNodeWithText("Back").performClick()
    }

    @Test
    fun theFollowedChipSurvivesOpeningALaunchAndBack() {
        waitFor("Cygnus Berthing")
        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()
        composeRule.onNodeWithText("Followed").performClick()
        absent("Hour precision, On hold")

        openLaunchAndGoBack()

        chipsOn(1)
        shown("Hour precision, Go")
        absent("Hour precision, On hold")
    }

    @Test
    fun theLaunchesChipSurvivesOpeningALaunchAndBack() {
        waitFor("Cygnus Berthing")
        composeRule.onNodeWithText("Launches").performClick()
        absent("Cygnus Berthing")

        openLaunchAndGoBack()

        chipsOn(1)
        shown("Hour precision, Go")
        absent("Cygnus Berthing")
    }

    private fun selectEventsOnly(tickPress: Boolean = false) {
        composeRule.onNodeWithTag(LaunchListTags.EVENTS_CHIP).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(
            androidx.compose.ui.test.isSelectable().and(hasText("Events only")),
        ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        if (tickPress) {
            composeRule.onNodeWithText("Press events").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Done").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    @Test
    fun theEventsChipSurvivesOpeningAnEventAndBack() {
        waitFor("Cygnus Berthing")
        selectEventsOnly()
        absent("Hour precision, Go")

        // With Events only on, Cygnus Berthing is the next item: the spotlight card.
        openEventAndGoBack(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "e1")

        chipsOn(1)
        shown("Cygnus Berthing", "Events only")
        absent("Hour precision, Go", "Event types")
    }

    @Test
    fun theEventTypesChoiceSurvivesOpeningAPressEventAndBack() {
        waitFor("Cygnus Berthing")
        absent("Crew Briefing")
        selectEventsOnly(tickPress = true)
        shown("Crew Briefing")

        openEventAndGoBack(LaunchListTags.EVENT_ROW_PREFIX + "p1")

        chipsOn(1)
        shown("Crew Briefing", "Cygnus Berthing", "Events only")
        absent("Hour precision, Go")
    }

    @Test
    fun theChipsSurviveARoundTripThroughSettings() {
        waitFor("Cygnus Berthing")
        selectEventsOnly()

        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("About and legal").assertExists()
        composeRule.onNodeWithText("Back").performClick()

        chipsOn(1)
        shown("Cygnus Berthing", "Events only")
        absent("Hour precision, Go")
    }

    @Test
    fun aNewSessionStartsWithNoChipsOn() {
        waitFor("Cygnus Berthing")
        selectEventsOnly()
        chipsOn(1)

        // The app really closed and opened again: a new screen with nothing saved.
        composeRule.activityRule.scenario.close()
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Cygnus Berthing")
            chipsOn(0)
            shown("Hour precision, Go")
        }
    }
}

/** The same on a phone-sized screen, where the list scrolls: the place in it is kept too. */
@RunWith(RobolectricTestRunner::class)
@Config(application = FixtureApp::class, qualifiers = "w411dp-h700dp")
class ListKeepsItsScrollTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun backFromACardFurtherDownTheListShowsThatPlaceNotTheTop() {
        // The in-flight Launch is the spotlight, at the top: the list has loaded when it is there.
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("In flight", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        // The last row of the fixture list, in Date TBD, is below the first screen.
        val row = hasTestTag(LaunchListTags.ROW_PREFIX + "6")
        composeRule.onNode(hasScrollAction()).performScrollToNode(row)
        composeRule.onNode(row).assertIsDisplayed()

        composeRule.onNode(row).performClick()
        composeRule.onNodeWithText("Back").performClick()

        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "6").assertIsDisplayed()
    }
}
