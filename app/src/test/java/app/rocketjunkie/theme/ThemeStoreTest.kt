package app.rocketjunkie.theme

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: the theme the viewer chose, kept on the phone. */
@RunWith(RobolectricTestRunner::class)
class ThemeStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun followsTheSystemUntilTheViewerChooses() {
        assertEquals(ThemeChoice.SYSTEM, ThemeStore(context).choice())
    }

    @Test
    fun aChoiceIsStillThereAfterARestart() {
        ThemeStore(context).save(ThemeChoice.DARK)

        assertEquals(ThemeChoice.DARK, ThemeStore(context).choice())
    }

    @Test
    fun onlySystemLeavesItToThePhone() {
        assertEquals(listOf(true, false), listOf(true, false).map { ThemeChoice.SYSTEM.isDark(systemDark = it) })
        assertEquals(listOf(false, false), listOf(true, false).map { ThemeChoice.LIGHT.isDark(systemDark = it) })
        assertEquals(listOf(true, true), listOf(true, false).map { ThemeChoice.DARK.isDark(systemDark = it) })
    }
}
