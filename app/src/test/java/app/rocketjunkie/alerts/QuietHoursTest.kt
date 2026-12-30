package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.launchlist.MutableClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Seam: which alerts quiet hours (#39) hold, and when they are shown. The window is 22:00 to 07:00 unless said. */
@RunWith(RobolectricTestRunner::class)
class QuietHoursTest {
    private val newYork = ZoneId.of("America/New_York")
    private val london = ZoneId.of("Europe/London")
    private val settings = QuietHoursSettings()

    // January, so New York is UTC-5 and London is UTC+0.
    private fun at(utc: String) = Instant.parse("2027-01-15T${utc}Z")

    private fun heldUntil(utc: String, zone: ZoneId = newYork, s: QuietHoursSettings = settings) = s.heldUntil(at(utc), zone)?.toString()

    @Test
    fun anAlertOutsideTheWindowIsNotHeld() {
        assertNull(heldUntil("17:00:00")) // noon in New York
        assertNull(heldUntil("12:00:00")) // 07:00 sharp in New York: the window has just ended
    }

    @Test
    fun aWindowAcrossMidnightHoldsBothSidesOfItUntilTheNextMorning() {
        // 23:30 and 03:00 in New York are both held to 07:00 (12:00Z) on the 15th; 22:00 sharp, the start, is inside.
        assertEquals("2027-01-15T12:00:00Z", heldUntil("04:30:00")) // 23:30 on the 14th
        assertEquals("2027-01-15T12:00:00Z", heldUntil("08:00:00")) // 03:00 on the 15th
        assertEquals("2027-01-15T12:00:00Z", heldUntil("03:00:00")) // 22:00 on the 14th
        // 22:00 on the 15th is held to the 16th.
        assertEquals("2027-01-16T12:00:00Z", settings.heldUntil(Instant.parse("2027-01-16T03:00:00Z"), newYork)?.toString())
    }

    @Test
    fun aWindowThatDoesNotCrossMidnightHoldsOnlyInsideIt() {
        val nap = settings.copy(start = LocalTime.of(13, 0), end = LocalTime.of(15, 0))
        assertEquals("2027-01-15T20:00:00Z", heldUntil("19:00:00", s = nap)) // 14:00 in New York
        assertNull(heldUntil("20:00:00", s = nap))
        assertNull(heldUntil("17:59:00", s = nap))
    }

    @Test
    fun theWindowIsInThePhonesZoneSoATravellerGetsTheirOwnNight() {
        // The same moment, 23:00Z: evening in New York would be 18:00, but it is 23:00 in London.
        assertNull(heldUntil("23:00:00", newYork))
        assertEquals("2027-01-16T07:00:00Z", heldUntil("23:00:00", london))
    }

    @Test
    fun aSwitchedOffOrEmptyWindowHoldsNothing() {
        assertNull(heldUntil("04:30:00", s = settings.copy(enabled = false)))
        assertNull(heldUntil("04:30:00", s = settings.copy(start = LocalTime.of(7, 0), end = LocalTime.of(7, 0))))
    }

    @Test
    fun theVisibleOverrideLetsALikelyOrPossibleLaunchThroughUnlessItIsSwitchedOff() {
        val store = object : QuietHoursStore {
            var current = settings
            override fun settings() = current
            override fun save(settings: QuietHoursSettings) { current = settings }
        }
        val gate = QuietHoursGate(store, { newYork }) { it == "visible" }
        val night = at("04:30:00")

        assertNull(gate.heldUntil("visible", night))
        assertEquals(at("12:00:00"), gate.heldUntil("dark", night))

        store.current = settings.copy(visibleOverride = false)
        assertEquals(at("12:00:00"), gate.heldUntil("visible", night))
    }

    // The scheduler: what is held, what is dropped, what survives a restart.

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val clock = MutableClock(at("04:30:00")) // 23:30 in New York
    private val gate = QuietHoursGate(
        object : QuietHoursStore {
            override fun settings() = settings
            override fun save(settings: QuietHoursSettings) {}
        },
        { newYork },
    ) { it == "visible" }
    private val scheduler = NotificationAlertScheduler(context, newYork, clock, FakeExactAlarmSetup(allowed = true), gate)

    private fun hold(launchId: String) =
        scheduler.post(StatusChanged(launchId, "Falcon 9", from = "Go for Launch", to = "On Hold"))

    @Test
    fun anAlertInsideQuietHoursIsHeldAndShownWhenTheyEnd() {
        hold("dark")

        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertEquals(at("12:00:00").toEpochMilli(), alarm.triggerAtMs)

        // The alarm goes off: the held alert is shown, once.
        scheduler.showHeld("dark|status_changes|${"Status: On Hold (was Go for Launch)".hashCode()}")
        assertEquals("Status: On Hold (was Go for Launch)", shadowOf(notifications).allNotifications.single().extras.getString("android.text"))
    }

    @Test
    fun aLaunchThatCouldBeSeenAlertsAtOnce() {
        hold("visible")

        assertEquals(1, shadowOf(notifications).allNotifications.size)
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test
    fun aReminderQuietHoursWouldHoldPastLiftoffIsDroppedButAnEarlierOneIsHeld() {
        val due = clock.instant().toEpochMilli()
        // Liftoff at 04:40Z, before the window ends at 12:00Z: dropped.
        scheduler.showReminder("dark", "Falcon 9", Duration.ofMinutes(10), dueAt = due)
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())

        // A reminder for a launch two days off is held until the window ends, 12:00Z.
        scheduler.showReminder("dark", "Falcon 9", Duration.ofHours(48), dueAt = due)
        assertEquals(at("12:00:00").toEpochMilli(), shadowOf(alarms).scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun heldAlertsAreSetAgainAfterARestartAndOneThatIsDueIsShownAtOnce() {
        hold("dark")
        shadowOf(alarms).scheduledAlarms.forEach { alarms.cancel(it.operation!!) } // a restart removes alarms
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())

        scheduler.rearmHeld()
        assertEquals(1, shadowOf(alarms).scheduledAlarms.size)
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())

        // The phone was off past the end of the window.
        clock.now = at("12:00:00").plusSeconds(60)
        scheduler.rearmHeld()
        assertEquals(1, shadowOf(notifications).allNotifications.size)
    }

    @Test
    fun streamLiveAndEndedAlertsAreDroppedDuringQuietHoursAndNeverHeldForMorning() {
        scheduler.post(StreamWentLive("dark", "Falcon 9", "s1", "SpaceX webcast", matchedByUs = false))
        scheduler.post(StreamEnded("dark", "Falcon 9", "s1", "SpaceX webcast"))

        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test
    fun aVisibleLaunchStreamLiveStillAlertsDuringQuietHours() {
        scheduler.post(StreamWentLive("visible", "Falcon 9", "s1", "SpaceX webcast", matchedByUs = false))

        assertEquals(1, shadowOf(notifications).allNotifications.size)
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }
}
