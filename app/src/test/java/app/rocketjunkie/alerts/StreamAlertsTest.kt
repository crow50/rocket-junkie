package app.rocketjunkie.alerts

import app.rocketjunkie.launchlist.MutableClock
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: what the phone does when the backend says a followed Launch's webcast went live or ended (#19),
 * observed through fake push data messages, a fake read API, a fake clock and a fake [AlertScheduler].
 */
class StreamAlertsTest {
    private val scheduler = FakeAlertScheduler()
    private val follows = FakeFollows("7")
    private val streams = FakeStreams()
    private val ledger = InMemoryStreamLedger()
    private val clock = MutableClock(Instant.parse("2027-03-05T12:00:00Z"))
    private var quiet = QuietHours.Never
    private val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { emptyList() }
    private fun push() = PushMessages(alerts, StreamAlerts(follows, streams, ledger, scheduler, { id, at -> quiet.isQuiet(id, at) }, clock))
    private var phone = push()

    private fun message(change: String, launchId: String = "7") = mapOf(
        "type" to "launch-update", "launchId" to launchId, "name" to "Falcon 9", "status" to "Go for Launch",
        "targetTime" to "2027-03-05T12:30:00Z", "targetTimePrecision" to "Minute", "change" to change,
    )

    private fun alertsPosted() = scheduler.posted.filter { it is StreamWentLive || it is StreamEnded }

