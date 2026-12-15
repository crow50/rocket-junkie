package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** Seam: which Launches the "Live now / Next up" strip shows, from the API's Launches and "now". */
@RunWith(RobolectricTestRunner::class)
class LiveStripTest {
    private val launches = parsedFixture("launches-live-strip.json").launches

    private fun live(items: List<StripItem>) = items.filterIsInstance<StripItem.Live>()
    private fun next(items: List<StripItem>) = items.filterIsInstance<StripItem.Next>()

    @Test
    fun liveLaunchesComeFirstByTargetTimeEachWithItsLiveStream() {
        val items = LiveStrip.items(launches, NOW)
        // 10 is in flight at 11:50, 1 is Go for 12:30; each opens its own Stream.
        assertEquals(listOf("10" to "10", "1" to "1"), live(items).map { it.launch.id to it.streamId })
        assertEquals(items.take(2), live(items))
    }

    @Test
    fun aHiddenOrOpenLinkOrNotLiveStreamNeverMakesALaunchLive() {
        val ids = live(LiveStrip.items(launches, NOW)).map { it.launch.id }
        assertEquals(listOf("10", "1"), ids) // not 3 (open_link), 4 (hidden), 2 (not live)
    }

    @Test
    fun afterTheLiveOnesTheNextThreeDatedLaunchesByTargetTime() {
        val ids = next(LiveStrip.items(launches, NOW)).map { it.launch.id }
        assertEquals(listOf("3", "2", "4"), ids)
    }

    @Test
    fun theNumberOfNextUpItemsIsASetting() {
        assertEquals(listOf("3"), next(LiveStrip.items(launches, NOW, nextCount = 1)).map { it.launch.id })
        assertEquals(listOf("3", "2", "4", "5", "6"), next(LiveStrip.items(launches, NOW, nextCount = 5)).map { it.launch.id })
        assertTrue(next(LiveStrip.items(launches, NOW, nextCount = 0)).isEmpty())
    }

    @Test
    fun aTimeTbdOrDateTbdLaunchNeverAppears() {
        val everything = LiveStrip.items(launches, NOW, nextCount = 100).map { it.launch.id }
        assertTrue("8" !in everything && "9" !in everything)
        assertEquals(listOf("10", "1", "3", "2", "4", "5", "6", "7"), everything)
    }

    @Test
    fun aLiveLaunchIsNotAlsoListedUnderNextUp() {
        val ids = LiveStrip.items(launches, NOW, nextCount = 100).map { it.launch.id }
        assertEquals(ids.distinct(), ids)
    }

    @Test
    fun whenNothingIsLiveOnlyNextUpShows() {
        val none = launches.map { it.copy(liveStreamId = null) }
        val items = LiveStrip.items(none, NOW)
        assertTrue(live(items).isEmpty())
        assertEquals(listOf("10", "1", "3"), next(items).map { it.launch.id })
    }

    @Test
    fun withNothingToShowThereAreNoItems() {
        assertTrue(LiveStrip.items(emptyList(), NOW).isEmpty())
        assertTrue(LiveStrip.items(parsedFixture("launches-empty.json").launches, NOW).isEmpty())
    }

    @Test
    fun aStreamFlippingToLiveMovesItsLaunchIntoLiveNow() {
        assertEquals(listOf("10", "1"), live(LiveStrip.items(launches, NOW)).map { it.launch.id })
        // The same list again, with Launch 2's Stream now live.
        val flipped = fixture("launches-live-strip.json").replaceFirst(
            Regex("(\"id\": \"2\",\\s+\"url\": \"[^\"]+\",[\\s\\S]*?\"live\": )false"), "$1true",
        )
        val after = LaunchListJson.parse(flipped, NOW).launches
        assertEquals(listOf("10", "1", "2"), live(LiveStrip.items(after, NOW)).map { it.launch.id })
        assertTrue("2" !in next(LiveStrip.items(after, NOW)).map { it.launch.id })
    }

    @Test
    fun nextUpItemsAreTimedByTheSameCodeAsTheListRows() {
        val items = next(LiveStrip.items(launches, NOW))
        for (item in items) {
            assertEquals(LaunchTiming.timing(item.launch, NOW), item.row.timing)
        }
        // Not a copy of the rule: the same one, so a Launch past its time is "awaiting update" here too.
        val later = NOW.plus(Duration.ofMinutes(50))
        assertEquals(RowTiming.AwaitingUpdate, next(LiveStrip.items(launches, later)).first { it.launch.id == "3" }.row.timing)
    }

    @Test
    fun aHeldScrubbedOrOverdueLaunchFollowsTheListsRules() {
        val synthetic = parsedFixture().launches // the list fixture: 2 is On hold, 14 and 15 are Overdue, 11 is Scrubbed
        val items = next(LiveStrip.items(synthetic, NOW, nextCount = 100))
        val byId = items.associateBy { it.launch.id }
        assertTrue(byId.getValue("2").row.timing is RowTiming.TargetTime)
        assertEquals(RowTiming.Overdue, byId.getValue("14").row.timing)
        assertEquals(RowTiming.Overdue, byId.getValue("15").row.timing)
        assertTrue("11" !in byId) // a Scrubbed try is over: not "next"
    }
}
