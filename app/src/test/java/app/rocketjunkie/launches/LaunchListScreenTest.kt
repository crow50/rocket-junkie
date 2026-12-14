package app.rocketjunkie.launches

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: the Launch list screen as the user sees it, given what was loaded, the time, and the phone's
 * zone and locale. The list is the docs/api.md example: Launch 1 is dated, 2 is Time TBD, 3 is Date
 * TBD. Expected text is literal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp") // a typical phone, so the whole example list fits
class LaunchListScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val example = LaunchList.parse(ApiDocExamples.body("/launches"))
    private val dataAsOf = Instant.parse("2026-12-10T12:00:00Z")

    private fun show(
        state: LaunchListState = LaunchListState.Loaded(example, offline = false),
        now: Instant = dataAsOf.plusSeconds(5 * 60),
        zone: ZoneId = ZoneId.of("UTC"),
        locale: Locale = Locale.US,
    ) {
        composeRule.setContent { LaunchListScreen(state, now, zone, locale, onRetry = {}) }
    }

    @Test
    fun dateTbdLaunchesSitInTheirOwnGroupAfterNextUp() {
        show()

        composeRule.onNodeWithText("Next up").assertIsDisplayed()
        composeRule.onNodeWithText("Date TBD").assertIsDisplayed()
        val top = { text: String -> composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top }
        val order = listOf(
            "Falcon 9 Block 5 | Starlink Group 12-1",
            "Electron | Synthetic Payload A",
            "Date TBD",
            "Falcon Heavy | Synthetic TBC",
        ).map(top)
        assertTrue("Expected Next up, then the Date TBD group, got tops $order", order == order.sorted())
        assertTrue(top("Next up") < order.first())
    }

    @Test
    fun aDatedLaunchCountsDownLive() {
        var now by mutableStateOf(Instant.parse("2026-12-11T01:00:00Z"))
        val state = LaunchListState.Loaded(example, offline = false)
        composeRule.setContent { LaunchListScreen(state, now, ZoneId.of("UTC"), Locale.US, onRetry = {}) }

        composeRule.onNodeWithText("T-1d 02:15:00").assertIsDisplayed()
        now = now.plusSeconds(1)
        composeRule.onNodeWithText("T-1d 02:14:59").assertIsDisplayed()
        now = Instant.parse("2026-12-12T03:00:00Z")
        composeRule.onNodeWithText("T-00:15:00").assertIsDisplayed()
    }

    @Test
    fun aLaunchPastItsTargetTimeCountsUp() {
        show(now = Instant.parse("2026-12-12T03:20:30Z"))

        composeRule.onNodeWithText("T+00:05:30").assertIsDisplayed()
    }

    @Test
    fun onlyTheDatedLaunchHasACountdownNeverDateTbdOrTimeTbd() {
        show(now = Instant.parse("2026-12-11T01:00:00Z"))

        composeRule.onAllNodesWithText("T-", substring = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("T+", substring = true).assertCountEquals(0)
    }

    @Test
    fun eachLaunchShowsItsStatus() {
        show()

        composeRule.onNodeWithText("Go for Launch").assertIsDisplayed()
        composeRule.onNodeWithText("To Be Determined").assertIsDisplayed()
        composeRule.onNodeWithText("To Be Confirmed").assertIsDisplayed()
    }

    @Test
    fun targetTimesAreInThePhonesZoneAndLocale() {
        // 2026-12-12T03:15Z is 12:15 on 12 December in Tokyo, written the German way.
        show(zone = ZoneId.of("Asia/Tokyo"), locale = Locale.GERMANY)

        composeRule.onNodeWithText("12.12.2026", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("12:15", substring = true).assertIsDisplayed()
    }

    @Test
    fun aTimeTbdLaunchShowsItsDayAsGivenWithNoTime() {
        // The day is 2026-12-20 (a placeholder at 00:00 UTC). In New York that instant is still the
        // 19th, but the known day is the 20th.
        show(zone = ZoneId.of("America/New_York"), locale = Locale.US)

        composeRule.onNodeWithText("Dec 20, 2026 · Time TBD").assertIsDisplayed()
    }

    private val staleWarning = "This data may be out of date."

    @Test
    fun saysHowRecentlyTheDataWasUpdated() {
        show(now = dataAsOf.plusSeconds(5 * 60 + 59))

        composeRule.onNodeWithText("Updated 5 min ago").assertIsDisplayed()
        composeRule.onNodeWithText(staleWarning).assertDoesNotExist()
    }

    @Test
    fun dataUpToTwoHoursOldIsNotWarnedAbout() {
        show(now = dataAsOf.plusSeconds(2 * 3600))

        composeRule.onNodeWithText("Updated 2 h ago").assertIsDisplayed()
        composeRule.onNodeWithText(staleWarning).assertDoesNotExist()
    }

    @Test
    fun dataOlderThanTwoHoursIsWarnedAbout() {
        show(now = dataAsOf.plusSeconds(2 * 3600 + 60))

        composeRule.onNodeWithText("Updated 2 h ago").assertIsDisplayed()
        composeRule.onNodeWithText(staleWarning).assertIsDisplayed()
    }

    @Test
    fun dataUpdatedUnderAMinuteAgoIsJustNow() {
        show(now = dataAsOf.plusSeconds(59))

        composeRule.onNodeWithText("Updated just now").assertIsDisplayed()
    }

    @Test
    fun whileLoadingSaysSo() {
        show(state = LaunchListState.Loading)

        composeRule.onNodeWithText("Loading launches…").assertIsDisplayed()
    }

    @Test
    fun anEmptyListSaysThereAreNoUpcomingLaunches() {
        show(state = LaunchListState.Loaded(LaunchList(dataAsOf, emptyList()), offline = false))

        composeRule.onNodeWithText("No upcoming launches right now.").assertIsDisplayed()
        composeRule.onNodeWithText("Updated 5 min ago").assertIsDisplayed()
    }

    @Test
    fun aFailureWithNothingSavedOffersARetry() {
        var retries = 0
        composeRule.setContent {
            LaunchListScreen(LaunchListState.Failed(offline = false), dataAsOf, ZoneId.of("UTC"), Locale.US, onRetry = { retries++ })
        }

        composeRule.onNodeWithText("Couldn't load launches.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun offlineWithNothingSavedSaysSo() {
        show(state = LaunchListState.Failed(offline = true))

        composeRule.onNodeWithText("You're offline. Launches will appear once you're connected.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun offlineShowsTheSavedLaunchesAndSaysTheyAreSaved() {
        show(state = LaunchListState.Loaded(example, offline = true))

        composeRule.onNodeWithText("You're offline. Showing saved launches.").assertIsDisplayed()
        composeRule.onNodeWithText("Falcon 9 Block 5 | Starlink Group 12-1").assertIsDisplayed()
        composeRule.onNodeWithText("Updated 5 min ago").assertIsDisplayed()
    }
}
