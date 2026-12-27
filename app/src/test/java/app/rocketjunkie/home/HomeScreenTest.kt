package app.rocketjunkie.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** Seam: the screen where the user sets Home (issue #15). Expected strings are literals. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class HomeScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var done = 0
    private val store by lazy { HomeStore(composeRule.activity) }

    private val usage = mutableListOf<UsageEvent>()

    private fun show() = composeRule.setContent {
        CompositionLocalProvider(LocalUsage provides { usage += it }) { HomeRoute(store, onDone = { done++ }) }
    }

    private fun type(field: String, text: String) {
        composeRule.onNodeWithText(field).performTextClearance()
        composeRule.onNodeWithText(field).performTextInput(text)
    }

    private fun enterCoordinates() {
        if (composeRule.onAllNodes(hasText("Latitude")).fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithText("Enter coordinates instead").performClick()
        }
    }

    private fun save(latitude: String, longitude: String) {
        enterCoordinates()
        type("Latitude", latitude)
        type("Longitude", longitude)
        composeRule.onNodeWithText("Save").performClick()
    }

    private val outOfRange = "Enter a latitude from -90 to 90 and a longitude from -180 to 180."

    @Test
    fun itSaysHomeStaysOnThePhone() {
        show()

        composeRule.onNodeWithText("It stays on this phone and is never sent to us.", substring = true).assertIsDisplayed()
    }

    @Test
    fun typedCoordinatesBecomeHome() {
        show()

        save("28.39", "-80.6")

        assertEquals(GeoPoint(28.39, -80.6), store.home())
        assertEquals(1, done)
    }

    @Test
    fun aDecimalCommaAndStraySpacesAreRead() {
        show()

        save(" 52,52 ", "13,405")

        assertEquals(GeoPoint(52.52, 13.405), store.home())
    }

    @Test
    fun whatIsNotAPlaceOnEarthIsRefusedAndNothingIsSaved() {
        show()

        for ((latitude, longitude) in listOf("91" to "0", "0" to "181", "north" to "0", "" to "")) {
            save(latitude, longitude)
            composeRule.onNodeWithText(outOfRange).assertIsDisplayed()
        }

        assertNull(store.home())
        assertEquals(0, done)
    }

    @Test
    fun aSavedHomeIsShownAndCanBeRemoved() {
        store.setHome(GeoPoint(28.39, -80.6))
        show()

        composeRule.onNodeWithText("Location saved").assertIsDisplayed()
        composeRule.onNodeWithText("28.39, -80.6").assertIsDisplayed()
        composeRule.onNodeWithText("Remove").performClick()
        // It asks first (#89), and says what stays.
        composeRule.onNodeWithText("Remove your Home?").assertIsDisplayed()
        composeRule.onNodeWithText("You'll keep following what you already follow.", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertNotNull(store.home())
        composeRule.onNodeWithText("Location saved").assertIsDisplayed()

        composeRule.onNodeWithText("Remove").performClick()
        composeRule.onNodeWithText("Remove Home").performClick()

        assertNull(store.home())
        composeRule.onAllNodes(hasText("28.39")).assertCountEquals(0)
        composeRule.onAllNodes(hasText("Location saved")).assertCountEquals(0)
    }

    @Test
    fun aPairPastedFromAMapsAppFillsBothFields() {
        show()
        enterCoordinates()

        composeRule.onNodeWithText("Latitude").performTextInput("28.3922, -80.6077")
        composeRule.onNodeWithText("Save").performClick()

        assertEquals(GeoPoint(28.3922, -80.6077), store.home())
    }

    @Test
    fun aPairTypedByHandKeepsEveryDigit() {
        show()
        enterCoordinates()

        for (key in "28.3922, -80.6077") composeRule.onNodeWithText("Latitude").performTextInput(key.toString())
        composeRule.onNodeWithText("Save").performClick()

        assertEquals(GeoPoint(28.3922, -80.6077), store.home())
    }

    private val locationManager
        get() = composeRule.activity.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun grantLocation() = shadowOf(composeRule.activity.application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun usePhoneLocation() = composeRule.onNodeWithText("Use this phone's location").performClick()

    private fun locationSwitchedOn(on: Boolean) = shadowOf(locationManager).setLocationEnabled(on)

    @Test
    fun withLocationSwitchedOffItSaysSoAndOpensTheSettings() {
        grantLocation()
        locationSwitchedOn(false)
        show()

        usePhoneLocation()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Location is turned off on this phone.").assertIsDisplayed()
        composeRule.onNodeWithText("Turn on location").performClick()
        assertEquals(Settings.ACTION_LOCATION_SOURCE_SETTINGS, shadowOf(composeRule.activity).nextStartedActivity.action)
    }

    /** The phone works out where it is, [age] ago. */
    private fun phoneIsAt(latitude: Double, longitude: Double, age: Duration = Duration.ZERO) =
        shadowOf(locationManager).simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).also {
                it.latitude = latitude
                it.longitude = longitude
                it.time = System.currentTimeMillis() - age.toMillis()
                it.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - age.toNanos()
            },
        )

    @Test
    fun thePhonesLocationBecomesHome() {
        grantLocation()
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        show()

        usePhoneLocation()
        composeRule.onNodeWithText("Finding your location…").assertIsDisplayed()
        composeRule.runOnUiThread { phoneIsAt(28.39, -80.6) }
        composeRule.waitForIdle()

        assertEquals(GeoPoint(28.39, -80.6), store.home())
        assertEquals(1, done)
    }

    @Test
    fun howHomeWasSetIsCountedTypedOrFromThePhoneWithTheWait() {
        show()
        save("28.5", "-80.6")
        assertEquals(listOf(UsageEvent.HomeSetTyped), usage)
    }

    @Test
    fun theFixFromThePhoneIsCountedByHowLongTheWaitWas() {
        grantLocation()
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        show()

        usePhoneLocation()
        composeRule.runOnUiThread { phoneIsAt(28.39, -80.6) }
        composeRule.waitForIdle()

        // The fake fix arrives at once, so the wait is the shortest kind. Never where.
        assertEquals(listOf(UsageEvent.HomeSetPhoneUnder5s), usage)
    }

    @Test
    fun whileLookingItSaysHowLongItMayTakeAndYouMayGoBack() {
        grantLocation()
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        show()

        usePhoneLocation()

        composeRule.onNodeWithText("Finding your location…").assertIsDisplayed()
        composeRule.onNodeWithText("This can take up to 30 seconds", substring = true).assertIsDisplayed()
        assertNull(store.home())
    }

    @Test
    fun whereThePhoneRecentlyWasIsHomeAtOnceAndAFreshFixRefinesIt() {
        grantLocation()
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        ShadowSystemClock.advanceBy(Duration.ofDays(1))
        phoneIsAt(28.0, -80.0, age = Duration.ofMinutes(10))
        show()

        usePhoneLocation()
        composeRule.waitForIdle()

        assertEquals(GeoPoint(28.0, -80.0), store.home())
        assertEquals(0, done)
        composeRule.onNodeWithText("Refining it with a fresh fix", substring = true).assertIsDisplayed()

        composeRule.runOnUiThread { phoneIsAt(28.39, -80.6) }
        composeRule.waitForIdle()

        assertEquals(GeoPoint(28.39, -80.6), store.home())
        assertEquals(1, done)
    }

    @Test
    fun whereThePhoneWasHoursAgoIsNotTakenAsHome() {
        grantLocation()
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        ShadowSystemClock.advanceBy(Duration.ofDays(1))
        phoneIsAt(51.5, -0.12, age = Duration.ofHours(5))
        show()

        usePhoneLocation()
        composeRule.waitForIdle()
        assertNull(store.home())
        composeRule.runOnUiThread { phoneIsAt(28.39, -80.6) }
        composeRule.waitForIdle()

        assertEquals(GeoPoint(28.39, -80.6), store.home())
    }

    @Test
    fun withNoLocationToBeHadItSaysSo() {
        grantLocation()
        locationSwitchedOn(true)
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
            .forEach { shadowOf(locationManager).setProviderEnabled(it, false) }
        show()

        usePhoneLocation()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Your phone couldn't work out where it is.", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("turning on location accuracy usually helps", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Open location settings").performClick()
        assertEquals(Settings.ACTION_LOCATION_SOURCE_SETTINGS, shadowOf(composeRule.activity).nextStartedActivity.action)
        composeRule.onNodeWithText("Latitude").assertIsDisplayed()
        assertNull(store.home())
    }

    @Test
    fun aRefusedPermissionLeavesTheTypedWayIn() {
        show()

        usePhoneLocation()
        composeRule.waitForIdle()
        val asked = shadowOf(composeRule.activity).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.ACCESS_COARSE_LOCATION), asked.requestedPermissions.toList())
        composeRule.runOnUiThread {
            // The app asks through the Activity Result API. Robolectric has no permission dialog, so the test hands
            // the refusal to the framework callback that feeds that API's registry; the callback is deprecated.
            @Suppress("DEPRECATION")
            composeRule.activity.onRequestPermissionsResult(
                asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED),
            )
        }

        composeRule.onNodeWithText("Location permission is off.").assertIsDisplayed()
        composeRule.onNodeWithText("Latitude").assertIsDisplayed()
        assertNull(store.home())
    }
}
