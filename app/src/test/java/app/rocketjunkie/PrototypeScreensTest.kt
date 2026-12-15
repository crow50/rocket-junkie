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
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.LaunchDetail
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.Provenance
import app.rocketjunkie.launchpage.ProvenanceClass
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
        shot("d-list") { ListD(items, words(), "updated 5 min ago") {} }
        shot("d-list-light", dark = false) { ListD(items, words(), "updated 5 min ago") {} }
        shot("e-list") { ListE(items, words(), "updated 5 min ago", now) {} }
        shot("e-list-light", dark = false) { ListE(items, words(), "updated 5 min ago", now) {} }
    }

    @Test
    @Config(qualifiers = "w411dp-h1700dp-xhdpi")
    fun pages() {
        start()
        val upcoming = described(items.first { it.row.group == app.rocketjunkie.launchlist.LaunchGroup.NEXT_UP }.detail!!)
        val flown = items.firstOrNull { it.streams.isNotEmpty() }?.detail?.let(::described)
        // No upcoming launch has a Stream yet, so give one a made-up Stream to see that state.
        val withStream = upcoming.copy(
            streams = listOf(
                ApiStream(
                    "s1", "https://example.test/watch", "Kinetica 1 live webcast", "CAS Space", "English", "youtube", false, false,
                    Provenance(ProvenanceClass.ASSERTED, "Launch Library 2", null, "ll2-lookup", now.minusSeconds(3600), "https://example.test/record", emptyList()),
                ),
            ),
        )
        shot("d-page-nostream") { PageD(page(upcoming)) }
        shot("d-page-stream") { PageD(page(withStream)) }
        shot("d-page-light", dark = false) { PageD(page(withStream)) }
        shot("e-page-stream") { PageE(page(withStream)) }
        shot("e-page-nostream-light", dark = false) { PageE(page(upcoming)) }
        flown?.let { shot("d-page-replay") { PageD(page(it)) } }
        shot("why") { WhyA(why(upcoming.references.first()), now) {} }
    }
}
