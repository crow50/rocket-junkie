package app.rocketjunkie.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: [LaunchAlerts] with the phone's own [LaunchMemory]. Each data message may arrive in a fresh
 * process, so what was seen before must survive one; a new [LaunchAlerts] stands for a restart.
 */
@RunWith(RobolectricTestRunner::class)
class LaunchAlertsAcrossRestartsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scheduler = FakeAlertScheduler()

    private fun freshProcess() = LaunchAlerts(
        FakeFollows("l-42"),
        scheduler,
        SharedPreferencesLaunchMemory(context),
    ) { listOf(Duration.ofHours(1)) }

    private fun update(status: String) =
        LaunchUpdate("l-42", "Falcon 9 | Starlink 12-3", status, Instant.parse("2027-03-05T12:00:00Z"), "Second")

    @Test
    fun changeIsAlertedOnceEvenWhenEachMessageArrivesInANewProcess() {
        freshProcess().onUpdate(update("To Be Confirmed"))
        freshProcess().onUpdate(update("Go for Launch"))
        freshProcess().onUpdate(update("Go for Launch"))

        assertEquals(
            listOf(StatusChanged("l-42", "Falcon 9 | Starlink 12-3", from = "To Be Confirmed", to = "Go for Launch")),
            scheduler.posted,
        )
    }

    @Test
    fun aLaunchUnfollowedSinceTheLastProcessHasItsRemindersCancelled() {
        freshProcess().sync(listOf(update("Go for Launch")))
        LaunchAlerts(FakeFollows(), scheduler, SharedPreferencesLaunchMemory(context)) { listOf(Duration.ofHours(1)) }
            .sync(listOf(update("Go for Launch")))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("l-42"))
        assertEquals(emptySet<String>(), SharedPreferencesLaunchMemory(context).rememberedIds())
    }
}
