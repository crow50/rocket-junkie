package app.rocketjunkie

import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.rocketjunkie.events.EventSource
import app.rocketjunkie.events.EventsStore
import app.rocketjunkie.launchlist.FakeSource
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListTags
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.MutableClock
import app.rocketjunkie.launchlist.MutableElapsed
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fresh
import app.rocketjunkie.launchpage.FakeDetailSource
import app.rocketjunkie.launchpage.LaunchPageEnvironment
import app.rocketjunkie.launchpage.MemoryDetailCache
import app.rocketjunkie.launchpage.detailFresh
import app.rocketjunkie.supporter.FakeBilling
import app.rocketjunkie.theme.ThemeChoice
import app.rocketjunkie.theme.ThemeStore
import app.rocketjunkie.visibility.LocalVisibility
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: what the user sees when the app launches, with the backend unreachable and the list served
 * from the fixtures instead. Expected strings are literals from the spec.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = FixtureApp::class, qualifiers = "w411dp-h5000dp")
class MainActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchesToTheLaunchListShowingTheAppName() {
        composeRule.onNodeWithText("Rocket Junkie").assertIsDisplayed()
    }

    @Test
    fun theListLoadsFromTheFixturesAndShowsItsAge() {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithText("Hour precision, Go").assertIsDisplayed()
        composeRule.onNodeWithText("Updated 12 min ago").assertIsDisplayed()
    }

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun openRow(id: String) {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + id).performClick()
    }

    @Test
    fun tappingARowOpensThatLaunchsPageAndBackReturnsToTheList() {
        openRow("1")
        // The mission summary is only on the page, once the detail has arrived.
        waitFor("A synthetic batch of test satellites.")
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").assertExists()
    }

    @Test
    fun aScrubChainIsFollowedBothWays() {
        openRow("11")
        waitFor("Next try: ")
        composeRule.onNodeWithText("Next try: ", substring = true).performClick()
        waitFor("Previous try scrubbed Dec")
        composeRule.onNodeWithText("Previous try scrubbed Dec", substring = true).performClick()
        waitFor("This try was scrubbed.")

        // Going back to a page already open does not stack it again: one Back reaches the list.
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").assertExists()
    }

    /** Android 15 draws apps under the system bars, so the app has to keep clear of them itself. */
    @Test
    fun nothingIsDrawnUnderTheStatusBar() {
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .build()
            ViewCompat.dispatchApplyWindowInsets(composeRule.activity.window.decorView, insets)
        }
        waitFor("Hour precision, Go")

        fun top(text: String) = composeRule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        assertTrue("list title at ${top("Rocket Junkie")}", top("Rocket Junkie") >= STATUS_BAR)
        openRow("1")
        assertTrue("page's Back at ${top("Back")}", top("Back") >= STATUS_BAR)
    }

    @Test
    fun theStatusBarsIconsAreDarkOnOurLightBackground() {
        composeRule.runOnUiThread {
            val window = composeRule.activity.window
            assertTrue(WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars)
        }
    }

    private fun statusBarHasDarkIcons(): Boolean {
        var dark = false
        composeRule.runOnUiThread {
            val window = composeRule.activity.window
            dark = WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
        }
        return dark
    }

    @Test
    fun choosingDarkTurnsTheAppDarkAndIsRemembered() {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("Dark").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertFalse("light icons are needed on the dark background", statusBarHasDarkIcons())
        assertEquals(ThemeChoice.DARK, ThemeStore(composeRule.activity).choice())
    }

    @Test
    @Config(qualifiers = "+night")
    fun itFollowsAPhoneSetToDark() {
        composeRule.waitForIdle()

        assertFalse(statusBarHasDarkIcons())
    }

    @Test
    fun settingHomeFromThePromptBringsTheEstimatesAndFollows() {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithText("Set your location").performClick()
        composeRule.onNodeWithText("Enter coordinates instead").performClick()
        composeRule.onNodeWithText("Latitude").performTextInput("28.4")
        composeRule.onNodeWithText("Longitude").performTextInput("-80.6")
        composeRule.onNodeWithText("Save").performClick()

        // Back on the list, with an estimate where the prompt was, and the Visible Launch followed.
        waitFor("Possibly visible · estimate")
        composeRule.onAllNodes(hasText("Set your location")).assertCountEquals(0)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithContentDescription("Unfollow Hour precision, Go").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun theListIsAsItWasAfterAVisitToTheHomeScreen() {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithText("Followed").performClick()

        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("Your location").performClick()
        composeRule.onNodeWithText("Use this phone's location").assertIsDisplayed()
        // Back from the location screen is Settings, and Back again is the list.
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithText("About and legal").assertExists()
        composeRule.onNodeWithText("Back").performClick()

        composeRule.onNodeWithText("You are not following any launches yet").assertIsDisplayed()
    }

    @Test
    fun theHomeScreenOpenedFromAPageReturnsToThatPage() {
        openRow("1")
        waitFor("A synthetic batch of test satellites.")
        composeRule.onNodeWithText("Set your location").performClick()
        composeRule.onNodeWithText("Use this phone's location").assertIsDisplayed()

        composeRule.onNodeWithText("Back").performClick()

        waitFor("A synthetic batch of test satellites.")
    }

    @Test
    fun theTestAppNeverStartsTheRealAdSdk() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<FixtureApp>()
        assertTrue(app.nativeAdSource !is app.rocketjunkie.ads.AdMobSource)
    }

    private companion object {
        const val STATUS_BAR = 100
    }
}

/** The app with the network swapped for the fixtures: the backend is unreachable in these tests. */
open class FixtureApp : RocketJunkieApp() {
    private val listCache = MemoryCache()

    /** Play is a fake here (#22): no billing connection is opened. */
    override val billing: FakeBilling = FakeBilling()

    /**
     * No ad, and no Google code: the real source starts the AdMob SDK, whose own worker threads race Robolectric's reset and
     * sometimes fail every test of a run with "Could not initialize class android.app.AppOpsManager".
     */
    override val nativeAdSource: app.rocketjunkie.ads.NativeAdSource = object : app.rocketjunkie.ads.NativeAdSource {
        override suspend fun initialize() = Unit

        override suspend fun load(): app.rocketjunkie.ads.ListAd? = null
    }

    /** The body `GET /events` answers with, or null for no Events (the default); a test app that wants Events says so. */
    protected open val eventsBody: String? = null

    private val eventsStore by lazy {
        EventsStore(EventSource { eventsBody?.let { FetchResult.Fresh(it, null, null) } ?: FetchResult.Unavailable(offline = false) })
    }

    override fun launchListEnvironment() = LaunchListEnvironment(
        source = FakeSource(fresh("launches-synthetic.json")),
        cache = listCache,
        settings = { LaunchListSettings() },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(5_000),
        visibility = LocalVisibility(home = homeStore.updates),
        events = eventsStore,
    )

    override fun launchPageEnvironment() = LaunchPageEnvironment(
        source = FakeDetailSource(
            "1" to detailFresh("launch-detail-normal.json"),
            "11" to detailFresh("launch-detail-scrubbed.json"),
            "12" to detailFresh("launch-detail-retry.json"),
        ),
        cache = MemoryDetailCache(),
        listCache = listCache,
        settings = { LaunchListSettings() },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(5_000),
        visibility = LocalVisibility(home = homeStore.updates),
    )
}
