package app.rocketjunkie.follow

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.Visibility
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
        assertEquals(Visibility.Possible, visibilityAtHome(launch(), home))
    }

    @Test
    fun aFarAwayLaunchIsUnlikely() {
        assertEquals(Visibility.Unlikely, visibilityAtHome(launch(position = GeoPoint(34.6, -120.6)), home))
    }

    @Test
    fun aLaunchWithoutAKnownHourHasNoVisibility() {
        assertEquals(null, visibilityAtHome(launch(precision = "Day", timeTbd = true), home))
        assertEquals(null, visibilityAtHome(launch(precision = "Month", dateTbd = true), home))
        // The API's own flags win even when the precision looks fine.
        assertEquals(null, visibilityAtHome(launch(dateTbd = true), home))
        assertEquals(null, visibilityAtHome(launch(timeTbd = true), home))
        assertEquals(null, visibilityAtHome(launch(targetTime = null), home))
    }

    @Test
    fun noHomeOrNoPadPositionMeansNoVisibility() {
        assertEquals(null, visibilityAtHome(launch(), null))
        assertEquals(null, visibilityAtHome(launch(position = null), home))
    }

    @Test
    fun aLaunchWhoseTryIsOverIsNotOneToFollow() {
        assertEquals(null, visibilityAtHome(launch(state = LaunchState.SUCCESS), home))
        assertEquals(null, visibilityAtHome(launch(state = LaunchState.FAILURE), home))
        assertEquals(null, visibilityAtHome(launch(state = LaunchState.SCRUBBED), home))
        assertEquals(null, visibilityAtHome(launch(overdue = true), home))
    }

    @Test
    fun theListIsMappedById() {
        val visibilities = visibilitiesAtHome(listOf(launch("a"), launch("b", precision = "Day", timeTbd = true)), home)
        assertEquals(mapOf("a" to Visibility.Possible, "b" to null), visibilities)
    }
}
