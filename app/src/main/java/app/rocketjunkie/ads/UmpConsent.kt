package app.rocketjunkie.ads

import android.app.Activity
import app.rocketjunkie.BuildConfig
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google's User Messaging Platform: asks Google whether this person needs a consent form (the EEA, and the US states that require
 * one), shows it if so, and says whether ads may be requested. A debug build can be made to behave as if in the EEA or a US state
 * (`-Procketjunkie.umpDebugGeography`), on a registered test phone (docs/ads.md).
 */
class UmpConsent(private val activity: Activity) : AdConsent {
    private val info: ConsentInformation = UserMessagingPlatform.getConsentInformation(activity)

    override suspend fun gather(): Boolean = suspendCancellableCoroutine { done ->
        val params = ConsentRequestParameters.Builder().apply {
            debugSettings()?.let { setConsentDebugSettings(it) }
        }.build()
        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    // Whether or not the form had an error, what was decided before still counts.
                    if (done.isActive) done.resume(info.canRequestAds())
                }
            },
            {
                // The update failed (offline, say): a choice made before still allows ads, none made does not.
                if (done.isActive) done.resume(info.canRequestAds())
            },
        )
    }

    override val privacyOptionsRequired: Boolean
        get() = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    override fun showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { }
    }

    /** Only a debug build with a test phone's id and a geography to pretend to be in. */
    private fun debugSettings(): ConsentDebugSettings? {
        val geography = when (BuildConfig.UMP_DEBUG_GEOGRAPHY) {
            "eea" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA
            "us-state" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_REGULATED_US_STATE
            "other" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_OTHER
            else -> return null
        }
        if (!BuildConfig.DEBUG) return null
        return ConsentDebugSettings.Builder(activity).apply {
            setDebugGeography(geography)
            if (BuildConfig.ADMOB_TEST_DEVICE_ID.isNotEmpty()) addTestDeviceHashedId(BuildConfig.ADMOB_TEST_DEVICE_ID)
        }.build()
    }
}
