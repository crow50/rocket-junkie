package app.rocketjunkie.events

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #200: the kinds ticked in the sheet are still there after the app restarts. */
@RunWith(RobolectricTestRunner::class)
class EventKindPreferencesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun nothingSavedMeansEveryKindAndASavedChoiceSurvivesANewStore() {
        assertNull(SharedPreferencesEventKinds(context).load())
        assertEquals(EventKind.DEFAULT, EventKindStore(SharedPreferencesEventKinds(context)).kinds.value)

        EventKindStore(SharedPreferencesEventKinds(context)).set(setOf(EventKind.SPACEWALK, EventKind.TEST))

        assertEquals(setOf(EventKind.SPACEWALK, EventKind.TEST), EventKindStore(SharedPreferencesEventKinds(context)).kinds.value)
    }

    @Test
    fun aKindNameNoLongerKnownIsLeftOut() {
        context.getSharedPreferences("event_kinds", Context.MODE_PRIVATE).edit().putStringSet("kinds", setOf("DOCKING", "TELEPORT")).apply()
        assertEquals(setOf(EventKind.DOCKING), SharedPreferencesEventKinds(context).load())
    }
}
