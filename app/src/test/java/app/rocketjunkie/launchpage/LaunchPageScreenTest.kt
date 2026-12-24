package app.rocketjunkie.launchpage

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.SightingQuestion
import app.rocketjunkie.visibility.SightingAnswer
import app.rocketjunkie.launchlist.fixture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

/**
 * Seam: what the user sees and taps on the Launch page, driven by fixtures. Expected strings are
 * literals from the brief (issue #12) and the fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp") // tall enough that the whole page is on screen
class LaunchPageScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val phoneZone = TimeZone.getDefault()

    @Before
    fun useUtc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(phoneZone)

    private val opened = mutableListOf<String>()
    private val openedLaunches = mutableListOf<String>()

    private fun detail(name: String) = LaunchDetailJson.parse(fixture(name), NOW).detail

    private fun page(
        name: String = "launch-detail-normal.json",
        previous: String? = null,
        next: String? = null,
        offline: Boolean = false,
    ): LaunchPageState.Loaded {
        val response = LaunchDetailJson.parse(fixture(name), NOW)
        return LaunchPageState.Loaded(
            detail = response.detail,
            freshness = DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW),
            offline = offline,
            refreshFailed = offline,
            previous = previous?.let(::detail),
            next = next?.let(::detail),
        )
    }

    private fun show(state: LaunchPageState, sightingQuestion: SightingQuestion? = null) = composeRule.setContent {
        val uris = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        CompositionLocalProvider(LocalUriHandler provides uris) {
            LaunchPageScreen(
                state = state,
                moment = Moment(NOW, elapsedMillis = 5_000),
                settings = LaunchListSettings(),
                onBack = {},
                onRetry = {},
                onOpenLaunch = { openedLaunches += it },
                sightingQuestion = sightingQuestion,
            )
        }
    }

    /** Times are compared with the narrow no-break space of newer locale data read as a space. */
    private fun texts(): List<String> = composeRule.allTexts().map { it.replace(' ', ' ') }

    private fun assertShows(vararg expected: String) {
        val shown = texts()
        for (e in expected) assertTrue("\"$e\" not in $shown", e in shown)
    }

    private fun assertNowhere(part: String) {
        val shown = texts()
        assertTrue("\"$part\" in $shown", shown.none { part in it })
    }

    @Test
    fun aNormalLaunchShowsItsHeaderTimingAndWhereAndWhat() {
        show(page())

        assertShows(
            "Hour precision, Go", "Go for Launch", "T-03:00:00",
            "Dec 14, 2026, 3:00 PM UTC", "Time is good to the hour",
            "Window 3:00 PM UTC – 5:00 PM UTC",
            "Lifts off from", "Space Launch Complex 40", "Rocket", "Falcon 9 Block 5", "Flown by Synthetic Agency",
            "Synthetic Mission One", "A synthetic batch of test satellites.",
            "Updated 5 min ago",
        )
    }

    @Test
    fun theLaunchPageAsksDidYouSeeItWhenTheRouteHasAQuestionAndAnswersThroughTheSameCard() {
        val answered = mutableListOf<SightingAnswer>()
        val state = page()
        show(state, SightingQuestion(state.detail.launch) { answer, _ -> answered += answer })

        composeRule.onNodeWithText("Did you see ${state.detail.launch.name}?").assertExists()
        composeRule.onNodeWithText("Saw it").performClick()

        assertEquals(listOf(SightingAnswer.Saw), answered)
    }

    @Test
    fun aDateTbdLaunchHasNoCountdownAndSaysSo() {
        show(page("launch-detail-date-tbd.json"))

        assertShows("Date to be determined", "NET March 2027")
        assertNowhere("T-")
        assertNowhere("Window")
    }

    @Test
    fun aTimeTbdLaunchShowsItsDayAndNoCountdown() {
        show(page("launch-detail-time-tbd.json"))

        assertShows("Dec 20, 2026 · time TBD")
        assertNowhere("T-")
        assertNowhere("Window")
    }

    @Test
    fun aScrubbedTryLinksToTheNextTryAndHasNoCountdown() {
        show(page("launch-detail-scrubbed.json", next = "launch-detail-retry.json"))

        assertShows("Scrubbed", "This try was scrubbed.", "Dec 14, 2026, 2:00 AM UTC")
        assertNowhere("T-")
        composeRule.onNodeWithText("Next try: Dec 16, 2026, 2:00", substring = true).performClick()
        assertEquals(listOf("12"), openedLaunches)
    }

    @Test
    fun theTryAfterAScrubLinksBackToIt() {
        show(page("launch-detail-retry.json", previous = "launch-detail-scrubbed.json"))

        assertNowhere("This try was scrubbed")
        composeRule.onNodeWithText("Previous try scrubbed Dec 14, 2026, 2:00", substring = true).performClick()
        assertEquals(listOf("11"), openedLaunches)
    }

    @Test
    fun theLinksStillWorkWhenTheOtherTryCouldNotBeRead() {
        show(page("launch-detail-retry.json"))

        composeRule.onNodeWithText("Previous try scrubbed ›").performClick()
        assertEquals(listOf("11"), openedLaunches)
    }

    @Test
    fun aScrubbedTryWithNoNextTrySaysThereIsNoNewDate() {
        show(page("launch-detail-scrubbed-no-next.json"))

        assertShows("This try was scrubbed.", "No new date yet")
        assertNowhere("Next try")
        assertNowhere("T-")
    }

    private fun top(label: String) = composeRule.onNodeWithText(label).fetchSemanticsNode().positionInRoot.y

    @Test
    fun theBestStreamLeadsThePageAndTheRestFollowInTheApisOrder() {
        show(page())

        assertShows("Watch", "Agency webcast", "Synthetic Agency TV · English", "Live", "Other streams", "Fan stream", "Synthetic Spaceflight · German")
        assertNowhere("Post on X")
        assertTrue(top("Hour precision, Go") < top("Watch"))
        assertTrue(top("Agency webcast") < top("Fan stream"))
        assertEquals(1, texts().count { it == "Live" })
    }

    @Test
    fun watchOpensTheBestStreamAndTheOthersOpenTheirs() {
        show(page())

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.onNodeWithText("Fan stream").performClick()

        assertEquals(listOf("https://example.test/stream1", "https://example.test/stream3"), opened)
    }

    @Test
    fun aLaunchWithNoStreamSaysSoWhereTheStreamWouldBe() {
        show(page("launch-detail-time-tbd.json"))

        assertShows("No stream listed yet", "We'll show one here when it's listed.")
        composeRule.onAllNodes(hasText("Watch")).assertCountEquals(0)
    }

    @Test
    fun aTryThatIsOverDoesNotPromiseAStream() {
        show(page("launch-detail-scrubbed.json"))

        assertShows("No stream was listed")
        assertNowhere("when it's listed")
    }

    @Test
    fun aFlownLaunchOffersTheReplay() {
        val loaded = page()
        val flown = loaded.detail.launch.copy(state = LaunchState.SUCCESS, status = "Launch Successful")
        show(loaded.copy(detail = loaded.detail.copy(launch = flown)))

        assertShows("Watch replay")
    }

    @Test
    fun referencesAreLabelledWithWhatTheyAreAboutAndOpenOutsideTheApp() {
        show(page())

        assertShows("Read up", "Falcon 9", "Wikipedia", "Synthetic Agency", "Official page")
        composeRule.onNodeWithText("Falcon 9").performClick()
        assertEquals(listOf("https://en.wikipedia.org/wiki/Falcon_9"), opened)
    }

    @Test
    fun thePadsMapSitsWithThePad() {
        show(page())

        assertTrue(top("Lifts off from") < top("Open map ↗"))
        assertTrue(top("Open map ↗") < top("Read up"))
        composeRule.onNodeWithText("Open map ↗").performClick()
        assertEquals(listOf("https://www.google.com/maps?q=28.56194122,-80.57735736"), opened)
    }

    @Test
    fun aLaunchWithNoStreamsOrReferencesHasNoEmptyHeadings() {
        show(page("launch-detail-date-tbd.json"))

        assertTrue(texts().none { it == "Other streams" || it == "Read up" })
    }

    private fun why(subject: String) {
        composeRule.onNodeWithContentDescription("Where this came from: $subject").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun everyStreamAndReferenceShownHasAnInfoControl() {
        show(page())

        val subjects = listOf(
            "Agency webcast", "Fan stream",
            "Space Launch Complex 40 · Map", "Falcon 9 · Wikipedia", "Synthetic Agency · Official page",
        )
        for (s in subjects) composeRule.onNodeWithContentDescription("Where this came from: $s").assertExists()
        composeRule.onAllNodesWithContentDescription("Where this came from:", substring = true).assertCountEquals(5)
    }

    @Test
    fun anAssertedReferencesSheetSaysWhereItCameFrom() {
        show(page())

        why("Falcon 9 · Wikipedia")

        assertShows(
            "Where this came from", "Listed by Launch Library 2",
            "It's their Wikipedia article for this rocket.",
            "Added 2 h ago · Dec 14, 2026, 10:00 AM UTC",
            "See their record ›",
        )
    }

    @Test
    fun aDerivedStreamsSheetSaysItWasMatchedByUs() {
        show(page())

        why("Fan stream")

        assertShows(
            "Matched by us", "Rule: stream-match, version 1", "Matched on: channel+window+mission",
            "Added 30 min ago · Dec 14, 2026, 11:30 AM UTC",
        )
        assertNowhere("they list")
    }

    @Test
    fun theScrubbedFactsSheetShowsTheRuleAndItsEvidence() {
        show(page("launch-detail-scrubbed.json"))

        why("This try was scrubbed.")

        assertShows(
            "Matched by us", "Rule: scrub-inference, version 1",
            "Scrub inferred: moved to Dec 16 2026, 02:00 UTC, 30 min before the target of Dec 14 2026, 02:00 UTC",
        )
    }

    @Test
    fun theLinkBackToAScrubbedTryExplainsThatScrubToo() {
        show(page("launch-detail-retry.json", previous = "launch-detail-scrubbed.json"))

        why("Previous try scrubbed")

        assertShows("Matched by us", "Rule: scrub-inference, version 1")
    }

    @Test
    fun aNotFoundLaunchSaysSoAndOffersTheWayBack() {
        show(LaunchPageState.NotFound)

        assertShows("This Launch isn't available", "Back")
    }

    @Test
    fun aLaunchThatCannotBeLoadedOfflineSaysSoAndOffersRetry() {
        show(LaunchPageState.Unavailable(offline = true))

        assertShows("You're offline", "This Launch isn't saved on your phone. Connect to the internet and try again.", "Retry")
    }

    @Test
    fun anOfflinePageShowsTheBannerAndTheDataAge() {
        show(page(offline = true))

        assertShows("Offline", "Updated 5 min ago", "Hour precision, Go")
    }

    @Test
    fun aCoarseDateDoesNotMoveWithThePhonesZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        show(page("launch-detail-time-tbd.json"))
        // 00:00 UTC on the 20th is still the 19th in Los Angeles: the date must not move.
        assertShows("Dec 20, 2026 · time TBD")
    }

    @Test
    fun hourPrecisionTimesAreShownInThePhonesZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        show(page())

        assertShows("Dec 14, 2026, 7:00 AM PST")
    }

    @Test
    fun theSheetsSourcePageCanBeOpened() {
        show(page())
        why("Falcon 9 · Wikipedia")

        // The sheet is a separate window, which simulated touches do not reach here: run its click.
        composeRule.onNodeWithText("See their record ›")
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf("https://ll.thespacedevs.com/2.3.0/launches/synthetic/"), opened)
    }

}
