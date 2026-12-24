package app.rocketjunkie.screenshots

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import app.rocketjunkie.FixtureApp
import app.rocketjunkie.MainActivity
import app.rocketjunkie.launchlist.LaunchListTags
import app.rocketjunkie.launchlist.NOW
import com.github.takahirom.roborazzi.captureRoboImage
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Review screenshots, not assertions: the real app, served from the same fixtures and fixed clock as
 * MainActivityTest, walked through its main screens and drawn to PNGs for a person or a Gemini review.
 * Runs only with -Pscreenshots (see app/build.gradle.kts and docs/screenshots.md), never in a plain test run.
 *
 * Output is screenshots/<label>/<folder>/NN-<id>.png, with a manifest.json beside them.
 */
abstract class ScreenshotFlow(private val folder: String, private val tallList: Boolean = false) {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val dir = File(checkNotNull(System.getProperty("screenshots.dir")) { "run with -Pscreenshots" }, folder)
    private val taken = JSONArray()

    private fun shot(id: String, what: String) {
        composeRule.waitForIdle()
        val name = "%02d-%s.png".format(taken.length() + 1, id)
        composeRule.onRoot().captureRoboImage(File(dir, name).path)
        taken.put(JSONObject().put("file", name).put("what", what))
    }

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    /** The list is lazy, so a row below the first screen is not there until the list is scrolled to it. */
    private fun openRow(id: String) {
        val list = composeRule.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasTestTag(LaunchListTags.ROW_PREFIX + id))
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + id).performClick()
    }

    private fun scrollListToTop() {
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
    }

    @Test
    fun everyShot() {
        waitFor("Updated 12 min ago")
        shot("list", "The launch list, from the fixtures, as the clock says 2026-12-14 12:00 UTC.")
        if (!tallList) {
            openRow("1")
            waitFor("A synthetic batch of test satellites.")
            shot("page", "A launch's page: mission summary, timing, rocket.")
            composeRule.onNodeWithText("Back").performClick()

            openRow("11")
            waitFor("Next try: ")
            shot("page-scrubbed", "A scrubbed launch's page, with the link to the next try.")
            composeRule.onNodeWithText("Back").performClick()

            scrollListToTop()
            composeRule.onNodeWithText("Followed").performClick()
            waitFor("You are not following any launches yet")
            shot("followed-empty", "The Followed tab with nothing followed.")

            composeRule.onNodeWithContentDescription("Settings").performClick()
            waitFor("About and legal")
            shot("settings", "Settings.")

            composeRule.onNodeWithText("Your location").performClick()
            composeRule.onNodeWithText("Use this phone's location").assertIsDisplayed()
            shot("location", "Settings > Your location, before anything is set.")
        }

        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            JSONObject()
                .put("app", "Rocket Junkie")
                .put("folder", folder)
                .put("clock", NOW.toString())
                .put("shots", taken)
                .toString(2) + "\n",
        )
    }
}

/** Phone, light: 390x844 dp at 2x, so 780x1688 px. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = FixtureApp::class, qualifiers = "w390dp-h844dp-xhdpi")
class PhoneLightScreenshots : ScreenshotFlow("phone")

/** Phone, dark theme (the app follows the phone's night setting). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = FixtureApp::class, qualifiers = "w390dp-h844dp-night-xhdpi")
class PhoneDarkScreenshots : ScreenshotFlow("phone-dark")

/** The whole list at once: the same phone, as tall as the list needs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = FixtureApp::class, qualifiers = "w390dp-h3000dp-xhdpi")
class PhoneTallListScreenshots : ScreenshotFlow("phone-tall", tallList = true)
