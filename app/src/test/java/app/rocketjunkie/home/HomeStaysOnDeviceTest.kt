package app.rocketjunkie.home

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: what the installed app asks Android for (merged manifest). Home needs only a coarse
 * location, and must not leave the device through Android's cloud backup.
 */
@RunWith(RobolectricTestRunner::class)
class HomeStaysOnDeviceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun requestedPermissions(): List<String> =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toList().orEmpty()

    @Test
    fun asksForCoarseLocationOnly() {
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in requestedPermissions())
        assertFalse(Manifest.permission.ACCESS_FINE_LOCATION in requestedPermissions())
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in requestedPermissions())
    }

    @Test
    fun appDataIsNotBackedUpToTheCloud() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }
}
