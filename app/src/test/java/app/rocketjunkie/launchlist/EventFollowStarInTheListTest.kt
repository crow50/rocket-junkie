package app.rocketjunkie.launchlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.EventGroup
import app.rocketjunkie.events.eventFollowKey
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: the Follow star on an Event row (#155). It is the Launch row's own star, drawn beside the row's tap target, and
 * it follows under the Event's follow key, which is what the Event page uses, so both places agree.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class EventFollowStarInTheListTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun event(id: String, name: String, launches: List<String> = emptyList()) = ApiEvent(
        id, name, "Docking", EventGroup.ALWAYS, NOW.plus(Duration.ofHours(30)), "Minute", false, false, Duration.ofHours(1), "ISS", false, launches, emptyList(),
    )

    private val events = listOf(event("1", "Cygnus Berthing"), event("2", "Spacewalk One", launches = listOf("9")))

    /** What the star asked the store for, in order. */
    private val asked = mutableListOf<Pair<String, Boolean>>()
    private val eventsTapped = mutableListOf<String>()
    private val launchesOpened = mutableListOf<String>()
    private var followed by mutableStateOf(emptySet<String>())

    private fun show(initially: Set<String> = emptySet()) {
        followed = initially
        composeRule.setContent {
            val parsed = parsedFixture()
            LaunchListScreen(
                state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
                refreshing = false,
                moment = Moment(NOW, elapsedMillis = 5_000),
                settings = LaunchListSettings(),
                onRefresh = {},
                onOpen = { launchesOpened += it },
                followed = followed,
                onFollow = { key, on ->
                    asked += key to on
                    followed = if (on) followed + key else followed - key
                },
                events = events,
                onOpenEvent = { eventsTapped += it.id },
            )
        }
    }

    @Test
    fun anEventRowHasAStarReadAloudWithItsName() {
        show()
        composeRule.onNodeWithContentDescription("Follow Cygnus Berthing").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Follow Spacewalk One").assertIsDisplayed()
    }

    @Test
    fun tappingTheStarFollowsThenUnfollowsUnderTheEventsFollowKeyAndTheStarFills() {
        show()

        composeRule.onNodeWithContentDescription("Follow Cygnus Berthing").performClick()
        assertEquals(listOf(eventFollowKey("1") to true), asked)
        assertTrue(eventFollowKey("1") in followed)
        // Filled now: it offers the opposite.
        composeRule.onAllNodesWithContentDescription("Follow Cygnus Berthing").assertCountEquals(0)

        composeRule.onNodeWithContentDescription("Unfollow Cygnus Berthing").performClick()
        assertEquals(listOf(eventFollowKey("1") to true, eventFollowKey("1") to false), asked)
        assertTrue(followed.isEmpty())
        composeRule.onNodeWithContentDescription("Follow Cygnus Berthing").assertIsDisplayed()
    }

    @Test
    fun theStarDoesNotOpenTheEventAndTheRestOfTheRowStillDoes() {
        show()

        composeRule.onNodeWithContentDescription("Follow Cygnus Berthing").performClick()
        assertTrue(eventsTapped.isEmpty())
        assertTrue(launchesOpened.isEmpty())

        composeRule.onNodeWithTag(LaunchListTags.EVENT_ROW_PREFIX + "1").performClick()
        assertEquals(listOf("1"), eventsTapped)
    }

    @Test
    fun anEventThatIsAlreadyFollowedShowsTheFilledStarAndIsUnderTheFollowedChip() {
        show(initially = setOf(eventFollowKey("2")))

        composeRule.onNodeWithContentDescription("Unfollow Spacewalk One").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Follow Cygnus Berthing").assertIsDisplayed()

        composeRule.onNodeWithText("Followed").performClick()
        composeRule.onNodeWithText("Spacewalk One").assertIsDisplayed()
        composeRule.onAllNodesWithText("Cygnus Berthing").assertCountEquals(0)
    }

    @Test
    fun theStarSitsBesideTheLaunchButtonWithoutTakingItsPlace() {
        show()

        composeRule.onNodeWithContentDescription("Follow Spacewalk One").performClick()
        composeRule.onNodeWithText("Launch").performClick()
        assertEquals(listOf("9"), launchesOpened)
        assertTrue(eventsTapped.isEmpty())
    }

    @Test
    fun aLaunchsStarStillFollowsUnderItsOwnId() {
        show()
        val launch = parsedFixture().launches.first()
        composeRule.onNodeWithContentDescription("Follow ${launch.name}").performClick()
        assertEquals(listOf(launch.id to true), asked)
    }
}
