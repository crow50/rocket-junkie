package app.rocketjunkie.alerts

import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #102: a Follow carries to the next try of a scrubbed Launch, so the reminders for it are set without following again. */
class FollowCarriesToNextTryTest {
    private val scheduler = FakeAlertScheduler()
    private val follows = FollowStore(InMemoryFollowPersistence())
    private val points = listOf(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10))
    private val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { points }

    private fun update(id: String, at: String, previous: String? = null, status: String = "Go for Launch") =
        LaunchUpdate(id, "Falcon 9 | Starlink 12-3", status, Instant.parse(at), "Second", false, previous)

    private val first = update("try-1", "2027-03-05T12:00:00Z")
    private val second = update("try-2", "2027-03-06T12:00:00Z", previous = "try-1")
    private val third = update("try-3", "2027-03-07T12:00:00Z", previous = "try-2")

    @Test
    fun theNextTryIsFollowedAndItsRemindersAreSetWhileTheScrubbedOnesAreCancelled() {
        follows.follow("try-1")
        alerts.sync(listOf(first))
        alerts.sync(listOf(second))

        assertTrue(follows.isFollowed("try-2"))
        assertEquals(3, scheduler.pendingReminders("try-2").size)
        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("try-1"))
        assertEquals(
            listOf(StatusChanged("try-1", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "Scrubbed", followingNextTry = true)),
            scheduler.posted,
        )
    }

    @Test
    fun aChainOfTriesListedTogetherCarriesThroughAll() {
        follows.follow("try-1")
        alerts.sync(listOf(first))
        alerts.sync(listOf(third, second))

        assertTrue(follows.isFollowed("try-2"))
        assertTrue(follows.isFollowed("try-3"))
        assertEquals(3, scheduler.pendingReminders("try-3").size)
    }

    @Test
    fun aLaunchTheUserUnfollowedDoesNotCarry() {
        follows.follow("try-1")
        alerts.sync(listOf(first))
        follows.unfollow("try-1")
        alerts.sync(listOf(second))

        assertFalse(follows.isFollowed("try-2"))
        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("try-2"))
    }

    @Test
    fun aNextTryTheUserUnfollowedIsNotFollowedAgainByTheNextSync() {
        follows.follow("try-1")
        alerts.sync(listOf(first))
        alerts.sync(listOf(second))
        follows.unfollow("try-2")
        alerts.sync(listOf(second))

        assertFalse(follows.isFollowed("try-2"))
    }

    @Test
    fun carryingOverIsOnceAndNeverUnfollowsAnything() {
        follows.follow("try-1")
        assertTrue(follows.carryOver("try-1", "try-2"))
        assertFalse(follows.carryOver("try-1", "try-2"))
        assertTrue(follows.isFollowed("try-1"))
        assertFalse(follows.carryOver("unfollowed", "x"))
        assertEquals(setOf("try-1", "try-2"), follows.followed.value)
    }
}
