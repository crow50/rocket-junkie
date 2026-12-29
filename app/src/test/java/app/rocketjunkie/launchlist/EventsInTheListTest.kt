package app.rocketjunkie.launchlist

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.ApiEventStream
import app.rocketjunkie.events.EventGroup
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: the Launches and Events chips, Event rows and what a tap does (#28), with fixtures and no backend. The
 * Launch fixture is the main synthetic list; the Events are SYNTHETIC, in the shape of the real captures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class EventsInTheListTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val opened = mutableListOf<String>()
    private val launchesOpened = mutableListOf<String>()
    private val eventsTapped = mutableListOf<String>()

    private fun event(
        id: String,
        name: String,
        type: String? = "Docking",
        group: EventGroup = EventGroup.ALWAYS,
        date: Instant? = NOW.plus(Duration.ofHours(30)),
        dateTbd: Boolean = false,
        duration: Duration? = Duration.ofHours(1),
        live: Boolean = false,
        launches: List<String> = emptyList(),
        withStream: Boolean = false,
    ) = ApiEvent(
        id, name, type, group, date, if (dateTbd) "Month" else "Minute", dateTbd, false, duration, "ISS", live, launches,
        if (withStream) listOf(ApiEventStream("s$id", "https://www.youtube.com/watch?v=$id$id$id$id$id$id$id$id$id$id$id".take(43), false, live, "NASA", "youtube")) else emptyList(),
    )

    private val events = listOf(
        event("1", "Cygnus Berthing", type = "Spacecraft Berthing", withStream = true),
        event("2", "Spacewalk One", type = "EVA", date = NOW.plus(Duration.ofHours(50)), launches = listOf("9")),
        event("3", "Plain Docking", date = NOW.plus(Duration.ofHours(60))),
        event("4", "Lunar Flyby", type = "Flyby", group = EventGroup.WITH_STREAM, date = NOW.plus(Duration.ofHours(70))),
        event("5", "Streamed Flyby", type = "Flyby", group = EventGroup.WITH_STREAM, date = NOW.plus(Duration.ofHours(80)), withStream = true),
        event("6", "Crew Briefing", type = "Press Event", group = EventGroup.PRESS, date = NOW.plus(Duration.ofHours(90)), withStream = true),
        event("7", "Month Docking", dateTbd = true, date = Instant.parse("2027-01-31T00:00:00Z")),
        event("8", "Landing Today", type = "Spacecraft Landing", date = NOW.minus(Duration.ofHours(6)), withStream = true),
        event("9", "Live Relocation", type = "Spacecraft Relocation", date = NOW.minus(Duration.ofMinutes(10)), live = true, withStream = true, launches = listOf("2")),
    )

    private fun show(list: List<ApiEvent> = events, followed: Set<String> = emptySet()) = composeRule.setContent {
        val uris = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        CompositionLocalProvider(LocalUriHandler provides uris) {
            val parsed = parsedFixture()
            var kinds by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(app.rocketjunkie.events.EventKind.DEFAULT) }
            LaunchListScreen(
                state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
                refreshing = false,
                moment = Moment(NOW, elapsedMillis = 5_000),
                settings = LaunchListSettings(),
                onRefresh = {},
                onOpen = { launchesOpened += it },
                followed = followed,
                events = list,
                onOpenEvent = { event -> eventsTapped += event.id },
                eventKinds = kinds,
                onEventKinds = { kinds = it },
            )
        }
    }

    private fun shown(vararg names: String) = names.forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }
    private fun absent(vararg names: String) = names.forEach { composeRule.onAllNodesWithText(it).assertCountEquals(0) }

    @Test
    fun theDefaultViewMixesLaunchesAndTheEventsThatQualifyAndLeavesOutPressAndStreamlessFlybys() {
        show()

        shown("Hour precision, Go", "Cygnus Berthing", "Spacewalk One", "Plain Docking", "Streamed Flyby", "Landing Today", "Month Docking")
        // The live one is in the strip as well as in its row.
        composeRule.onAllNodesWithText("Live Relocation").assertCountEquals(2)
        absent("Lunar Flyby", "Crew Briefing")
    }

    private fun openEventsSheet() {
        composeRule.onNodeWithTag(LaunchListTags.EVENTS_CHIP).performClick()
        composeRule.waitForIdle()
    }

    /** A sheet's rows are pressed by their action: a touch may land while it is still sliding in. */
    private fun pressInTheSheet(label: String) {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(label).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    /** Selects the "Events only" segment inside the Events sheet (filtering by selectable so it never collides with the chip label). */
    private fun pressScopeInTheSheet(label: String) {
        composeRule.waitForIdle()
        composeRule.onNode(
            androidx.compose.ui.test.isSelectable().and(androidx.compose.ui.test.hasText(label)),
        ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    @Test
    fun theLaunchesChipShowsOnlyLaunchesAndTheEventsSheetSwitchesBetweenWithLaunchesAndEventsOnly() {
        show()

        composeRule.onNodeWithText("Launches").performClick()
        shown("Hour precision, Go")
        absent("Cygnus Berthing", "Spacewalk One")

        // Switching to Events only from the sheet clears Launches automatically.
        openEventsSheet()
        pressScopeInTheSheet("Events only")
        pressInTheSheet("Done")
        shown("Cygnus Berthing", "Spacewalk One")
        absent("Hour precision, Go")
        composeRule.onNodeWithTag(LaunchListTags.EVENTS_CHIP).assertIsDisplayed()
        composeRule.onAllNodesWithText("Events only").assertCountEquals(1)

        // Tapping Launches while Events only is on switches directly to Launches only.
        composeRule.onNodeWithText("Launches").performClick()
        shown("Hour precision, Go")
        absent("Cygnus Berthing", "Spacewalk One")
        composeRule.onAllNodesWithText("Events").assertCountEquals(1)

        // Choosing With launches in the sheet restores both Launches and Events.
        openEventsSheet()
        pressScopeInTheSheet("With launches")
        pressInTheSheet("Done")
        shown("Hour precision, Go", "Cygnus Berthing", "Spacewalk One")
    }

    // #200: Unified Events chip opens a sheet with scope ("With launches" / "Events only") and a checkbox per kind the data has.
    @Test
    fun theEventsChipOpensASheetWithScopeAndOneCheckboxPerKindTheDataHasAndPressEventsOffToStart() {
        show()
        // A first view has no separate "Event types" chip and is not ticked until the person filters.
        absent("✓", "Event types")
        openEventsSheet()

        shown("With launches", "Events only", "Event types", "All", "Spacewalks", "Dockings", "Landings", "Press events", "Other")
        // No test events in this data, so there is no Tests row; defaults match, so no Reset button yet.
        absent("Tests", "Reset")
        composeRule.onNodeWithText("Spacewalks").assertIsOn()
        composeRule.onNodeWithText("Press events").assertIsOff()
    }

    @Test
    fun tickingPressEventsBringsThemInAndUntickingAKindHidesItsEventsWhileTheChipSaysHowManyAreOn() {
        show()
        absent("Crew Briefing")
        openEventsSheet()
        pressInTheSheet("Press events")

        shown("Crew Briefing", "Cygnus Berthing", "Spacewalk One", "Reset")

        pressInTheSheet("Dockings")
        absent("Cygnus Berthing", "Plain Docking")
        shown("Spacewalk One", "Crew Briefing")
        composeRule.onAllNodesWithText("Events (4 of 5)").assertCountEquals(1)

        // Switching to Events only updates the chip label with both the scope and the type count.
        pressScopeInTheSheet("Events only")
        composeRule.onAllNodesWithText("Events only (4 of 5)").assertCountEquals(1)
        absent("Hour precision, Go")

        // Reset puts types back to default (Press off, Dockings back on) while keeping Events only.
        pressInTheSheet("Reset")
        absent("Crew Briefing", "Reset")
        shown("Cygnus Berthing", "Plain Docking")
        pressInTheSheet("Done")
        composeRule.onAllNodesWithText("Events only").assertCountEquals(1)

        // All turns on every present kind, including Press events.
        openEventsSheet()
        pressInTheSheet("All")
        shown("Crew Briefing", "Cygnus Berthing", "Plain Docking")
    }

    @Test
    fun theLastKindThatIsOnCannotBeTurnedOff() {
        show()
        openEventsSheet()
        for (kind in listOf("Spacewalks", "Dockings", "Landings")) pressInTheSheet(kind)

        // Only Other is left on, and it is disabled so the list is never emptied.
        composeRule.onNodeWithText("Other").assertIsNotEnabled()
        shown("Streamed Flyby")
    }

    @Test
    fun theFollowedChipLeavesEventsOutAndShowsFollowedLaunches() {
        show(followed = setOf("1"))

        composeRule.onNodeWithText("Followed").performClick()

        absent("Cygnus Berthing", "Spacewalk One")
        shown("Hour precision, Go")
    }

    @Test
    fun withNoEventsThereAreNoEventChipsAndTheListIsAsBefore() {
        show(list = emptyList())

        absent("Events", "Launches", "Event types")
        composeRule.onAllNodesWithTag(LaunchListTags.EVENTS_CHIP).assertCountEquals(0)
        shown("Followed", "Hour precision, Go")
    }

    @Test
    fun anEventRowShowsItsTypeTheSpacewalkNameAndWhetherAStreamIsListed() {
        show()

        shown("Spacewalk", "Spacecraft Berthing")
        // "Live now" is on the row and on the strip's item.
        composeRule.onAllNodesWithText("Live now").assertCountEquals(2)
        // Cygnus has a Stream; the plain docking says none is posted yet.
        composeRule.onAllNodesWithText("Open page to watch", substring = true).assertCountEquals(4) // events 1, 5, 8, 9 (no Launch in the fixture has a Stream)
        composeRule.onAllNodesWithText("Stream not yet posted").assertCountEquals(3) // events 2, 3 and the Month docking (7)
    }

    @Test
    fun aMonthEventIsInTheDateTbdGroupAndAnEndedOneInRecent() {
        show()

        // The group headers are there (the fixture's own Launches are in them too), and the Month event sits in Date TBD.
        composeRule.onAllNodesWithText("Date TBD").onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("Recent").onFirst().assertIsDisplayed()
        shown("Month Docking", "Landing Today")
    }

    @Test
    fun anEventWithALiveStreamIsInTheLiveNowStripAndTappingItWatchesThatStreamOnItsPage() {
        val watched = mutableListOf<Pair<String, String>>()
        composeRule.setContent {
            val parsed = parsedFixture()
            LaunchListScreen(
                state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
                refreshing = false, moment = Moment(NOW, elapsedMillis = 5_000), settings = LaunchListSettings(), onRefresh = {}, onOpen = {},
                onWatch = { page, stream -> watched += page to stream }, events = events,
            )
        }

        // Event 9 is live with a Stream; the rest are not live.
        composeRule.onNodeWithTag(LaunchListTags.EVENT_STRIP_PREFIX + "9").assertIsDisplayed()
        composeRule.onNodeWithTag(LaunchListTags.EVENT_STRIP_PREFIX + "9").performClick()

        // The page key keeps an Event apart from a Launch with the same id.
        assertEquals(listOf("event:9" to "s9"), watched)
    }

    @Test
    fun theLaunchesChipTakesLiveEventsOutOfTheStripToo() {
        show()
        composeRule.onNodeWithText("Launches").performClick()
        composeRule.onAllNodesWithTag(LaunchListTags.EVENT_STRIP_PREFIX + "9").assertCountEquals(0)
    }

    @Test
    fun everyEventRowOpensItsPageWhetherOrNotItHasAStream() {
        show()

        for (id in listOf("1", "2", "3")) composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + id).performClick()

        assertEquals(listOf("1", "2", "3"), eventsTapped)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun anEventThatIsAboutALaunchAlsoOffersTheLaunchBesideTheRow() {
        show()

        // Spacewalk One (about Launch 9) and Live Relocation (about Launch 2) each have a "Launch" button.
        composeRule.onAllNodesWithText("Launch").assertCountEquals(2)
        composeRule.onAllNodesWithText("Launch")[0].performClick()
        assertEquals(1, launchesOpened.size)
        assertEquals(emptyList<String>(), eventsTapped)
    }
}
