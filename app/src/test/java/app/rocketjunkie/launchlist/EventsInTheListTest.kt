package app.rocketjunkie.launchlist

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.ApiEventStream
import app.rocketjunkie.events.EventGroup
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        if (withStream) listOf(ApiEventStream("https://www.youtube.com/watch?v=$id$id$id$id$id$id$id$id$id$id$id".take(43), false, live, "NASA", "youtube")) else emptyList(),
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
            LaunchListScreen(
                state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
                refreshing = false,
                moment = Moment(NOW, elapsedMillis = 5_000),
                settings = LaunchListSettings(),
                onRefresh = {},
                onOpen = { launchesOpened += it },
                followed = followed,
                events = list,
                onOpenEvent = { event ->
                    eventsTapped += event.id
                    event.visibleStreams.firstOrNull()?.let { opened += it.url } ?: event.launchIds.firstOrNull()?.let { launchesOpened += it }
                },
            )
        }
    }

    private fun shown(vararg names: String) = names.forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }
    private fun absent(vararg names: String) = names.forEach { composeRule.onAllNodesWithText(it).assertCountEquals(0) }

    @Test
    fun theDefaultViewMixesLaunchesAndTheEventsThatQualifyAndLeavesOutPressAndStreamlessFlybys() {
        show()

        shown("Hour precision, Go", "Cygnus Berthing", "Spacewalk One", "Plain Docking", "Streamed Flyby", "Landing Today", "Live Relocation", "Month Docking")
        absent("Lunar Flyby", "Crew Briefing")
    }

    @Test
    fun theLaunchesChipShowsOnlyLaunchesAndTheEventsChipOnlyEvents() {
        show()

        composeRule.onNodeWithText("Launches").performClick()
        shown("Hour precision, Go")
        absent("Cygnus Berthing", "Spacewalk One")

        composeRule.onNodeWithText("Launches").performClick() // off again
        composeRule.onNodeWithText("Events").performClick()
        shown("Cygnus Berthing", "Spacewalk One")
        absent("Hour precision, Go")
    }

    @Test
    fun thePressEventsSubChipAppearsOnlyWithTheEventsChipAndBringsPressEventsIn() {
        show()
        absent("Press events")

        composeRule.onNodeWithText("Events").performClick()
        composeRule.onNodeWithText("Press events").assertIsDisplayed()
        absent("Crew Briefing")

        composeRule.onNodeWithText("Press events").performClick()
        shown("Crew Briefing")

        // Turning Events off takes the sub-chip, and the press events, away.
        composeRule.onNodeWithText("Events").performClick()
        absent("Press events", "Crew Briefing")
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

        absent("Events", "Launches", "Press events")
        shown("Followed", "Hour precision, Go")
    }

    @Test
    fun anEventRowShowsItsTypeTheSpacewalkNameAndWhetherAStreamIsListed() {
        show()

        shown("Spacewalk", "Spacecraft Berthing", "Live now")
        // Cygnus has a Stream; the plain docking says none is posted yet.
        composeRule.onAllNodesWithText("▶ Stream", substring = true).assertCountEquals(4) // events 1, 5, 8, 9 (no Launch in the fixture has a Stream)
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
    fun tappingAnEventWithAStreamOpensTheStreamAndOneWithOnlyALaunchOpensTheLaunch() {
        show()

        composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "1").performClick()
        composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "2").performClick()

        assertEquals(listOf("1", "2"), eventsTapped)
        assertEquals(1, opened.size)
        assertEquals(listOf("9"), launchesOpened)
    }

    @Test
    fun anEventWithNeitherIsNotTappableAndOneWithBothAlsoOffersItsLaunch() {
        show()

        val plain = composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "3").fetchSemanticsNode()
        assertNull(plain.config.getOrNull(SemanticsActions.OnClick))
        val streamed = composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "1").fetchSemanticsNode()
        assertNotNull(streamed.config.getOrNull(SemanticsActions.OnClick))

        // The live relocation has a Stream and a Launch: "Launch" opens the Launch, apart from the row's own tap.
        composeRule.onNodeWithText("Launch", substring = false).performClick()
        assertEquals(listOf("2"), launchesOpened)
    }
}
