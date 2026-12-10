package app.rocketjunkie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: how the installed app identifies itself to Android (merged manifest + resources).
 * The package name becomes permanent once published on Google Play, so a change must be deliberate.
 */
@RunWith(RobolectricTestRunner::class)
class AppIdentityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun applicationIdIsTheAgreedPlaceholder() {
        assertEquals("app.rocketjunkie", context.packageName)
    }

    @Test
    fun launcherLabelIsRocketJunkie() {
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        assertEquals("Rocket Junkie", label)
    }

    @Test
    fun appHasALauncherEntryThatOpensMainActivity() {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("no launcher activity declared", launchIntent)
        assertEquals(MainActivity::class.java.name, launchIntent!!.component!!.className)
    }
}
