package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Seam: the category names the read API serves in `state` (#47). The Worker maps each Launch Library 2 status to one
 * (backend/test/launch-state.test.ts holds that table); the phone only reads the name.
 */
class LaunchStateTest {
    @Test
    fun everyCategoryTheWorkerServesIsRecognised() {
        val served = mapOf(
            "go" to LaunchState.GO,
            "to-be-confirmed" to LaunchState.TO_BE_CONFIRMED,
            "hold" to LaunchState.HOLD,
            "in-flight" to LaunchState.IN_FLIGHT,
            "success" to LaunchState.SUCCESS,
            "failure" to LaunchState.FAILURE,
            "scrubbed" to LaunchState.SCRUBBED,
            "unknown" to LaunchState.UNKNOWN,
        )
        for ((name, state) in served) assertEquals(name, state, LaunchState.fromWire(name))
    }

    @Test
    fun aNameItDoesNotKnowIsNotACategory() {
        assertNull(LaunchState.fromWire("something-new"))
        assertNull(LaunchState.fromWire(null))
    }

    @Test
    fun onlyAnOutcomeIsOver() {
        assertEquals(
            setOf(LaunchState.SUCCESS, LaunchState.FAILURE, LaunchState.SCRUBBED),
            LaunchState.entries.filter { it.isOutcome }.toSet(),
        )
    }
}
