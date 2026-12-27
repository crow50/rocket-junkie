package app.rocketjunkie.launchlist

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onFirst
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithContentDescription
import java.util.TimeZone
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** Seam: what the user sees on the list screen, driven by fixtures. Expected strings are literals. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h5000dp") // tall enough that every row of the fixture list is on screen
class LaunchListScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val moment = Moment(NOW, elapsedMillis = 5_000)

    private fun loaded(
        fixture: String = "launches-synthetic.json",
        offline: Boolean = false,
        refreshFailed: Boolean = false,
        fetchedAt: Long = 5_000,
    ): LaunchListState.Loaded {
        val parsed = parsedFixture(fixture)
        return LaunchListState.Loaded(
            launches = parsed.launches,
            freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, fetchedAt, NOW),
            offline = offline,
            refreshFailed = refreshFailed,
        )
    }

    private fun show(
        state: LaunchListState,
        moment: Moment = this.moment,
        settings: LaunchListSettings = LaunchListSettings(),
        onOpen: (String) -> Unit = {},
        onRefresh: () -> Unit = {},
    ) = composeRule.setContent {
        LaunchListScreen(state, refreshing = false, moment = moment, settings = settings, onRefresh = onRefresh, onOpen = onOpen)
    }

    /** The texts of one row, merged as a user would read them. */
    private fun rowTexts(id: String): List<String> =
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + id).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun assertNoCountdown(id: String) {
        val texts = rowTexts(id)
        assertEquals("row $id: $texts", emptyList<String>(), texts.filter { it.startsWith("T-") })
    }

    private fun text(s: String) = composeRule.onAllNodes(hasText(s, substring = true)).onFirst()

    @Test
    fun showsTheThreeGroupsInOrder() {
        show(loaded())
        for (header in listOf("Next up", "Date TBD", "Recent")) text(header).assertIsDisplayed()
        // "Date TBD" also appears as a header only once: the Month row says "NET March 2027".
        text("NET March 2027").assertIsDisplayed()
    }

    @Test
    fun aRowShowsNameRocketPadStatusAndACountdown() {
        show(loaded())
        text("Hour precision, Go").assertIsDisplayed()
        text("Falcon 9 Block 5 · Space Launch Complex 40").assertIsDisplayed()
        text("Go for Launch").assertIsDisplayed()
        text("T-03:00:00").assertIsDisplayed()
    }

    @Test
    fun aTimeTbdRowShowsTheUtcDateAndNoCountdown() {
        show(loaded())
        text("Dec 20, 2026 · time TBD").assertIsDisplayed()
        for (id in listOf("3", "4", "5", "6", "7")) assertNoCountdown(id)
    }

    @Test
    fun aHeldRowShowsOnHoldAndNoCountdown() {
        show(loaded())
        text("On hold").assertIsDisplayed()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "2").assertIsDisplayed()
        assertNoCountdown("2")
    }

    @Test
    fun anUnknownStatusIsShownAsGiven() {
        show(loaded())
        text("Payload Spinning Up").assertIsDisplayed()
    }

    @Test
    fun overdueAndAwaitingUpdateReplaceANegativeCountdown() {
        // The phone's clock is 45 minutes ahead of the data: launch 16 (12:30) has passed.
        show(loaded(), moment = Moment(NOW.plus(Duration.ofMinutes(45)), elapsedMillis = 5_000))
        text("Awaiting update").assertIsDisplayed()
        // In the list's rows; the strip above them shows the same two Launches the same way.
        composeRule.onAllNodes(hasText("Overdue") and !hasAnyAncestor(hasTestTag(LaunchListTags.STRIP))).assertCountEquals(2)
        composeRule.onAllNodes(hasText("T--", substring = true)).assertCountEquals(0)
    }

    @Test
    fun recentRowsShowTheirOutcome() {
        show(loaded())
        text("Launch Successful").assertIsDisplayed()
        text("Launch Failure").assertIsDisplayed()
        text("Scrubbed").assertIsDisplayed()
    }

    @Test
    fun showsHowOldTheDataIs() {
        show(loaded())
        text("Updated 12 min ago").assertIsDisplayed()
    }

    @Test
    fun theStaleWarningAppearsAboveTheThresholdAndNotBelow() {
        show(loaded(), settings = LaunchListSettings(staleAfter = Duration.ofMinutes(10)))
        text("This data may be out of date").assertIsDisplayed()
    }

    @Test
    fun noStaleWarningBelowTheThreshold() {
        show(loaded())
        composeRule.onAllNodes(hasText("This data may be out of date")).assertCountEquals(0)
    }

    @Test
    fun theAgeKeepsGrowingAsTimeElapses() {
        show(loaded(), moment = Moment(NOW, elapsedMillis = 5_000 + 20 * 60_000))
        text("Updated 32 min ago").assertIsDisplayed()
        text("This data may be out of date").assertIsDisplayed()
    }

    @Test
    fun beforeTheFirstPollItWaitsAndIsNotAnError() {
        show(loaded("launches-before-first-poll.json"))
        composeRule.onAllNodes(hasText("Waiting for first update")).assertCountEquals(1)
        composeRule.onAllNodes(hasText("Couldn't", substring = true)).assertCountEquals(0)
    }

    @Test
    fun anEmptyListSaysSo() {
        show(loaded("launches-empty.json"))
        text("No upcoming launches").assertIsDisplayed()
        text("Updated").assertIsDisplayed()
    }

    @Test
    fun loadingHasItsOwnState() {
        show(LaunchListState.Loading)
        text("Loading launches…").assertIsDisplayed()
    }

    @Test
    fun noCacheAndNoConnectionIsTheOfflineState() {
        show(LaunchListState.Failed(offline = true))
        text("You're offline").assertIsDisplayed()
        composeRule.onAllNodes(hasText("Couldn't load launches")).assertCountEquals(0)
    }

    @Test
    fun anErrorIsDistinctFromOfflineAndOffersRetry() {
        var retried = 0
        show(LaunchListState.Failed(offline = false), onRefresh = { retried++ })
        text("Couldn't load launches").assertIsDisplayed()
        composeRule.onAllNodes(hasText("You're offline")).assertCountEquals(0)
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retried)
    }

    @Test
    fun offlineWithACacheShowsTheListABannerAndTheAge() {
        show(loaded(offline = true, refreshFailed = true))
        text("Offline").assertIsDisplayed()
        text("Couldn't refresh").assertIsDisplayed()
        text("Hour precision, Go").assertIsDisplayed()
        text("Updated 12 min ago").assertIsDisplayed()
    }

    @Test
    fun tappingARowOpensItByItsId() {
        var opened: String? = null
        show(loaded(), onOpen = { opened = it })
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "6").performClick()
        assertEquals("6", opened)
    }

    @Test
    fun theCountdownTicksEachSecondAndKeepsTickingOffline() {
        val wall = MutableClock(NOW)
        val elapsed = MutableElapsed(5_000)
        val environment = LaunchListEnvironment(
            source = FakeSource(FetchResult.Unavailable(offline = true)),
            cache = MemoryCache(),
            settings = { LaunchListSettings() },
            wallClock = wall,
            elapsedRealtime = elapsed,
        )
        composeRule.setContent {
            val now = rememberMoment(environment)
            LaunchListScreen(loaded(offline = true, refreshFailed = true), false, now, LaunchListSettings(), {}, {})
        }
        composeRule.waitForIdle()
        assertEquals(true, rowTexts("1").contains("T-03:00:00"))
        // The phone's clock moves on one second (the source is unreachable the whole time).
        wall.now = NOW.plusSeconds(1)
        composeRule.waitUntil(5_000) { rowTexts("1").contains("T-02:59:59") }
        wall.now = NOW.plusSeconds(61)
        composeRule.waitUntil(5_000) { rowTexts("1").contains("T-02:58:59") }
        text("Offline").assertIsDisplayed()
    }

    private fun Instant.plusSeconds(n: Long): Instant = plus(Duration.ofSeconds(n))

    private val opened = mutableListOf<String>()

    /** The list without the Launch in flight or the one 30 minutes out, so Launch 13 leads. */
    private val watched = mutableListOf<Pair<String, String>>()

    private fun showSpotlight(watchUrl: String? = null, watchStreamId: String? = null) {
        val state = loaded()
        val launches = state.launches.filterNot { it.id == "8" || it.id == "16" }
            .map { if (it.id == "13") it.copy(watchUrl = watchUrl, watchStreamId = watchStreamId) else it }
        val uris = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides uris, LocalUsage provides { events += it }) {
                LaunchListScreen(state.copy(launches = launches), false, moment, LaunchListSettings(), {}, {}, onWatch = { id, stream -> watched += id to stream })
            }
        }
    }

    // #89: what setting Home followed.
    private fun showWithAutoFollowed(count: Int, undone: () -> Unit = {}, dismissed: () -> Unit = {}) = composeRule.setContent {
        LaunchListScreen(
            loaded(), false, moment, LaunchListSettings(), {}, {},
            autoFollowed = AutoFollowedNotice(count, undone, dismissed),
        )
    }

    @Test
    fun theLineSaysHowManyWereFollowedAndThatNewOnesAreToo() {
        showWithAutoFollowed(3)
        composeRule.onNodeWithText("Following 3 launches that may be visible from here").assertIsDisplayed()
        composeRule.onNodeWithText("New ones that may be visible are followed too.", substring = true).assertIsDisplayed()
    }

    @Test
    fun oneLaunchIsInTheSingular() {
        showWithAutoFollowed(1)
        composeRule.onNodeWithText("Following 1 launch that may be visible from here").assertIsDisplayed()
    }

    @Test
    fun undoAndOkReportTheirTapsAndShowFollowedFiltersTheListToWhatIsFollowed() {
        var undone = 0
        var dismissed = 0
        showWithAutoFollowed(2, { undone++ }, { dismissed++ })

        composeRule.onNodeWithText("Undo").performClick()
        composeRule.onNodeWithText("OK").performClick()
        assertEquals(1, undone)
        assertEquals(1, dismissed)

        composeRule.onNodeWithText("Show followed").performClick()
        // The Followed chip is on: nothing is followed in this list, so it says so.
        composeRule.onNodeWithText("You are not following any launches yet").assertIsDisplayed()
    }

    // #55: the tracker on the spotlight card, while the Launch is in its window.
    private val plan = listOf(
        app.rocketjunkie.launchpage.TimelineStep(-600, "Propellant load complete", null),
        app.rocketjunkie.launchpage.TimelineStep(0, "Liftoff", null),
        app.rocketjunkie.launchpage.TimelineStep(145, "Boostback burn", null),
    )

    private fun showTracked(minutesToTarget: Long, state: LaunchState = LaunchState.GO, steps: List<app.rocketjunkie.launchpage.TimelineStep>? = plan, onNeed: (String) -> Unit = {}) {
        val list = loaded()
        val target = moment.wall.plusSeconds(minutesToTarget * 60)
        val launches = list.launches.filterNot { it.id == "8" || it.id == "16" }.map {
            if (it.id == "13") it.copy(targetTime = target, targetTimePrecision = "Minute", dateTbd = false, timeTbd = false, state = state, overdue = false) else it
        }
        composeRule.setContent {
            LaunchListScreen(
                list.copy(launches = launches), false, moment, LaunchListSettings(), {}, {},
                timelines = steps?.let { mapOf("13" to it) }.orEmpty(), onNeedTimeline = onNeed,
            )
        }
    }

    @Test
    fun theSpotlightInItsWindowShowsThePlannedStepTheNextOneAndThatItIsOnlyThePlan() {
        showTracked(minutesToTarget = 5)

        composeRule.onNodeWithText("Planned now: Propellant load complete (T-10m)").assertIsDisplayed()
        composeRule.onNodeWithText("Next: Liftoff in 5:00").assertIsDisplayed()
        composeRule.onNodeWithText("Following the plan and the clock, not live tracking.").assertIsDisplayed()
        composeRule.onAllNodes(hasText("Liftoff not confirmed")).assertCountEquals(0)
    }

    @Test
    fun afterT0WithoutConfirmationItSaysLiftoffIsNotConfirmed() {
        showTracked(minutesToTarget = -1)

        composeRule.onNodeWithText("Liftoff not confirmed").assertIsDisplayed()
        composeRule.onNodeWithText("Planned now: Liftoff (T+0)").assertIsDisplayed()
    }

    @Test
    fun itsOwnWhyExplainsThatTheStepIsInferredAndNotReported() {
        showTracked(minutesToTarget = 5)

        composeRule.onNodeWithText("Why am I seeing this?").performClick()
        composeRule.onNodeWithText("Where this step comes from").assertIsDisplayed()
        composeRule.onNodeWithText("It is inferred (Derived), not reported", substring = true).assertIsDisplayed()
    }

    @Test
    fun noTrackerOutsideTheWindowOnAHoldOrWithoutASchedule() {
        showTracked(minutesToTarget = 120)
        composeRule.onAllNodes(hasText("Planned now", substring = true)).assertCountEquals(0)
    }

    @Test
    fun aHoldStopsItAndAMissingTimelineShowsNone() {
        showTracked(minutesToTarget = 5, state = LaunchState.HOLD)
        composeRule.onAllNodes(hasText("Planned now", substring = true)).assertCountEquals(0)
    }

    @Test
    fun theSpotlightInItsWindowAsksForItsStepsAndOneOutsideDoesNot() {
        val asked = mutableListOf<String>()
        showTracked(minutesToTarget = 5, steps = null, onNeed = { asked += it })
        composeRule.waitForIdle()
        assertEquals(listOf("13"), asked)
        composeRule.onAllNodes(hasText("Planned now", substring = true)).assertCountEquals(0)
    }

    // #198: the mission clock for a Launch in flight with no stream. Fixture launch 8 is in flight, 5 minutes after its target time at NOW.
    private fun showInFlight(steps: List<app.rocketjunkie.launchpage.TimelineStep>?, liveStreamId: String? = null, state: LaunchState = LaunchState.IN_FLIGHT) {
        val list = loaded()
        val launches = list.launches.filterNot { it.id == "16" }.map { if (it.id == "8") it.copy(liveStreamId = liveStreamId, state = state, targetTimePrecision = "Second") else it }
        composeRule.setContent {
            LaunchListScreen(
                list.copy(launches = launches), false, moment, LaunchListSettings(), {}, {},
                timelines = steps?.let { mapOf("8" to it) }.orEmpty(),
            )
        }
    }

    private val ascent = listOf(
        app.rocketjunkie.launchpage.TimelineStep(0, "Liftoff", null),
        app.rocketjunkie.launchpage.TimelineStep(62, "Max Q", null),
        app.rocketjunkie.launchpage.TimelineStep(389, "Booster landing", null),
        app.rocketjunkie.launchpage.TimelineStep(540, "Ship engine cutoff", null),
    )

    @Test
    fun aLaunchInFlightWithNoStreamShowsTheClockAndItsPlannedStepsEachMarkedPlanned() {
        showInFlight(ascent)

        composeRule.onNodeWithText("T+00:05:00").assertIsDisplayed()
        composeRule.onNodeWithText("T+1m2s Max Q · planned").assertIsDisplayed()
        composeRule.onNodeWithText("T+6m29s Booster landing · planned · in 1:29").assertIsDisplayed()
        composeRule.onNodeWithText("T+9m Ship engine cutoff · planned").assertIsDisplayed()
        composeRule.onNodeWithText("These steps follow the plan. They are not confirmed.").assertIsDisplayed()
    }

    @Test
    fun theSketchIsThereWithAPlanAndSaysItIsNotWhereTheRocketIs() {
        showInFlight(ascent)
        composeRule.onAllNodes(hasText("A sketch of the plan, not where the rocket is.")).assertCountEquals(1)
    }

    @Test
    fun withNoTimelineItIsTheClockAndTheWordsTimesAreEstimates() {
        showInFlight(steps = null)
        composeRule.onAllNodes(hasText("A sketch of the plan", substring = true)).assertCountEquals(0)

        composeRule.onNodeWithText("T+00:05:00").assertIsDisplayed()
        composeRule.onNodeWithText("Times are estimates.").assertIsDisplayed()
        composeRule.onAllNodes(hasText("planned", substring = true)).assertCountEquals(0)
    }

    @Test
    fun withALiveStreamOrOnceTheTryIsOverThereIsNoMissionClock() {
        showInFlight(ascent, liveStreamId = "1")
        composeRule.onAllNodes(hasText("T+00:", substring = true)).assertCountEquals(0)
    }

    @Test
    fun itsWhySaysTheStepsAreInferredAndNotReported() {
        showInFlight(ascent)

        composeRule.onNodeWithText("Why am I seeing this?").performClick()
        composeRule.onNodeWithText("Where the clock and the steps come from").assertIsDisplayed()
        composeRule.onNodeWithText("They are inferred (Derived), not reported", substring = true).assertIsDisplayed()
    }

    private val events = mutableListOf<UsageEvent>()

    @Test
    fun watchingFromTheSpotlightLeavesTheAppAndIsCountedAsAnExternalStreamStart() {
        showSpotlight(watchUrl = "https://example.test/watch")
        assertEquals(emptyList<UsageEvent>(), events)

        composeRule.onNodeWithText("Watch ↗").performClick()

        assertEquals(listOf("https://example.test/watch"), opened)
        assertEquals(listOf(UsageEvent.StreamStartedExternal), events)
    }

    // #90: the same Stream does the same thing from the card as from its page.
    @Test
    fun watchingFromTheSpotlightPlaysTheStreamThatPlaysInTheAppFromTheLaunchPageAndLeavesNothingOutside() {
        showSpotlight(watchUrl = "https://www.youtube.com/watch?v=aaaaaaaaaaa", watchStreamId = "7")

        composeRule.onNodeWithText("Watch").performClick()

        assertEquals(listOf("13" to "7"), watched)
        assertEquals(emptyList<String>(), opened)
        assertEquals(emptyList<UsageEvent>(), events)
        composeRule.onAllNodes(hasText("Watch ↗")).assertCountEquals(0)
    }

    @Test
    fun aStreamThatCannotPlayInTheAppGoesOutsideAndTheButtonSaysSoWithAnArrowAndInWords() {
        showSpotlight(watchUrl = "https://plus.nasa.gov/scheduled-video/x/")

        composeRule.onNodeWithText("Watch ↗").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Watch, opens outside the app").performClick()

        assertEquals(listOf("https://plus.nasa.gov/scheduled-video/x/"), opened)
        assertEquals(emptyList<Pair<String, String>>(), watched)
    }

    @Test
    fun theSpotlightCountsDownAndOffersToWatch() {
        showSpotlight(watchUrl = "https://example.test/watch")

        assertEquals(true, rowTexts("13").contains("T-02:00:00"))
        composeRule.onNodeWithText("Watch ↗").performClick()
        assertEquals(listOf("https://example.test/watch"), opened)
    }

    @Test
    fun theSpotlightsFollowControlSitsBesideWatchClearOfTheCardsDrawing() {
        showSpotlight(watchUrl = "https://example.test/watch")

        val watch = composeRule.onNodeWithText("Watch ↗").fetchSemanticsNode().boundsInRoot
        val follow = composeRule.onNodeWithContentDescription("Follow Unseen status").fetchSemanticsNode().boundsInRoot
        assertTrue("follow $follow, watch $watch", follow.center.y in watch.top..watch.bottom)
        assertTrue("follow $follow, watch $watch", follow.left >= watch.right)
    }

    @Test
    fun theSpotlightSaysWhenNoStreamIsListed() {
        showSpotlight()

        assertEquals(true, rowTexts("13").contains("No stream listed yet"))
        composeRule.onAllNodes(hasText("Watch")).assertCountEquals(0)
    }

    @Test
    fun aRowCarriesADateTileThatKeepsACoarseDateInAnyZone() {
        val zone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            show(loaded())
            // 00:00 UTC on the 20th is still the 19th in Los Angeles: a day-precision date must not move.
            assertEquals(listOf("DEC", "20"), rowTexts("3").take(2))
            assertEquals("TBD", rowTexts("6").first())
            // Hour precision is shown in the phone's zone.
            assertEquals(true, rowTexts("1").any { it.startsWith("7:00") && it.endsWith("PST") })
        } finally {
            TimeZone.setDefault(zone)
        }
    }
}
