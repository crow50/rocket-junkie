package app.rocketjunkie.push

import app.rocketjunkie.RocketJunkieApp
import app.rocketjunkie.alerts.FakeAlertScheduler
import app.rocketjunkie.alerts.FakeFollows
import app.rocketjunkie.alerts.InMemoryLaunchMemory
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.PushMessages
import app.rocketjunkie.alerts.StatusChanged
import com.google.firebase.messaging.RemoteMessage
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: a message FCM delivers to the service becomes alerts, through the app's [PushMessages]. */
@RunWith(RobolectricTestRunner::class)
@Config(application = PushTestApp::class)
class PushServiceTest {
    private fun message(status: String) = RemoteMessage.Builder("test@fcm.googleapis.com")
        .setData(
            mapOf(
                "type" to "launch-update", "launchId" to "7", "name" to "Falcon 9", "status" to status,
                "targetTime" to "2027-03-05T12:00:00Z", "targetTimePrecision" to "Minute", "change" to "status",
            ),
        )
        .build()

    @Test
    fun aDeliveredMessageGoesToTheAlertsOfAFollowedLaunch() {
        val service = Robolectric.buildService(PushService::class.java).create().get()

        service.onMessageReceived(message("Go for Launch"))
        service.onMessageReceived(message("On Hold"))
        service.onMessageReceived(message("On Hold"))

        assertEquals(
            listOf(StatusChanged("7", "Falcon 9", from = "Go for Launch", to = "On Hold")),
            PushTestApp.scheduler.posted,
        )
    }
}

/** The app with alerts that follow Launch 7 and report to a fake scheduler. */
class PushTestApp : RocketJunkieApp() {
    companion object {
        val scheduler = FakeAlertScheduler()
    }

    override val pushMessages: PushMessages by lazy {
        PushMessages(LaunchAlerts(FakeFollows("7"), scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) })
    }
}
