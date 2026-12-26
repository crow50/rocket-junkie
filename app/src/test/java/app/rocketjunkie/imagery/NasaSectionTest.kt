package app.rocketjunkie.imagery

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.events.EventDetailJson
import app.rocketjunkie.events.EventPageScreen
import app.rocketjunkie.events.EventPageState
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.LaunchPageScreen
import app.rocketjunkie.launchpage.LaunchPageState
import app.rocketjunkie.launchpage.ProvenanceClass
import app.rocketjunkie.launchpage.allTexts
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: pictures from NASA's library (#31) on the Launch page and the Event page: the "From NASA" strip with a credit on each,
 * the full-size view, no section without pictures, and the "Why am I seeing this?" text. The pictures in the fixtures are
 * REAL library items; the pages around them are SYNTHETIC. The tests turn picture loading off, so nothing touches the
 * network, and the backend is never called (the pages are given their bodies).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class NasaSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val phoneZone = TimeZone.getDefault()

    @Before
    fun useUtc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(phoneZone)

    private val opened = mutableListOf<String>()
    private val uris = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    private val flag = "https://images-assets.nasa.gov/image/KSC-20260929-PH-JLS01_0211/KSC-20260929-PH-JLS01_0211"

    private fun launchPage(body: String): LaunchPageState.Loaded {
        val response = LaunchDetailJson.parse(body, NOW)
        return LaunchPageState.Loaded(response.detail, DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW))
    }

    private fun showLaunch(body: String = fixture("launch-detail-nasa.json")) = composeRule.setContent {
        CompositionLocalProvider(LocalUriHandler provides uris, LocalLoadPictures provides false) {
            LaunchPageScreen(
                state = launchPage(body),
                moment = Moment(NOW, elapsedMillis = 5_000),
                settings = LaunchListSettings(),
                onBack = {},
                onRetry = {},
                onOpenLaunch = {},
                sightingQuestion = null,
            )
        }
    }

    private fun texts() = composeRule.allTexts().map { it.replace(' ', ' ') }

    // Reading the pictures.

    @Test
    fun readsEachPictureWithItsCreditSizesLibraryPageAndDerivedProvenance() {
        val images = LaunchDetailJson.parse(fixture("launch-detail-nasa.json"), NOW).detail.images

        assertEquals(listOf("KSC-20260929-PH-JLS01_0211", "KSC-20260925-PH-KLS01_0022"), images.map { it.id })
        val first = images.first()
        assertEquals("Crew-13 Mission Flag Raising", first.title)
        assertEquals("NASA/Jonathan Shaban", first.credit)
        assertEquals("${flag}~thumb.jpg", first.thumbnailUrl)
        assertEquals("${flag}~large.jpg", first.imageUrl)
        assertEquals(1920, first.width)
        assertEquals(1280, first.height)
        assertEquals("https://images.nasa.gov/details/KSC-20260929-PH-JLS01_0211", first.libraryUrl)
        assertEquals(ProvenanceClass.DERIVED, first.provenance.type)
        assertEquals("nasa-image-match", first.provenance.agentName)
        assertEquals("1", first.provenance.agentVersion)
        assertEquals("Crew-13", first.inputs?.keyword)
        assertEquals("mission-name", first.inputs?.nameForm)
    }

    @Test
    fun aListedLaunchHasNoPicturesAndOneWithoutAnImagesFieldHasNone() {
        assertTrue(LaunchDetailJson.parse(fixture("launch-detail-normal.json"), NOW).detail.images.isEmpty())
    }

    @Test
    fun leavesOutAPictureThatIsNotHttpsOnNasaOrHasNoCreditOrProvenance() {
        val good = JSONObject(fixture("launch-detail-nasa.json")).getJSONObject("launch").getJSONArray("images").getJSONObject(0).toString()
        fun with(vararg edits: Pair<String, Any?>) = JSONObject(good).also { o -> edits.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) } }

        val array = JSONArray()
            .put(with())
            .put(with("thumbnailUrl" to "http://images-assets.nasa.gov/a~thumb.jpg"))
            .put(with("imageUrl" to "https://images-assets.example.org/a~large.jpg"))
            .put(with("libraryUrl" to "https://nasa.gov.evil.example/details/x"))
            .put(with("credit" to null))
            .put(with("provenance" to JSONObject().put("class", "Unverified")))
        assertEquals(1, NasaImagesJson.parse(array).size)
    }

    // The Launch page.

    @Test
    fun aLaunchPageWithPicturesShowsAFromNasaStripEachWithItsCreditAndTheNoEndorsementNote() {
        showLaunch()

        val shown = texts()
        for (t in listOf("From NASA", "Image: NASA/Jonathan Shaban", "Image: NASA/Kim Shiflett", "Pictures from NASA's image library. NASA does not endorse Rocket Junkie.")) {
            assertTrue("\"$t\" not in $shown", t in shown)
        }
        composeRule.onNodeWithContentDescription("Crew-13 Mission Flag Raising").assertExists()
        composeRule.onAllNodes(hasTestTag("picture:${flag}~thumb.jpg")).assertCountEquals(1)
    }

    @Test
    fun aLaunchPageWithoutPicturesHasNoSectionAndNoPlaceholder() {
        showLaunch(fixture("launch-detail-normal.json"))

        val shown = texts()
        assertTrue(shown.none { "NASA" in it && "Rocket Junkie" in it })
        assertTrue("From NASA" !in shown)
        composeRule.onAllNodes(hasTestTag("picture:${flag}~thumb.jpg")).assertCountEquals(0)
    }

    @Test
    fun tappingAPictureOpensItFullSizeWithItsCreditLinkedToTheLibraryAndTheNoEndorsementNote() {
        showLaunch()

        composeRule.onNodeWithContentDescription("Crew-13 Mission Flag Raising").performClick()

        composeRule.onAllNodes(hasTestTag("picture:${flag}~large.jpg")).assertCountEquals(1)
        // Full size: the title, and the credit twice over now (strip and view), the second a link to the library page.
        composeRule.onAllNodesWithText("Image: NASA/Jonathan Shaban").assertCountEquals(2)
        composeRule.onNodeWithText("Open in NASA's library ›").performClick()
        assertEquals(listOf("https://images.nasa.gov/details/KSC-20260929-PH-JLS01_0211"), opened)

        composeRule.onNodeWithText("Close").performClick()
        composeRule.onAllNodes(hasTestTag("picture:${flag}~large.jpg")).assertCountEquals(0)
        composeRule.onAllNodesWithText("Image: NASA/Jonathan Shaban").assertCountEquals(1)
    }

    @Test
    fun theWhySheetSaysTheMatchIsOursWithTheRulesInputsAndWhenItWasRetrieved() {
        showLaunch()

        composeRule.onNodeWithContentDescription("Where this came from: Crew-13 Mission Flag Raising").performClick()

        val shown = texts()
        for (t in listOf(
            "Where this came from",
            "Matched by us",
            "Rule: nasa-image-match, version 1",
            "Matched on: keyword+window+credit+image",
            "A picture from NASA's image library that matched this mission by name and date. It is our match, not NASA's statement that the picture belongs to this mission. " +
                "Its keyword “Crew-13” equals the mission name, “Crew-13”. Its date is between Oct 15, 2026 and Dec 28, 2026, the window around Dec 14, 2026, 3:00 PM UTC, and its credit, NASA/Jonathan Shaban, starts with NASA.",
        )) assertTrue("\"$t\" not in $shown", t in shown)
        assertTrue(shown.any { it.startsWith("Added ") && "ago" in it })
    }

    // The Event page.

    private fun eventBody(images: String) = """{"dataAsOf":"2026-12-14T11:55:00.000Z","event":{"id":"1","name":"Crew-13 Dragon Relocation","type":{"id":"25","name":"Spacecraft Relocation"},
      "group":"always","date":"2026-12-14T15:00:00Z","datePrecision":"Minute","dateTbd":false,"timeTbd":false,"durationSeconds":4995,"location":"International Space Station",
      "description":"The Dragon moves to another port.","webcastLive":false,"lastUpdated":"2026-12-14T10:00:00Z","launchIds":[],"streams":[],"references":[],
      "images":$images,"provenance":{"class":"Asserted","agent":{"kind":"source","name":"Launch Library 2","version":null},"method":"events","retrievedAt":"2026-12-14T11:00:00.000Z","sourceUrl":null}}}"""

    private fun showEvent(images: String) = composeRule.setContent {
        val parsed = EventDetailJson.parse(eventBody(images), NOW)
        CompositionLocalProvider(LocalUriHandler provides uris, LocalLoadPictures provides false) {
            EventPageScreen(
                state = EventPageState.Loaded(parsed.detail, DataFreshness(parsed.dataAsOf, NOW, 5_000, NOW)),
                moment = Moment(NOW, elapsedMillis = 5_000), onBack = {}, onRetry = {}, onOpenLaunch = {},
            )
        }
    }

    private val eventImages: String
        get() {
            val images = JSONObject(fixture("launch-detail-nasa.json")).getJSONObject("launch").getJSONArray("images")
            // The Event matched by its own name.
            images.getJSONObject(0).getJSONObject("provenance").getJSONObject("inputs").put("nameForm", "event-name")
            return images.toString()
        }

    @Test
    fun anEventPageShowsTheSameStripAndExplainsAnEventMatch() {
        showEvent(eventImages)

        val shown = texts()
        for (t in listOf("From NASA", "Image: NASA/Jonathan Shaban", "Pictures from NASA's image library. NASA does not endorse Rocket Junkie.")) {
            assertTrue("\"$t\" not in $shown", t in shown)
        }
        composeRule.onNodeWithContentDescription("Where this came from: Crew-13 Mission Flag Raising").performClick()
        val sheet = texts()
        assertTrue(
            sheet.any {
                it.startsWith("A picture from NASA's image library that matched this event by name and date. It is our match, not NASA's statement that the picture belongs to this event. ") &&
                    "Its keyword “Crew-13” equals the event's name, “Crew-13”." in it
            },
        )
    }

    @Test
    fun anEventPageWithoutPicturesHasNoSection() {
        showEvent("[]")
        assertTrue("From NASA" !in texts())
        assertNotNull(composeRule.onNodeWithText("Crew-13 Dragon Relocation"))
    }
}
