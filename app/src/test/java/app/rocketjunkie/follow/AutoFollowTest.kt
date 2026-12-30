package app.rocketjunkie.follow

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.Visibility
import app.rocketjunkie.visibility.VisibilitySnapshot
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** Seam: the Visibility the auto-follow rule is given for each Launch in the list. */
class AutoFollowTest {
    // Home and the pad are both on the Florida coast; the Launch is at night, so it is Likely if the sky is known.
    // Sky cover is not known yet (#16), so the estimate for a near, dark Launch is Possible.
    private val home = GeoPoint(28.4, -80.6)
    private val pad = GeoPoint(28.56, -80.58)
    private val night = Instant.parse("2026-12-12T03:15:00Z")

    private fun launch(
        id: String = "1",
        precision: String? = "Minute",
        dateTbd: Boolean = false,
        timeTbd: Boolean = false,
        position: GeoPoint? = pad,
        targetTime: Instant? = night,
        state: LaunchState = LaunchState.GO,
        overdue: Boolean = false,
    ) = ApiLaunch(
        id = id, name = "L$id", status = "Go for Launch", targetTime = targetTime, targetTimePrecision = precision,
        dateTbd = dateTbd, timeTbd = timeTbd, windowEnd = null, rocket = null, padName = null,
        state = state, overdue = overdue, padPosition = position,
    )

    @Test
    fun aNearbyLaunchAtAKnownTimeIsVisible() {
        assertEquals(Visibility.Possible, VisibilitySnapshot(home).visibilityOf(launch()))
    }

    @Test
    fun aFarAwayLaunchIsUnlikely() {
        assertEquals(Visibility.Unlikely, VisibilitySnapshot(home).visibilityOf(launch(position = GeoPoint(34.6, -120.6))))
    }

    @Test
    fun aLaunchWithoutAKnownHourHasNoVisibility() {
        val snapshot = VisibilitySnapshot(home)
        assertEquals(null, snapshot.visibilityOf(launch(precision = "Day", timeTbd = true)))
        assertEquals(null, snapshot.visibilityOf(launch(precision = "Month", dateTbd = true)))
        // The API's own flags win even when the precision looks fine.
        assertEquals(null, snapshot.visibilityOf(launch(dateTbd = true)))
        assertEquals(null, snapshot.visibilityOf(launch(timeTbd = true)))
        assertEquals(null, snapshot.visibilityOf(launch(targetTime = null)))
    }

    @Test
    fun noHomeOrNoPadPositionMeansNoVisibility() {
        assertEquals(null, VisibilitySnapshot(null).visibilityOf(launch()))
        assertEquals(null, VisibilitySnapshot(home).visibilityOf(launch(position = null)))
    }

    @Test
    fun aLaunchWhoseTryIsOverIsNotOneToFollow() {
        val snapshot = VisibilitySnapshot(home)
        assertEquals(null, snapshot.visibilityOf(launch(state = LaunchState.SUCCESS)))
        assertEquals(null, snapshot.visibilityOf(launch(state = LaunchState.FAILURE)))
        assertEquals(null, snapshot.visibilityOf(launch(state = LaunchState.SCRUBBED)))
        assertEquals(null, snapshot.visibilityOf(launch(overdue = true)))
    }

    @Test
    fun theListIsMappedById() {
        val visibilities = VisibilitySnapshot(home).visibilitiesOf(listOf(launch("a"), launch("b", precision = "Day", timeTbd = true)))
        assertEquals(mapOf("a" to Visibility.Possible, "b" to null), visibilities)
    }
}
