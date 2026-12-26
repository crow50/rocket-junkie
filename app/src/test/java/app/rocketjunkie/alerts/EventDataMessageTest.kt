package app.rocketjunkie.alerts

import app.rocketjunkie.events.EventAlerts
import java.io.File
import java.time.Duration
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: the Event message the backend sends and the phone reads (#116, docs/push.md). The file is the FCM request body the
 * backend's own test (backend/test/push-event-message.test.ts) builds, so a change to one side the other cannot read fails here.
 * Observed through the same fakes as the Launch messages.
 */
@RunWith(RobolectricTestRunner::class)
class EventDataMessageTest {
    private fun backendMessage(): Map<String, String> {
        // Gradle runs unit tests from the app module.
        val data = JSONObject(File("../backend/test/fixtures/push/event-update.json").readText()).getJSONObject("message").getJSONObject("data")
        return data.keys().asSequence().associateWith { data.getString(it) }
    }

    private val scheduler = FakeAlertScheduler()
    private val follows = FakeFollows("event:12")
    private val streams = FakeStreams()
    private val eventAlerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { EventAlerts.REMINDER_POINTS }
    private val eventStreamAlerts = StreamAlerts(follows, streams, InMemoryStreamLedger(), scheduler)
    private val launchScheduler = FakeAlertScheduler()
    private val launchAlerts = LaunchAlerts(FakeFollows("12"), launchScheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
    private val push = PushMessages(launchAlerts, eventAlerts = eventAlerts, eventStreamAlerts = eventStreamAlerts)

    @Test
    fun theAppReadsWhatTheBackendSends() {
        assertEquals(
            LaunchUpdate(
                launchId = "event:12", name = "US EVA-103", status = "Scheduled", targetTime = Instant.parse("2026-12-29T13:00:00Z"),
                targetTimePrecision = "Minute", noun = "Spacewalk",
            ),
            EventAlerts.fromDataMessage(backendMessage()),
        )
        assertEquals(setOf("date", "stream-live"), EventAlerts.changes(backendMessage()))
    }

    @Test
    fun aMessageAboutAFollowedEventSetsItsRemindersAndTellsOfAMovedDateOnce() {
        val data = backendMessage()
        push.onMessage(data)
        push.onMessage(data + ("date" to "2026-12-29T15:00:00Z"))
        push.onMessage(data + ("date" to "2026-12-29T15:00:00Z"))

        assertEquals(
            setOf(Instant.parse("2026-12-29T14:00:00Z"), Instant.parse("2026-12-29T14:50:00Z")),
            scheduler.pendingReminders("event:12").map { it.at }.toSet(),
        )
        assertEquals(
            listOf(TargetTimeChanged("event:12", "US EVA-103", Instant.parse("2026-12-29T13:00:00Z"), Instant.parse("2026-12-29T15:00:00Z"), "Spacewalk")),
            scheduler.posted,
        )
    }

    @Test
    fun aLaunchWithTheSameNumberIsNotTheEvent() {
        push.onMessage(backendMessage())
        assertTrue(launchScheduler.pendingReminders("12").isEmpty())
        assertTrue(launchScheduler.posted.isEmpty())
    }

    @Test
    fun aWebcastGoingLiveReadsTheEventsStreamsAndAlertsWithATapThatOpensItsPage() {
        streams.byLaunch["event:12"] = listOf(apiStream("s1", live = true))
        push.onMessage(backendMessage())

        assertEquals(listOf(StreamWentLive("event:12", "US EVA-103", "s1", "SpaceX webcast", false)), scheduler.posted.filterIsInstance<StreamWentLive>())
        assertEquals(1, streams.reads)
    }

    @Test
    fun aMessageAboutAnEventNotFollowedDoesNothingAndReadsNothing() {
        val other = PushMessages(
            launchAlerts,
            eventAlerts = LaunchAlerts(FakeFollows(), scheduler, InMemoryLaunchMemory()) { EventAlerts.REMINDER_POINTS },
            eventStreamAlerts = StreamAlerts(FakeFollows(), streams, InMemoryStreamLedger(), scheduler),
        )
        other.onMessage(backendMessage())
        assertTrue(scheduler.posted.isEmpty() && scheduler.pendingReminders("event:12").isEmpty())
        assertEquals(0, streams.reads)
    }

    @Test
    fun aTbdDateCancelsTheRemindersAndAnUnreadableMessageIsIgnoredAndNotCounted() {
        var received = 0
        val counting = PushMessages(launchAlerts, null, eventAlerts, eventStreamAlerts) { received++ }
        counting.onMessage(backendMessage())
        assertEquals(2, scheduler.pendingReminders("event:12").size)

        counting.onMessage(backendMessage() + ("date" to "") + ("datePrecision" to ""))
        assertTrue(scheduler.pendingReminders("event:12").isEmpty())

        counting.onMessage(backendMessage() + ("date" to "not a date"))
        counting.onMessage(mapOf("type" to "event-update", "name" to "No id"))
        assertNull(EventAlerts.fromDataMessage(mapOf("type" to "launch-update")))
        assertEquals(2, received)
    }
}
