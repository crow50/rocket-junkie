package app.rocketjunkie.alerts

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: what the phone does with a push data message, which is what the Firebase service will call.
 * Observed through a fake [AlertScheduler].
 */
class PushMessagesTest {
    private val scheduler = FakeAlertScheduler()
    private val follows = FakeFollows("7")
    private val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
    private val push = PushMessages(alerts)

    private fun message(status: String = "Go for Launch", time: String = "2027-03-05T12:00:00Z") = mapOf(
        "type" to "launch-update", "launchId" to "7", "name" to "Falcon 9", "status" to status,
        "targetTime" to time, "targetTimePrecision" to "Minute", "change" to "status",
    )

    @Test
    fun aMessageAboutAFollowedLaunchSetsItsRemindersAndTellsOfChangesOnce() {
        push.onMessage(message())
        push.onMessage(message(status = "On Hold"))
        push.onMessage(message(status = "On Hold"))

        assertEquals(setOf(Instant.parse("2027-03-05T11:50:00Z")), scheduler.pendingReminders("7").map { it.at }.toSet())
        assertEquals(listOf(StatusChanged("7", "Falcon 9", from = "Go for Launch", to = "On Hold")), scheduler.posted)
    }

    @Test
    fun aReadableMessageIsCountedAsReceivedAndOneThatCannotBeReadIsNot() {
        var received = 0
        val counting = PushMessages(alerts) { received++ }

        counting.onMessage(message())
        counting.onMessage(mapOf("type" to "launch-update", "launchId" to "7")) // no name or status
        counting.onMessage(mapOf("type" to "something-else"))
        counting.onMessage(message(status = "On Hold"))

        assertEquals(2, received)
    }

    @Test
    fun aMessageIsRememberedAsNewerThanAListReadBeforeIt() {
        alerts.sync(listOf(LaunchUpdate("7", "Falcon 9", "Go for Launch", Instant.parse("2027-03-05T12:00:00Z"), "Minute")), asOf = Instant.EPOCH)
        push.onMessage(message(time = "2027-03-06T12:00:00Z"))
        val announced = scheduler.posted.size

        alerts.sync(listOf(LaunchUpdate("7", "Falcon 9", "Go for Launch", Instant.parse("2027-03-05T12:00:00Z"), "Minute")), asOf = Instant.EPOCH)

        assertEquals(announced, scheduler.posted.size)
    }

    @Test
    fun aMessageAboutALaunchNotFollowedDoesNothing() {
        PushMessages(LaunchAlerts(FakeFollows(), scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }).onMessage(message())

        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("7"))
    }

    @Test
    fun aMessageThatIsNotAboutALaunchIsIgnored() {
        push.onMessage(mapOf("type" to "something-else", "launchId" to "7"))
        push.onMessage(emptyMap())

        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }
}
