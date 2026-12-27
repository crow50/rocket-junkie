package app.rocketjunkie.ads

import android.content.ActivityNotFoundException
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
import app.rocketjunkie.settings.PrivacyChoicesOption
import app.rocketjunkie.settings.SettingsScreen
import app.rocketjunkie.theme.ThemeChoice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: which ids a build uses, how the SDK is kept from starting by itself, the Supporter flag, and the "Your privacy choices" row (#21, #170). */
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

    private fun settings(privacyChoices: PrivacyChoicesOption?) = composeRule.setContent {
        SettingsScreen(
            locationSaved = false, onLocation = {}, theme = ThemeChoice.SYSTEM, onTheme = {}, errorReports = null,
            about = AppAbout("2026-12-22 (3f9c2a1)") { null }, privacyPolicyUrl = null, onBack = {},
            privacyChoices = privacyChoices,
        )
    }

    // The three cases of #170: a form is required, a form is not required, and the Supporter pack has removed the ads.

    @Test
    fun whereGooglesFormIsRequiredTheRowOpensTheFormAndSaysSo() {
        assertEquals(PrivacyChoice.GOOGLE_FORM, privacyChoice(adsRemoved = false, formRequired = true))
        var opened = 0
        settings(PrivacyChoicesOption(PrivacyChoice.GOOGLE_FORM) { opened++; true })

        composeRule.onNodeWithText("Your privacy choices").performScrollTo().performClick()

        assertEquals(1, opened)
        composeRule.onNodeWithText("Opens Google's form", substring = true).assertExists()
        composeRule.onAllNodesWithText("Opens Android's ad settings", substring = true).assertCountEquals(0)
    }

    @Test
    fun elsewhereTheRowIsStillThereAndOpensAndroidsAdSettings() {
        assertEquals(PrivacyChoice.ANDROID_AD_SETTINGS, privacyChoice(adsRemoved = false, formRequired = false))
        var opened = 0
        settings(PrivacyChoicesOption(PrivacyChoice.ANDROID_AD_SETTINGS) { opened++; true })

        composeRule.onNodeWithText("Your privacy choices").performScrollTo().performClick()

        assertEquals(1, opened)
        composeRule.onNodeWithText("Opens Android's ad settings", substring = true).assertExists()
        composeRule.onAllNodesWithText("Opens Google's form", substring = true).assertCountEquals(0)
        // It opened, so there is nothing to explain.
        composeRule.onAllNodesWithText("would not open Android's ad settings", substring = true).assertCountEquals(0)
    }

    @Test
    fun whenAndroidsAdSettingsCannotBeOpenedAShortSheetSaysWhereToFindThem() {
        settings(PrivacyChoicesOption(PrivacyChoice.ANDROID_AD_SETTINGS) { false })

        composeRule.onNodeWithText("Your privacy choices").performScrollTo().performClick()

        composeRule.onNodeWithText("would not open Android's ad settings", substring = true).assertExists()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.onAllNodesWithText("would not open Android's ad settings", substring = true).assertCountEquals(0)
    }

    @Test
    fun aSupporterHasNoRowBecauseNoAdSdkRuns() {
        assertNull(privacyChoice(adsRemoved = true, formRequired = true))
        assertNull(privacyChoice(adsRemoved = true, formRequired = false))
        settings(null)

        composeRule.onAllNodesWithText("Your privacy choices").assertCountEquals(0)
        assertNotNull(context)
    }

    @Test
    fun androidsAdSettingsAreOpenedByTheGoogleSettingsAction() {
        val started = mutableListOf<String?>()

        assertTrue(AndroidAdSettings { started += it.action }.open())

        assertEquals(listOf("com.google.android.gms.settings.ADS_PRIVACY"), started)
    }

    @Test
    fun aPhoneWithoutThatPageGivesFalseInsteadOfFailing() {
        assertFalse(AndroidAdSettings { throw ActivityNotFoundException() }.open())
        assertFalse(AndroidAdSettings { throw SecurityException() }.open())
    }

    @Test
    fun aDebugBuildShowsNoAdUnlessAskedForAndAReleaseBuildAlwaysDoes() {
        // These tests are a debug build with no -P properties.
        assertTrue(BuildConfig.DEBUG)
        val gradle = java.io.File("build.gradle.kts").readText()
        val debug = gradle.substringAfter("buildTypes {").substringAfter("debug {").substringBefore("release {")
        val release = gradle.substringAfter("release {")
        assertTrue(debug, debug.contains("rocketjunkie.adsInDebug") && debug.contains("\"ADS_ENABLED\""))
        assertTrue(release, release.contains("buildConfigField(\"boolean\", \"ADS_ENABLED\", \"true\")"))
    }
}
