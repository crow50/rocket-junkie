package app.rocketjunkie.alerts

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.MainActivity
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Seam: what [NotificationAlertScheduler] puts on the phone. Observed through Robolectric's
 * notification manager, alarm manager and the intent a tap would start.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationAlertSchedulerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val scheduler = NotificationAlertScheduler(context, ZoneId.of("America/New_York"))

    @Test
    fun statusChangeIsShownOnTheStatusChannelAndOpensTheLaunch() {
        scheduler.post(StatusChanged("l-42", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "On Hold"))

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("status_changes", shown.channelId)
        assertEquals("Falcon 9 | Starlink 12-3", shown.extras.getString("android.title"))
        assertEquals("Status: On Hold (was Go for Launch)", shown.extras.getString("android.text"))

        val tap = shadowOf(shown.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, tap.component?.className)
        assertEquals("l-42", tap.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }

    @Test
    fun targetTimeChangeIsShownOnTheTimeChannelInTheUsersZoneAndOpensTheLaunch() {
        scheduler.post(
            TargetTimeChanged(
                "l-42",
                "Falcon 9 | Starlink 12-3",
                from = Instant.parse("2027-03-05T12:00:00Z"),
                to = Instant.parse("2027-03-06T15:30:00Z"),
            ),
        )

        val shown = shadowOf(notifications).allNotifications.single()
        assertEquals("time_changes", shown.channelId)
        assertEquals("Target time moved to Sat 6 Mar, 10:30 EST", shown.extras.getString("android.text"))
        assertEquals("l-42", shadowOf(shown.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_LAUNCH_ID))
    }
}
