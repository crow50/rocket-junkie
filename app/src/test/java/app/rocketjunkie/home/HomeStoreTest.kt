package app.rocketjunkie.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.visibility.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: Home as the user sets it, kept on the device only. */
@RunWith(RobolectricTestRunner::class)
class HomeStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun noHomeUntilTheUserSetsOne() {
        assertNull(HomeStore(context).home())
    }

    @Test
    fun homeSetManuallyIsStillThereAfterARestart() {
        HomeStore(context).setHome(GeoPoint(28.39, -80.6))

        assertEquals(GeoPoint(28.39, -80.6), HomeStore(context).home())
    }

    @Test
    fun clearedHomeIsGone() {
        HomeStore(context).setHome(GeoPoint(28.39, -80.6))

        HomeStore(context).clear()

        assertNull(HomeStore(context).home())
    }

    @Test
    fun whoeverIsWatchingHearsOfAChange() {
        val store = HomeStore(context)

        store.setHome(GeoPoint(28.39, -80.6))
        assertEquals(GeoPoint(28.39, -80.6), store.updates.value)

        store.clear()
        assertNull(store.updates.value)
    }

    @Test
    fun coordinatesOffTheGlobeAreRejectedAndHomeIsKept() {
        val store = HomeStore(context)
        store.setHome(GeoPoint(28.39, -80.6))

        for (bad in listOf(GeoPoint(90.5, 0.0), GeoPoint(-91.0, 0.0), GeoPoint(0.0, 180.5), GeoPoint(0.0, -181.0), GeoPoint(Double.NaN, 0.0))) {
            assertThrows(bad.toString(), IllegalArgumentException::class.java) { store.setHome(bad) }
        }
        assertEquals(GeoPoint(28.39, -80.6), HomeStore(context).home())
    }
}
