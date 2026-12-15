// PROTOTYPE (issue #53), throwaway: renders the mock-up screens to PNGs so they can be looked at.
package app.rocketjunkie

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.rocketjunkie.launchlist.LaunchListJson
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchTiming
import app.rocketjunkie.launchpage.LaunchDetail
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.prototype.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrototypeScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val now: Instant = Instant.parse("2026-12-15T01:20:00Z")
    private var screen by mutableStateOf<Pair<Boolean, @Composable () -> Unit>>(true to {})

    @Before
    fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))

    private val body = javaClass.classLoader!!.getResource("prototype/real-list.json")!!.readText()
    private val rows = LaunchTiming.rows(LaunchListJson.parse(body, now).launches, now, LaunchListSettings().recentFor)
    private val items by lazy { itemsFrom(rows, body, now) }
    private fun words() = Words(Locale.US, ZoneId.of("America/New_York"))

    private fun start() = rule.setContent {
        val (dark, content) = screen
        MaterialTheme(colorScheme = if (dark) NightColours else DayColours, typography = TightType) {
            Surface(Modifier.fillMaxSize()) { content() }
        }
    }

    private fun shot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        rule.runOnUiThread { screen = dark to content }
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val dir = File("build/prototype-screens").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun page(detail: LaunchDetail) =
        PageData(detail, LaunchTiming.timing(detail.launch, now), words(), now, onBack = {}, onWhy = {})

    /** The list reading leaves the mission summary out; the real page gets it from the detail. */
    private fun described(d: LaunchDetail): LaunchDetail {
        val all = org.json.JSONObject(body).getJSONArray("launches")
        val o = (0 until all.length()).map { all.getJSONObject(it) }.first { it.getString("id") == d.launch.id }
        return d.copy(missionDescription = o.optString("missionDescription").ifEmpty { null })
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun lists() {
        start()
        shot("now-list") { ListD(items, words(), "Updated 5 min ago") {} }
        val demo = items.first { "USSF-491" in it.launch.name }
        fun flight(offset: Long, confirmed: Boolean = true) = Flight(demo.launch.id, now.minusSeconds(offset), confirmed, DEMO_TIMELINE)
        shot("window-list") { ListD(items, words(), "Updated 1 min ago", flight(-600), now) {} }
        shot("flight-list") { ListD(items, words(), "Updated 1 min ago", flight(150), now) {} }
        shot("unconfirmed-list", dark = false) { ListD(items, words(), "Updated 4 min ago", flight(150, false), now) {} }
        shot("landed-list") { ListD(items, words(), "Updated 1 min ago", flight(540), now) {} }
    }

    @Test
    @Config(qualifiers = "w411dp-h1700dp-xhdpi")
    fun pages() {
        start()
        val upcoming = described(items.first { it.row.group == app.rocketjunkie.launchlist.LaunchGroup.NEXT_UP }.detail!!)
        val demo = described(items.first { "USSF-491" in it.launch.name }.detail!!)
        shot("flight-page") { PageD(page(demo), Flight(demo.launch.id, now.minusSeconds(150), true, DEMO_TIMELINE)) }
        shot("why") { WhyA(why(upcoming.references.first()), now) {} }
    }
}
