package app.rocketjunkie.follow

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListScreen
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListState
import app.rocketjunkie.launchlist.LaunchListTags
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.launchlist.parsedFixture
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.LaunchPageScreen
import app.rocketjunkie.launchpage.LaunchPageState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: following and unfollowing from the list and the Launch page, and the view of followed Launches. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp") // tall enough that every row is on screen
class FollowControlsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val moment = Moment(NOW, elapsedMillis = 5_000)
    private val changes = mutableListOf<Pair<String, Boolean>>()
    private val opened = mutableListOf<String>()

    private fun showList(followed: Set<String> = emptySet(), only: String? = null) = composeRule.setContent {
        val parsed = parsedFixture()
        LaunchListScreen(
            state = LaunchListState.Loaded(parsed.launches.filter { only == null || it.id == only }, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
            refreshing = false,
            moment = moment,
            settings = LaunchListSettings(),
            onRefresh = {},
            onOpen = { opened += it },
            followed = followed,
            onFollow = { id, follow -> changes += id to follow },
        )
    }

    private fun showPage(followed: Boolean) = composeRule.setContent {
        val response = LaunchDetailJson.parse(fixture("launch-detail-normal.json"), NOW)
        LaunchPageScreen(
            state = LaunchPageState.Loaded(
                detail = response.detail,
                freshness = DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW),
            ),
            moment = moment,
            settings = LaunchListSettings(),
            onBack = {},
            onRetry = {},
            onOpenLaunch = {},
            followed = followed,
            onFollow = { changes += "page" to it },
        )
    }

    @Test
    fun aRowOffersToFollowALaunchNotFollowed() {
        showList()
        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()
        assertEquals(listOf("1" to true), changes)
    }

    @Test
    fun aRowOffersToUnfollowAFollowedLaunch() {
        showList(followed = setOf("1"))
        composeRule.onNodeWithContentDescription("Unfollow Hour precision, Go").performClick()
        assertEquals(listOf("1" to false), changes)
    }

    @Test
    fun followingFromARowDoesNotOpenTheLaunch() {
        showList()
        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun followingFromTheSpotlightDoesNotOpenTheLaunch() {
        showList(only = "1") // the only Launch leads the list, as the large card
        composeRule.onNodeWithText("Follow").performClick()
        assertEquals(listOf("1" to true), changes)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun theFollowedViewShowsOnlyFollowedLaunches() {
        showList(followed = setOf("1", "12"))
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "2").assertIsDisplayed()

        composeRule.onNodeWithText("Followed").performClick()

        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").assertIsDisplayed()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "12").assertIsDisplayed()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "2").assertDoesNotExist()
    }

    @Test
    fun theFollowedViewSaysSoWhenNothingIsFollowed() {
        showList()
        composeRule.onNodeWithText("Followed").performClick()
        composeRule.onNodeWithText("You are not following any launches yet").assertIsDisplayed()
    }

    @Test
    fun theWholeListIsShownAgainWhenTheFollowedViewIsLeft() {
        showList(followed = setOf("1"))
        composeRule.onNodeWithText("Followed").performClick()
        composeRule.onNodeWithText("Followed").performClick()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "2").assertIsDisplayed()
    }

    @Test
    fun theFollowedChipIsTickedOnlyWhileTheViewIsOn() {
        showList()
        composeRule.onNodeWithText("✓").assertDoesNotExist()

        composeRule.onNodeWithText("Followed").performClick()
        composeRule.onNodeWithText("✓").assertIsDisplayed()

        composeRule.onNodeWithText("Followed").performClick()
        composeRule.onNodeWithText("✓").assertDoesNotExist()
    }

    @Test
    fun theLaunchPageOffersToFollow() {
        showPage(followed = false)
        composeRule.onNodeWithText("Follow").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()
        assertEquals(listOf("page" to true), changes)
    }

    @Test
    fun theLaunchPageShowsAFollowedLaunchAndOffersToUnfollow() {
        showPage(followed = true)
        composeRule.onNodeWithText("Following").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Unfollow Hour precision, Go").performClick()
        assertEquals(listOf("page" to false), changes)
    }
}
