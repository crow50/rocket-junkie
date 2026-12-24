package app.rocketjunkie.visibility

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: the answers kept on the phone, what they tune, and the reset. A new store stands for a restart. */
@RunWith(RobolectricTestRunner::class)
class SightingStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun store() = SightingStore(SharedPreferencesSightingPersistence(context))

    @Test
    fun startsWithNoAnswersAndTheStartingThresholds() {
        assertTrue(store().sightings.value.isEmpty())
        assertEquals(VisibilityConfig.Default, store().config.value)
    }

    @Test
    fun answersTuneTheThresholdsAtOnce() {
        val store = store()

        store.answer("launch-1", SightingAnswer.Saw)

        assertEquals(5, store.config.value.tunedPercent)
        assertEquals(listOf(Sighting("launch-1", SightingAnswer.Saw)), store.sightings.value)
    }

    @Test
    fun answersAndTheirOrderSurviveARestart() {
        store().apply {
            answer("a", SightingAnswer.Saw)
            answer("b", SightingAnswer.DidNot)
            answer("c", SightingAnswer.Skipped)
        }

        val restarted = store()

        assertEquals(
            listOf(
                Sighting("a", SightingAnswer.Saw),
                Sighting("b", SightingAnswer.DidNot),
                Sighting("c", SightingAnswer.Skipped),
            ),
            restarted.sightings.value,
        )
        assertEquals(0, restarted.config.value.tunedPercent)
    }

    @Test
    fun theReasonForNotSeeingItSurvivesARestartAndOnlyDidntHasOne() {
        val store = store()
        store.answer("launch-1", SightingAnswer.DidNot, SightingReason.Clouds)
        store.answer("launch-2", SightingAnswer.Saw, SightingReason.TooFar)

        assertEquals(
            listOf(Sighting("launch-1", SightingAnswer.DidNot, SightingReason.Clouds), Sighting("launch-2", SightingAnswer.Saw)),
            store().sightings.value,
        )
        // Clouds moved no distance.
        assertEquals(5, store().config.value.tunedPercent)
    }

    @Test
    fun aLaunchCanOnlyBeAnsweredOnce() {
        val store = store()

        store.answer("a", SightingAnswer.Saw)
        store.answer("a", SightingAnswer.Saw)
        store.answer("a", SightingAnswer.DidNot)

        assertEquals(1, store.sightings.value.size)
        assertEquals(5, store.config.value.tunedPercent)
    }

    @Test
    fun resetRestoresTheStartingThresholdsAndClearsTheAnswers() {
        val store = store()
        repeat(4) { store.answer("launch-$it", SightingAnswer.Saw) }

        store.reset()

        assertEquals(VisibilityConfig.Default, store.config.value)
        assertTrue(store.sightings.value.isEmpty())
        assertTrue(store().sightings.value.isEmpty())
    }

    @Test
    fun aResetLaunchCanBeAskedAboutAgain() {
        val store = store()
        store.answer("a", SightingAnswer.Saw)
        store.reset()

        store.answer("a", SightingAnswer.DidNot)

        assertEquals(-5, store.config.value.tunedPercent)
    }
}
