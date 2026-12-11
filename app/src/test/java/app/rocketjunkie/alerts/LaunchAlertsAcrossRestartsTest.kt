package app.rocketjunkie.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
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
    private val clock = Clock.fixed(Instant.parse("2027-03-01T00:00:00Z"), ZoneOffset.UTC)

    private fun freshProcess() = LaunchAlerts(
        FakeFollows("l-42"),
        scheduler,
        SharedPreferencesLaunchMemory(context),
        clock,
        listOf(Duration.ofHours(1)),
    )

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
}
