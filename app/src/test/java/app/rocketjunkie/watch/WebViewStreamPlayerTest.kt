package app.rocketjunkie.watch

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Seam: the real WebView player, with the page's side played by calling the bridge it is given. What the
 * user sees is the WebView's alpha: at 0 the panel behind it shows instead of the video.
 */
@RunWith(RobolectricTestRunner::class)
class WebViewStreamPlayerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show() = composeRule.setContent {
        WebViewStreamPlayer.Player(videoId = "dQw4w9WgXcQ", onError = {}, modifier = Modifier)
    }

    private fun webView(view: View = composeRule.activity.window.decorView): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { webView(view.getChildAt(it)) }
        else -> null
    }

    /** What the page's `onReady` does, from the WebView's own thread. */
    private fun pageSaysReady() {
        val bridge = shadowOf(webView()!!).getJavascriptInterface(PlayerPage.BRIDGE)
        bridge.javaClass.getMethod("onReady").apply { isAccessible = true }.invoke(bridge)
        shadowOf(Looper.getMainLooper()).idle() // the bridge hands over to the main thread
    }

    @Test
    fun `the video is hidden until the player is ready`() {
        composeRule.mainClock.autoAdvance = false
        show()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(0f, webView()!!.alpha)
    }

    @Test
    fun `it says the stream is loading until the player is shown`() {
        composeRule.mainClock.autoAdvance = false // the spinner never rests
        show()

        composeRule.onNodeWithText("Loading the stream…").assertExists()

        composeRule.runOnUiThread { pageSaysReady() }
        composeRule.mainClock.advanceTimeBy(2_000)

        composeRule.onNodeWithText("Loading the stream…").assertDoesNotExist()
    }

    @Test
    fun `a ready player is shown with nothing else having to happen`() {
        composeRule.mainClock.autoAdvance = false
        show()
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.runOnUiThread { pageSaysReady() }
        composeRule.mainClock.advanceTimeBy(2_000)

        composeRule.runOnIdle { assertEquals(1f, webView()!!.alpha) }
    }
}