    @Test
    fun aStreamGoingLiveAlertsOnceAndNotWhenItUpdatesAgain() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))

        phone.onMessage(message("stream-live"))
        phone.onMessage(message("stream-live"))
        phone.onMessage(message("target-time,stream-live"))

        assertEquals(listOf(StreamWentLive("7", "Falcon 9", "s1", "SpaceX webcast", matchedByUs = false)), alertsPosted())
    }

    @Test
    fun aMessageThatDoesNotSayAStreamChangedReadsNothing() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))

        phone.onMessage(message("status"))

        assertEquals(0, streams.reads)
        assertEquals(emptyList<ChangeAlert>(), alertsPosted())
    }

    @Test
    fun aLaunchThatIsNotFollowedAlertsNothingAndIsNotRead() {
        streams.byLaunch["8"] = listOf(apiStream("s1", live = true))

        phone.onMessage(message("stream-live", launchId = "8"))

        assertEquals(0, streams.reads)
        assertEquals(emptyList<ChangeAlert>(), alertsPosted())
    }

    @Test
    fun onlyANonHiddenYouTubeStreamAlerts() {
        streams.byLaunch["7"] = listOf(
            apiStream("hidden", live = true, hidden = true),
            apiStream("other", live = true, playbackKind = "other"),
            apiStream("unknown", live = true, playbackKind = null),
            apiStream("yt", live = true),
        )

        phone.onMessage(message("stream-live"))

        assertEquals(listOf("yt"), alertsPosted().map { (it as StreamWentLive).streamId })
    }

    @Test
    fun aStreamThatIsNotLiveYetAlertsNothing() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = false))

        phone.onMessage(message("stream-live"))

        assertEquals(emptyList<ChangeAlert>(), alertsPosted())
    }

    @Test
    fun aThirdPartyStreamWeMatchedIsLabelledAsOurs() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true, derived = true))

        phone.onMessage(message("stream-live"))

        assertEquals(true, (alertsPosted().single() as StreamWentLive).matchedByUs)
    }

    @Test
    fun severalStreamsGoingLiveTogetherShowTheBestRankedAndNoneAlertsAgain() {
        streams.byLaunch["7"] = listOf(apiStream("first", live = true), apiStream("second", live = true))

        phone.onMessage(message("stream-live"))
        phone.onMessage(message("stream-live"))

        assertEquals(listOf("first"), alertsPosted().map { (it as StreamWentLive).streamId })
    }

    @Test
    fun aStreamEndingAlertsOnceAfterItWasToldAsLive() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        phone.onMessage(message("stream-live"))
        streams.byLaunch["7"] = listOf(apiStream("s1", live = false))

        phone.onMessage(message("stream-ended"))
        phone.onMessage(message("stream-ended"))

        assertEquals(
            listOf(StreamWentLive("7", "Falcon 9", "s1", "SpaceX webcast", false), StreamEnded("7", "Falcon 9", "s1", "SpaceX webcast")),
            alertsPosted(),
        )
    }

    @Test
    fun aStreamNeverToldAsLiveHasNoEndToTellOf() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = false))

        phone.onMessage(message("stream-ended"))

        assertEquals(emptyList<ChangeAlert>(), alertsPosted())
    }

    @Test
    fun theSameStreamGoingLiveAgainAfterADropAlertsNeitherLiveNorEndAgain() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        phone.onMessage(message("stream-live"))
        streams.byLaunch["7"] = listOf(apiStream("s1", live = false))
        phone.onMessage(message("stream-ended"))
        val before = alertsPosted().size

        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        phone.onMessage(message("stream-live"))
        streams.byLaunch["7"] = listOf(apiStream("s1", live = false))
        phone.onMessage(message("stream-ended"))

        assertEquals(before, alertsPosted().size)
    }

    @Test
    fun aStreamThatIsWithdrawnWhileLiveEnds() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        phone.onMessage(message("stream-live"))
        streams.byLaunch["7"] = emptyList()

        phone.onMessage(message("stream-ended"))

        assertEquals(StreamEnded("7", "Falcon 9", "s1", null), alertsPosted().last())
    }

    @Test
    fun aNewStreamGoingLiveWhileAnotherEndedIsTheNews() {
        streams.byLaunch["7"] = listOf(apiStream("a", live = true), apiStream("b"))
        phone.onMessage(message("stream-live"))
        streams.byLaunch["7"] = listOf(apiStream("a"), apiStream("b", live = true))

        phone.onMessage(message("stream-live"))

        assertEquals(listOf("a", "b"), alertsPosted().map { (it as StreamWentLive).streamId })
    }

    @Test
    fun quietHoursSuppressItAndDoNotHoldItForLater() {
        quiet = QuietHours { _, at -> at.isBefore(Instant.parse("2027-03-05T13:00:00Z")) }
        phone = push()
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))

        phone.onMessage(message("stream-live"))
        clock.now = Instant.parse("2027-03-05T14:00:00Z")
        phone.onMessage(message("stream-live"))
        streams.byLaunch["7"] = listOf(apiStream("s1", live = false))
        phone.onMessage(message("stream-ended"))

        // Not announced when it ended outside quiet hours either: it was never told of as live.
        assertEquals(emptyList<ChangeAlert>(), alertsPosted())
    }

    @Test
    fun aVisibleLaunchOverridesQuietHours() {
        // Quiet hours as #39 will give them: everything is held except a Launch that can be seen.
        quiet = QuietHours { id, _ -> id != "7" }
        phone = push()
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        follows.ids += "8"
        streams.byLaunch["8"] = listOf(apiStream("s2", live = true))

        phone.onMessage(message("stream-live"))
        phone.onMessage(message("stream-live", launchId = "8"))

        assertEquals(listOf("7"), alertsPosted().map { it.launchId })
    }

    @Test
    fun aStreamReadThatFailsDoesNothingAndTheNextOneStillAlerts() {
        streams.byLaunch["7"] = null
        phone.onMessage(message("stream-live"))
        assertEquals(emptyList<ChangeAlert>(), alertsPosted())

        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        phone.onMessage(message("stream-live"))

        assertEquals(1, alertsPosted().size)
    }

    @Test
    fun whatWasToldOfSurvivesARestartOfTheApp() {
        streams.byLaunch["7"] = listOf(apiStream("s1", live = true))
        phone.onMessage(message("stream-live"))

        // A new process with the same stored ledger.
        phone = push()
        phone.onMessage(message("stream-live"))

        assertEquals(1, alertsPosted().size)
    }
}
