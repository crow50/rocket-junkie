package app.rocketjunkie.events

import app.rocketjunkie.launchlist.LaunchRow
import app.rocketjunkie.launchlist.LaunchTiming
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.parsedFixture
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: which item gets the large card at the top of the list (#156), a Launch or an Event, from the rows the list shows. The Launch
 * fixture is the synthetic one: 8 is in flight, 16 is the soonest to count down (12:30 against NOW at 12:00), 1 is at 15:00, 12 on the
 * 16th, and 14 and 15 are Overdue. The Events are SYNTHETIC.
 */
@RunWith(RobolectricTestRunner::class)
class EventSpotlightTest {
    private val recentFor = Duration.ofHours(24)

    private fun launches(vararg ids: String): List<LaunchRow> = LaunchTiming.rows(parsedFixture().launches.filter { it.id in ids }, NOW, recentFor)

    private fun event(id: String, date: Instant?, duration: Duration = Duration.ofHours(1), dateTbd: Boolean = false, group: EventGroup = EventGroup.ALWAYS) = ApiEvent(
        id, "Event $id", "Docking", group, date, if (dateTbd) "Month" else "Minute", dateTbd, false, duration, "ISS", false, emptyList(), emptyList(),
    )

    private fun events(vararg list: ApiEvent, filter: EventFilter = EventFilter()) = EventListing.rows(list.toList(), filter, NOW, recentFor)

    private fun pick(launches: List<LaunchRow>, events: List<EventRow>) = ListEntries.spotlight(launches, events)?.key

    private fun inHours(h: Long) = NOW.plus(Duration.ofHours(h))

    @Test
    fun anEventSoonerThanEveryLaunchTakesTheSpotlight() {
        assertEquals("event-A", pick(launches("1", "12"), events(event("A", NOW.plus(Duration.ofMinutes(30))), event("B", inHours(40)))))
    }

    @Test
    fun aLaunchSoonerThanEveryEventTakesIt() {
        assertEquals("16", pick(launches("16", "1"), events(event("A", inHours(5)), event("B", inHours(40)))))
    }

    @Test
    fun aLaunchAndAnEventAtTheSameMomentGoToTheLaunch() {
        // 16 is at 12:30.
        assertEquals("16", pick(launches("16"), events(event("A", Instant.parse("2026-12-14T12:30:00Z")))))
    }

    @Test
    fun aLaunchInFlightComesBeforeEverything() {
        assertEquals("8", pick(launches("8", "1"), events(event("A", NOW.plus(Duration.ofMinutes(10))), event("U", NOW.minus(Duration.ofMinutes(5))))))
    }

    @Test
    fun anEventThatIsUnderwayComesBeforeAnythingStillToCountDownTo() {
        // Started ten minutes ago, runs an hour: the equivalent of a Launch in flight.
        assertEquals("event-U", pick(launches("16"), events(event("U", NOW.minus(Duration.ofMinutes(10))), event("A", NOW.plus(Duration.ofMinutes(5))))))
    }

    @Test
    fun anOverdueLaunchDoesNotTakeThePlaceOfAnEventStillToWatch() {
        // 15 was at 09:00 and has not flown: it is Next up, with no countdown.
        assertEquals("event-A", pick(launches("15"), events(event("A", inHours(2)))))
    }

    @Test
    fun withNothingToCountDownToTheFirstOfNextUpByTimeTakesIt() {
        // Two Overdue Launches, and an Event whose day is known but not its hour.
        val dayOnly = ApiEvent("D", "Event D", "Docking", EventGroup.ALWAYS, Instant.parse("2026-12-15T00:00:00Z"), "Day", false, true, null, "ISS", false, emptyList(), emptyList())
        assertEquals("15", pick(launches("15", "14"), events(dayOnly)))
        // And the Event alone, when it is all there is.
        assertEquals("event-D", pick(emptyList(), events(dayOnly)))
    }

    @Test
    fun aDateTbdOrFinishedItemNeverDoes() {
        val tbd = event("T", Instant.parse("2027-01-31T00:00:00Z"), dateTbd = true)
        val over = event("O", NOW.minus(Duration.ofHours(6)))
        assertNull(pick(launches("6", "9"), events(tbd, over)))
    }

    @Test
    fun nothingShownMeansNoSpotlight() {
        assertNull(pick(emptyList(), emptyList()))
    }

    @Test
    fun withoutEventsItIsExactlyTheLaunchRuleAsBefore() {
        val rows = LaunchTiming.rows(parsedFixture().launches, NOW, recentFor)
        assertEquals("8", LaunchTiming.spotlight(rows)?.launch?.id)
        assertEquals("16", LaunchTiming.spotlight(rows.filter { it.launch.id in setOf("15", "14", "16", "1") })?.launch?.id)
    }
}
