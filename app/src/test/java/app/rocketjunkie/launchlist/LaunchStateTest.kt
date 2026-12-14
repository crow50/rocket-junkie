package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Seam: the status-to-state mapping, with its explicit unknown fallback. */
class LaunchStateTest {
    @Test
    fun everyKnownLl2StatusMapsToItsCategory() {
        val expected = mapOf(
            "Go for Launch" to LaunchState.GO,
            "To Be Confirmed" to LaunchState.TO_BE_CONFIRMED,
            "To Be Determined" to LaunchState.TO_BE_CONFIRMED,
            "On Hold" to LaunchState.HOLD,
            "Launch in Flight" to LaunchState.IN_FLIGHT,
            "Launch Successful" to LaunchState.SUCCESS,
            "Payload Deployed" to LaunchState.SUCCESS,
            "Launch Failure" to LaunchState.FAILURE,
            "Launch was a Partial Failure" to LaunchState.FAILURE,
        )
        for ((status, state) in expected) {
            assertEquals(status, state, LaunchState.fromStatus(status, scrubbed = false))
        }
    }

    @Test
    fun anUnseenStatusIsUnknown() {
        assertEquals(LaunchState.UNKNOWN, LaunchState.fromStatus("Payload Spinning Up", scrubbed = false))
        assertEquals(LaunchState.UNKNOWN, LaunchState.fromStatus(null, scrubbed = false))
    }

    @Test
    fun aScrubIsOursAndWinsOverWhateverLl2Says() {
        assertEquals(LaunchState.SCRUBBED, LaunchState.fromStatus("Go for Launch", scrubbed = true))
    }

    @Test
    fun theApisOwnStateNamesAreRecognisedAndAnythingElseIsNot() {
        assertEquals(LaunchState.TO_BE_CONFIRMED, LaunchState.fromWire("to-be-confirmed"))
        assertEquals(LaunchState.IN_FLIGHT, LaunchState.fromWire("in-flight"))
        assertNull(LaunchState.fromWire("something-new"))
        assertNull(LaunchState.fromWire(null))
    }
}
