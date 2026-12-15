package app.rocketjunkie.launchpage

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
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

    private fun show(state: LaunchPageState) = composeRule.setContent {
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
            "Target time: Dec 14, 2026, 3:00 PM UTC", "Precision: Hour",
            "Window: Dec 14, 2026, 3:00 PM UTC – Dec 14, 2026, 5:00 PM UTC",
            "Pad: Space Launch Complex 40", "Rocket: Falcon 9 Block 5", "Agency: Synthetic Agency",
            "Mission: Synthetic Mission One", "A synthetic batch of test satellites.",
            "Updated 5 min ago",
        )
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

        assertShows("Scrubbed", "This try was scrubbed.", "Target time: Dec 14, 2026, 2:00 AM UTC")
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
    fun streamsAreListedInTheApisOrderWithoutTheHiddenOnes() {
        show(page())

        assertShows("Streams", "Agency webcast", "Synthetic Agency TV · English", "Live", "Fan stream", "Synthetic Spaceflight · German")
        assertNowhere("Post on X")
        assertTrue(top("Agency webcast") < top("Fan stream"))
        assertEquals(1, texts().count { it == "Live" })
    }

    @Test
    fun onlyAnOpenLinkStreamOffersToOpenItsLink() {
        show(page())

        // The first Stream is YouTube (#13 will play it); the only "Open link" is the second's.
        composeRule.onNodeWithText("Open link").performClick()
        assertEquals(listOf("https://example.test/stream3"), opened)
    }

    @Test
    fun referencesAreLabelledWithWhatTheyAreAboutAndOpenOutsideTheApp() {
        show(page())

        assertShows("References", "Falcon 9 · Wikipedia", "Synthetic Agency · Official page")
        composeRule.onNodeWithText("Falcon 9 · Wikipedia").performClick()
        assertEquals(listOf("https://en.wikipedia.org/wiki/Falcon_9"), opened)
    }

    @Test
    fun thePadsMapSitsWithThePad() {
        show(page())

        val map = "Space Launch Complex 40 · Map"
        assertTrue(top("Pad: Space Launch Complex 40") < top(map))
        assertTrue(top(map) < top("Rocket: Falcon 9 Block 5"))
        composeRule.onNodeWithText(map).performClick()
        assertEquals(listOf("https://www.google.com/maps?q=28.56194122,-80.57735736"), opened)
    }

    @Test
    fun aLaunchWithNoStreamsOrReferencesHasNoEmptyHeadings() {
        show(page("launch-detail-date-tbd.json"))

        assertTrue(texts().none { it == "Streams" || it == "References" })
    }

    private fun why(subject: String) {
        composeRule.onNodeWithContentDescription("Why am I seeing this? $subject").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun everyStreamAndReferenceShownHasAnInfoControl() {
        show(page())

        val subjects = listOf(
            "Agency webcast", "Fan stream",
            "Space Launch Complex 40 · Map", "Falcon 9 · Wikipedia", "Synthetic Agency · Official page",
        )
        for (s in subjects) composeRule.onNodeWithContentDescription("Why am I seeing this? $s").assertExists()
        composeRule.onAllNodesWithContentDescription("Why am I seeing this?", substring = true).assertCountEquals(5)
    }

    @Test
    fun anAssertedReferencesSheetSaysWhereItCameFrom() {
        show(page())

        why("Falcon 9 · Wikipedia")

        assertShows(
            "Why am I seeing this?", "From Launch Library 2",
            "How it got here", "Source: Launch Library 2",
            "Based on", "Source fields: rocket.configuration.wiki_url",
            "Source page: https://ll.thespacedevs.com/2.3.0/launches/synthetic/",
            "When", "Retrieved 2 h ago · Dec 14, 2026, 10:00 AM UTC",
        )
    }

    @Test
    fun aDerivedStreamsSheetSaysItWasMatchedByUs() {
        show(page())

        why("Fan stream")

        assertShows(
            "Matched by us", "Rule: stream-match, version 1", "Method: channel+window+mission",
            "Based on", "Not given", "Retrieved 30 min ago · Dec 14, 2026, 11:30 AM UTC",
        )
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

        assertShows("Target time: Dec 14, 2026, 7:00 AM PST")
    }

    @Test
    fun theSheetsSourcePageCanBeOpened() {
        show(page())
        why("Falcon 9 · Wikipedia")

        // The sheet is a separate window, which simulated touches do not reach here: run its click.
        composeRule.onNodeWithText("Source page: https://ll.thespacedevs.com/2.3.0/launches/synthetic/")
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf("https://ll.thespacedevs.com/2.3.0/launches/synthetic/"), opened)
    }

    private fun left(text: String) =
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x

    @Test
    fun linksAndTheDataAgeLineUpWithTheRestOfThePage() {
        show(page())

        val edge = left("Timing")
        for (t in listOf("Space Launch Complex 40 · Map", "Falcon 9 · Wikipedia", "Open link", "Updated 5 min ago")) {
            assertEquals(t, edge, left(t), 0.5f)
        }
    }
}
