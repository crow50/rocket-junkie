package app.rocketjunkie.ads

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** What the "Your privacy choices" row in Settings opens (#170). */
enum class PrivacyChoice {
    /** Google's privacy options form: where Google's consent flow says one is required (the EEA, and the US states that require one). */
    GOOGLE_FORM,

    /** Android's own ad settings: everywhere else, where the form cannot be opened. */
    ANDROID_AD_SETTINGS,
}

/**
 * The row's action, or null for no row. Everyone has the row, so a person anywhere can reach a choice about ads, except
 * a Supporter, whose purchase removed the ads: no ad SDK runs for them, so there is nothing to choose.
 *
 * Google's form ([AdConsent.showPrivacyOptions]) only works where its consent flow says one is required; elsewhere it
 * does nothing, so the row opens Android's ad settings instead.
 */
fun privacyChoice(adsRemoved: Boolean, formRequired: Boolean): PrivacyChoice? = when {
    adsRemoved -> null
    formRequired -> PrivacyChoice.GOOGLE_FORM
    else -> PrivacyChoice.ANDROID_AD_SETTINGS
}

/**
 * Opens Android's ad settings, where a person can reset or delete the advertising ID or opt out of ad personalisation: the
 * Google settings page for ads (Play services). False when this phone has no such page, and the row then says in words where it is.
 */
class AndroidAdSettings(private val start: (Intent) -> Unit) {
    constructor(context: Context) : this({ intent -> context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })

    fun open(): Boolean = try {
        start(Intent(ACTION))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    companion object {
        const val ACTION = "com.google.android.gms.settings.ADS_PRIVACY"
    }
}
