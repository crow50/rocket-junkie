package app.rocketjunkie.alerts

import app.rocketjunkie.launch.Launch
import app.rocketjunkie.launch.Visibility
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: which alerts a followed Launch should produce, and when. Expected instants are worked out
 * by hand from the Target time, not recomputed with the planner's own arithmetic.
 */
class AlertPlannerTest {
    private val utc = ZoneId.of("UTC")
    private val settings = AlertSettings(
        quietStart = LocalTime.of(22, 0),
        quietEnd = LocalTime.of(7, 0),
        visibleLaunchesOverrideQuietHours = true,
        zone = utc,
    )

    // Target time 2027-01-10 15:00Z: daytime, so quiet hours don't interfere.
    private fun launch(
        precision: String? = "Second",
        visibility: Visibility? = Visibility.Likely,
        targetTime: String = "2027-01-10T15:00:00Z",
    ) = Launch("l1", "Falcon 9 | Starlink", Instant.parse(targetTime), precision, "Go for Launch", visibility)

    private val longBefore = Instant.parse("2027-01-09T12:00:00Z")

    @Test
    fun aFollowedLaunchGetsRemindersAnHourAndTenMinutesBeforeTargetTime() {
        val plan = AlertPlanner.remindersFor(launch(), settings, now = longBefore)

        assertEquals(
            listOf(Instant.parse("2027-01-10T14:00:00Z"), Instant.parse("2027-01-10T14:50:00Z")),
            plan.map { it.fireAt },
        )
    }

    @Test
    fun aLaunchWithOnlyADayOfPrecisionGetsNoAlerts() {
        assertEquals(emptyList<PlannedAlert>(), AlertPlanner.remindersFor(launch(precision = "Day"), settings, longBefore))
    }

    @Test
    fun aReminderAlreadyInThePastIsSkipped() {
        val twentyMinutesBefore = Instant.parse("2027-01-10T14:40:00Z")

        val plan = AlertPlanner.remindersFor(launch(), settings, now = twentyMinutesBefore)

        assertEquals(listOf(Instant.parse("2027-01-10T14:50:00Z")), plan.map { it.fireAt })
    }

    @Test
    fun remindersFallingInQuietHoursArePostedSilentlyForAnUnlikelyLaunch() {
        // Target 00:00Z, so reminders at 23:00Z and 23:50Z: inside 22:00-07:00.
        val plan = AlertPlanner.remindersFor(
            launch(visibility = Visibility.Unlikely, targetTime = "2027-01-11T00:00:00Z"),
            settings,
            now = longBefore,
        )

        assertEquals(listOf(true, true), plan.map { it.silent })
    }

    @Test
    fun aVisibleLaunchOverridesQuietHoursWhenTheToggleIsOn() {
        val plan = AlertPlanner.remindersFor(
            launch(visibility = Visibility.Possible, targetTime = "2027-01-11T00:00:00Z"),
            settings,
            now = longBefore,
        )

        assertEquals(listOf(false, false), plan.map { it.silent })
    }

    @Test
    fun aVisibleLaunchStaysSilentInQuietHoursWhenTheToggleIsOff() {
        val plan = AlertPlanner.remindersFor(
            launch(visibility = Visibility.Likely, targetTime = "2027-01-11T00:00:00Z"),
            settings.copy(visibleLaunchesOverrideQuietHours = false),
            now = longBefore,
        )

        assertEquals(listOf(true, true), plan.map { it.silent })
    }

    @Test
    fun aStatusChangeAlertsImmediately() {
        val before = launch()
        val after = before.copy(status = "Launch Successful")
        val now = Instant.parse("2027-01-10T15:05:00Z")

        val alerts = AlertPlanner.changesBetween(before, after, settings, now)

        assertEquals(listOf(PlannedAlert(AlertType.StatusChange, "l1", now)), alerts)
    }

    @Test
    fun aMovedTargetTimeAlertsImmediately() {
        val before = launch()
        val after = before.copy(targetTime = Instant.parse("2027-01-10T16:00:00Z"))
        val now = Instant.parse("2027-01-09T12:00:00Z")

        val alerts = AlertPlanner.changesBetween(before, after, settings, now)

        assertEquals(listOf(PlannedAlert(AlertType.TargetTimeChange, "l1", now)), alerts)
    }

    @Test
    fun noChangeAlertsForALaunchThatIsNowDateTbd() {
        val before = launch()
        val after = before.copy(targetTimePrecision = "Month", status = "To Be Determined")

        val alerts = AlertPlanner.changesBetween(before, after, settings, Instant.parse("2027-01-09T12:00:00Z"))

        assertEquals(emptyList<PlannedAlert>(), alerts)
    }

    @Test
    fun aChangeAlertInQuietHoursIsSilentForAnUnlikelyLaunchButNotForAVisibleOne() {
        val night = Instant.parse("2027-01-10T23:30:00Z")
        val unlikely = launch(visibility = Visibility.Unlikely)
        val visible = launch(visibility = Visibility.Likely)

        val quiet = AlertPlanner.changesBetween(unlikely, unlikely.copy(status = "Hold"), settings, night)
        val loud = AlertPlanner.changesBetween(visible, visible.copy(status = "Hold"), settings, night)

        assertEquals(listOf(true), quiet.map { it.silent })
        assertEquals(listOf(false), loud.map { it.silent })
    }
}
