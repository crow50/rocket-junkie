package app.rocketjunkie.ads

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.BuildConfig
import app.rocketjunkie.about.AppAbout
import app.rocketjunkie.settings.SettingsScreen
import app.rocketjunkie.theme.ThemeChoice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: which ids a build uses, how the SDK is kept from starting by itself, the Supporter flag, and the privacy options row (#21). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class AdsConfigTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val sampleApp = "ca-app-pub-3940256099942544~3347511713"
    private val sampleUnit = "ca-app-pub-3940256099942544/2247696110"
    private val realApp = "ca-app-pub-1473384609663010~7193618670"
    private val realUnit = "ca-app-pub-1473384609663010/9165175893"

    @Test
    fun aDebugBuildUsesGooglesSampleIdsSoNothingCountsAsAnImpressionOrAClick() {
        assertTrue(BuildConfig.DEBUG)
        assertEquals(sampleUnit, BuildConfig.ADMOB_NATIVE_UNIT_ID)
        val meta = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        assertEquals(sampleApp, meta.getString("com.google.android.gms.ads.APPLICATION_ID"))
        // The measurement start-up waits for the app to start the SDK.
        assertTrue(meta.getBoolean("com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT"))
    }

    @Test
    fun aReleaseBuildUsesTheRealIds_theBuildFileHoldsThemInOnePlace() {
        // The unit tests run the debug variant, so the release ids are read from the one place that sets them.
        val build = File("build.gradle.kts").takeIf { it.exists() } ?: File("app/build.gradle.kts")
        val text = build.readText()
        assertTrue(text.contains("val admobAppId = \"$realApp\""))
        assertTrue(text.contains("val admobNativeUnitId = \"$realUnit\""))
        val release = text.substringAfter("        release {").substringBefore("        }\n    }")
        assertTrue(release.contains("manifestPlaceholders[\"admobAppId\"] = admobAppId"))
        assertTrue(release.contains("ADMOB_NATIVE_UNIT_ID\", \"\\\"\$admobNativeUnitId\\\"\""))
        // And the real ids appear nowhere in the debug block.
        val debug = text.substringAfter("        debug {").substringBefore("        release {")
        assertFalse(debug.contains("admobNativeUnitId"))
        assertFalse(debug.contains("manifestPlaceholders[\"admobAppId\"] = admobAppId"))
        assertTrue(debug.contains("admobSampleNativeUnitId"))
    }

    @Test
    fun theSdksOwnStartUpProviderIsRemovedSoItStartsOnlyWhenTheAppStartsIt() {
        val providers = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PROVIDERS).providers.orEmpty()
        assertTrue(providers.none { it.name == "com.google.android.gms.ads.MobileAdsInitProvider" })
    }

    @Test
    fun theAdsAreNotRemovedUntilTheSupporterPackSaysSo() {
        val flag = SharedPreferencesAdsRemoved(context)
        assertFalse(flag.adsRemoved)
        flag.set(true)
        assertTrue(SharedPreferencesAdsRemoved(context).adsRemoved)
        flag.set(false)
        assertFalse(flag.adsRemoved)
    }

    @Test
    fun theAppDoesNotClaimToBeNonTracking() {
        // ADR-0002: with an ad network in the app, it must not say it never tracks. Checked over the words the app and its docs say.
        val claim = Regex("(?i)non-?tracking|no tracking|does(n't| not) track|never track|tracker-free|without tracking")
        val files = listOf("src/main/res/values/strings.xml", "../README.md").map { File(it).takeIf(File::exists) ?: File("app/$it") }.filter(File::exists)
        assertTrue(files.isNotEmpty())
        for (file in files) assertFalse("${file.path}: ${claim.find(file.readText())?.value}", claim.containsMatchIn(file.readText()))
    }

    @Test
    fun settingsOffersTheAdPrivacyOptionsOnlyWhereTheyAreRequired() {
        var opened = 0
        composeRule.setContent {
            SettingsScreen(
                locationSaved = false, onLocation = {}, theme = ThemeChoice.SYSTEM, onTheme = {}, errorReports = null,
                about = AppAbout("2026-12-22 (3f9c2a1)") { null }, privacyPolicyUrl = null, onBack = {},
                adPrivacyOptions = { opened++ },
            )
        }
        composeRule.onNodeWithText("Ad privacy options").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun settingsHasNoAdPrivacyRowWhereTheyAreNot() {
        composeRule.setContent {
            SettingsScreen(
                locationSaved = false, onLocation = {}, theme = ThemeChoice.SYSTEM, onTheme = {}, errorReports = null,
                about = AppAbout("2026-12-22 (3f9c2a1)") { null }, privacyPolicyUrl = null, onBack = {},
            )
        }
        composeRule.onAllNodesWithText("Ad privacy options").assertCountEquals(0)
        assertNotNull(context)
    }
}
