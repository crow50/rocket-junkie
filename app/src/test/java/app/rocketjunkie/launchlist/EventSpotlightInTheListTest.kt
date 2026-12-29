package app.rocketjunkie.launchlist

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.ApiEventStream
import app.rocketjunkie.events.EventGroup
import app.rocketjunkie.events.eventFollowKey
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: the spotlight card with Events (#156): the next item with no filter, the next item the filter shows with one, an Event in the card
 * is not listed again, and a tap on it opens the Event. Launch fixture ids: 8 is in flight, 16 is at 12:30 (NOW is 12:00), 1 at 15:00, 12
 * on the 16th, 3 on the 20th. The Events are SYNTHETIC. Only a spotlight card has the "Follow" word beside its star.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class EventSpotlightInTheListTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val eventsTapped = mutableListOf<String>()

    private fun inHours(h: Long): Instant = NOW.plus(Duration.ofHours(h))

    private fun event(
        id: String,
        name: String,
        date: Instant,
        group: EventGroup = EventGroup.ALWAYS,
        type: String = "Docking",
        withStream: Boolean = false,
        duration: Duration = Duration.ofHours(1),
    ) = ApiEvent(
        id, name, type, group, date, "Minute", false, false, duration, "ISS", false, emptyList(),
        if (withStream) listOf(ApiEventStream("s$id", "https://www.youtube.com/watch?v=$id$id$id$id$id$id$id$id$id$id$id".take(43), false, false, "NASA", "youtube")) else emptyList(),
    )

    private fun show(launchIds: Set<String>, events: List<ApiEvent>, followed: Set<String> = emptySet(), kinds: Set<app.rocketjunkie.events.EventKind> = app.rocketjunkie.events.EventKind.DEFAULT) = composeRule.setContent {
        val parsed = parsedFixture()
        LaunchListScreen(
            state = LaunchListState.Loaded(parsed.launches.filter { it.id in launchIds }, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
            refreshing = false,
            moment = Moment(NOW, elapsedMillis = 5_000),
            settings = LaunchListSettings(),
            onRefresh = {},
            onOpen = {},
            followed = followed,
            events = events,
            onOpenEvent = { eventsTapped += it.id },
            eventKinds = kinds,
        )
    }

    private fun spotlightCards() = composeRule.onAllNodesWithText("Follow", substring = false).fetchSemanticsNodes().size +
        composeRule.onAllNodesWithText("Following", substring = false).fetchSemanticsNodes().size

    private fun eventSpotlight(id: String) = composeRule.onAllNodesWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + id)

    private fun assertEventSpotlight(id: String) {
        eventSpotlight(id).assertCountEquals(1)
        assertEquals(1, spotlightCards())
    }

    private fun assertLaunchSpotlight() {
        // One spotlight card, and it is not an Event's.
        assertEquals(1, spotlightCards())
        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "A", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "B", useUnmergedTree = true).assertCountEquals(0)
    }

    private val soon = event("A", "Soon Docking", NOW.plus(Duration.ofMinutes(20)), withStream = true)
    private val later = event("B", "Later Docking", inHours(40))

    @Test
    fun withNoFilterAnEventSoonerThanEveryLaunchIsTheSpotlightDrawnLikeTheLaunchCard() {
        show(setOf("1", "12"), listOf(soon, later))

        assertEventSpotlight("A")
        // Type, name, a countdown, the Stream marker and the star with its word.
        composeRule.onNodeWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "A").assertIsDisplayed()
        composeRule.onNodeWithText("Soon Docking").assertIsDisplayed()
        composeRule.onNode(hasTestTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "A") and hasText("Docking")).assertIsDisplayed()
        composeRule.onNodeWithText("Open page to watch").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Follow Soon Docking").assertIsDisplayed()
        composeRule.onNodeWithText("Follow").assertIsDisplayed()
    }

    @Test
    fun withNoFilterALaunchSoonerThanEveryEventIsTheSpotlight() {
        show(setOf("16", "1"), listOf(event("A", "Far Docking", inHours(20)), later))

        assertLaunchSpotlight()
        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "A").assertCountEquals(0)
    }

    @Test
    fun anEventThatIsUnderwaySaysSoInTheCardAndTakesIt() {
        val live = event("A", "Spacewalk Now", NOW.minus(Duration.ofMinutes(30)), duration = Duration.ofHours(6), type = "EVA")
        show(setOf("16", "1"), listOf(live, later))

        assertEventSpotlight("A")
        composeRule.onNodeWithText("Underway now").assertIsDisplayed()
        composeRule.onNodeWithText("Spacewalk").assertIsDisplayed()
    }

    // #201: US EVA-103 was in the Live now strip and again as the spotlight card.
    private fun liveSpacewalk(id: String = "A") = event(id, "Spacewalk Live", NOW.minus(Duration.ofMinutes(30)), duration = Duration.ofHours(6), type = "EVA")
        .copy(webcastLive = true, streams = listOf(ApiEventStream("s$id", "https://www.youtube.com/watch?v=aaaaaaaaaaa", false, true, "NASA", "youtube")))

    @Test
    fun aLiveEventInTheStripIsNotAlsoTheSpotlightSoTheCardIsWhatComesNext() {
        show(setOf("1"), listOf(liveSpacewalk(), later))

        // The strip has it; the spotlight is the next thing, the Launch, and the Event keeps its own row.
        assertEquals(true, composeRule.onAllNodesWithText("Live now").fetchSemanticsNodes().isNotEmpty())
        assertLaunchSpotlight()
        eventSpotlight("A").assertCountEquals(0)
        composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "A").assertIsDisplayed()
    }

    @Test
    fun anEventUnderwayWithNoLiveStreamKeepsTheSpotlight() {
        val noStream = liveSpacewalk().copy(webcastLive = false, streams = emptyList())
        show(setOf("1"), listOf(noStream, later))

        assertEventSpotlight("A")
    }

    @Test
    fun theEventInTheSpotlightIsNotListedAgainBelow() {
        show(setOf("1"), listOf(soon, later))

        assertEventSpotlight("A")
        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_ROW_PREFIX + "A").assertCountEquals(0)
        composeRule.onAllNodesWithText("Soon Docking").assertCountEquals(1)
        // The next Event, and the Launch, are rows as before.
        composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "B").assertIsDisplayed()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").assertIsDisplayed()
    }

    @Test
    fun tappingTheEventCardOpensTheEvent() {
        show(setOf("1"), listOf(soon, later))

        composeRule.onNodeWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "A").performClick()

        assertEquals(listOf("A"), eventsTapped)
    }

    @Test
    fun theStarOnTheEventCardFollowsUnderTheEventsKey() {
        val asked = mutableListOf<Pair<String, Boolean>>()
        composeRule.setContent {
            val parsed = parsedFixture()
            LaunchListScreen(
                state = LaunchListState.Loaded(parsed.launches.filter { it.id == "1" }, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
                refreshing = false, moment = Moment(NOW, elapsedMillis = 5_000), settings = LaunchListSettings(), onRefresh = {}, onOpen = {},
                onFollow = { key, on -> asked += key to on },
                events = listOf(soon), onOpenEvent = { eventsTapped += it.id },
            )
        }

        composeRule.onNodeWithContentDescription("Follow Soon Docking").performClick()

        assertEquals(listOf(eventFollowKey("A") to true), asked)
        assertEquals(emptyList<String>(), eventsTapped)
    }

    // One test per filter: the spotlight is the next item that filter shows.

    @Test
    fun theLaunchesChipSpotlightsTheNextLaunchNotTheSoonerEvent() {
        show(setOf("1", "12"), listOf(soon, later))
        assertEventSpotlight("A")

        composeRule.onNodeWithText("Launches").performClick()

        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "A").assertCountEquals(0)
        assertEquals(1, spotlightCards())
    }

    private fun selectEventsOnly() {
        composeRule.onNodeWithTag(LaunchListTags.EVENTS_CHIP).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(
            androidx.compose.ui.test.isSelectable().and(androidx.compose.ui.test.hasText("Events only")),
        ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Done").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    @Test
    fun theEventsChipSpotlightsTheNextEventNotTheSoonerLaunch() {
        show(setOf("16", "1"), listOf(event("A", "Far Docking", inHours(20)), later))
        assertLaunchSpotlight()

        selectEventsOnly()

        assertEventSpotlight("A")
    }

    @Test
    fun theEventsChipWithNothingToShowHasNoSpotlight() {
        // The only Event is a Press event, and press events are not ticked in the Events sheet.
        val press = event("P", "Crew Briefing", NOW.plus(Duration.ofMinutes(10)), group = EventGroup.PRESS, type = "Press Event")
        show(setOf("1", "12"), listOf(press), kinds = app.rocketjunkie.events.EventKind.entries.toSet() - app.rocketjunkie.events.EventKind.PRESS)

        selectEventsOnly()

        assertEquals(0, spotlightCards())
        composeRule.onNodeWithText("No upcoming launches").assertIsDisplayed()
    }

    @Test
    fun pressEventsTakeTheSpotlightOnlyWhileTheirKindIsTicked() {
        val press = event("P", "Crew Briefing", NOW.plus(Duration.ofMinutes(10)), group = EventGroup.PRESS, type = "Press Event", withStream = true)
        show(setOf("1"), listOf(press, later), kinds = app.rocketjunkie.events.EventKind.entries.toSet())
        selectEventsOnly()
        // With press events ticked, the soonest Event has the card, the briefing.
        assertEventSpotlight("P")
    }

    @Test
    fun withPressEventsUntickedAsTheyStartTheNextEventHasTheCard() {
        val press = event("P", "Crew Briefing", NOW.plus(Duration.ofMinutes(10)), group = EventGroup.PRESS, type = "Press Event", withStream = true)
        show(setOf("1"), listOf(press, later))
        selectEventsOnly()
        assertEventSpotlight("B")
    }

    @Test
    fun followedSpotlightsTheNextFollowedItemOfEitherKind() {
        // Followed: Launch 12 (the 16th, 02:00) and Event B (40 hours out). Event A is sooner but not followed.
        show(setOf("1", "12"), listOf(soon, later), followed = setOf("12", eventFollowKey("B")))
        composeRule.onNodeWithText("Followed").performClick()
        assertLaunchSpotlight()
        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_SPOTLIGHT_PREFIX + "B").assertCountEquals(0)
    }

    @Test
    fun followedSpotlightsAnEventWhenItIsTheNextFollowedItem() {
        show(setOf("1", "12"), listOf(soon, later), followed = setOf("12", eventFollowKey("A")))
        composeRule.onNodeWithText("Followed").performClick()
        assertEventSpotlight("A")
    }

    @Test
    fun followedWithOnlyAnEventFollowedSpotlightsThatEvent() {
        show(setOf("1", "12"), listOf(soon, later), followed = setOf(eventFollowKey("B")))
        composeRule.onNodeWithText("Followed").performClick()
        assertEventSpotlight("B")
    }

    @Test
    fun followedWithNothingFollowedHasNoSpotlight() {
        show(setOf("1", "12"), listOf(soon, later))
        composeRule.onNodeWithText("Followed").performClick()
        assertEquals(0, spotlightCards())
        composeRule.onNodeWithText("You are not following any launches yet").assertIsDisplayed()
    }

    @Test
    fun followedCombinedWithEventsOnlyIsOnlyFollowedEvents() {
        show(setOf("16", "1"), listOf(soon, later), followed = setOf("16", eventFollowKey("B")))
        composeRule.onNodeWithText("Followed").performClick()
        selectEventsOnly()
        assertEventSpotlight("B")
    }
}
