package app.rocketjunkie.ads

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One ad as the list shows it (#21): a native advanced ad, drawn like a list row but marked "Ad". The AdMob one is
 * [AdMobListAd]; tests use their own.
 */
interface ListAd {
    val headline: String
    val body: String?
    val advertiser: String?
    val callToAction: String?

    /** Releases what the SDK holds for it. */
    fun destroy()
}

/** What the list's ad slot is doing. */
sealed interface AdSlotState {
    /** No ad: the Supporter pack removed them, consent was not given, or none loaded. The list draws no gap and no placeholder. */
    data object Hidden : AdSlotState

    data class Ready(val ad: ListAd) : AdSlotState
}

/** Whether the Supporter pack (#22) has removed the ads. Kept only on this phone. */
interface AdsRemovedStore {
    val adsRemoved: Boolean
}

/** The flag in the app's private storage. #22 sets it after a purchase is verified against Play, and clears it on a refund. */
class SharedPreferencesAdsRemoved(context: Context) : AdsRemovedStore {
    private val prefs = context.getSharedPreferences("ads", Context.MODE_PRIVATE)
    override val adsRemoved: Boolean get() = prefs.getBoolean(KEY, false)

    fun set(removed: Boolean) {
        prefs.edit().putBoolean(KEY, removed).apply()
    }

    private companion object {
        const val KEY = "ads_removed"
    }
}

/** Google's consent flow (UMP), behind an interface so the order of events can be tested without Play services. */
interface AdConsent {
    /**
     * Asks for the consent information and shows the form if one is required (the EEA and the US states that require one),
     * then says whether ads may be requested. Called before any ad is requested.
     */
    suspend fun gather(): Boolean

    /** Whether the app must offer a way to change the choice again (the EEA). */
    val privacyOptionsRequired: Boolean

    /** Shows the privacy options form. */
    fun showPrivacyOptions()
}

/** The AdMob SDK, behind an interface for the same reason. */
interface NativeAdSource {
    /** Starts the SDK. Nothing of it runs before this. */
    suspend fun initialize()

    /** Loads one native advanced ad, or null if none came. */
    suspend fun load(): ListAd?
}

/**
 * Decides when the ad is asked for (#21, #22): never in a debug build (EJ, 27 Dec: ads work, so testing shows none), never when the Supporter pack has removed ads (then neither the consent form nor
 * the SDK is started), never before the consent flow has run, and never when it says ads may not be requested.
 */
class AdsController(
    private val removed: AdsRemovedStore,
    private val source: NativeAdSource,
    private val scope: CoroutineScope,
    /** False in a debug build, which shows no ad (rocketjunkie.adsInDebug turns them back on); a release build is always true. */
    private val enabled: Boolean = true,
) {
    private val _state = MutableStateFlow<AdSlotState>(AdSlotState.Hidden)
    val state: StateFlow<AdSlotState> = _state.asStateFlow()
    private var started = false

    /** Runs once for the process, with the consent flow of the screen that is up. A later call does nothing. */
    fun start(consent: AdConsent) {
        if (started) return
        // A debug build: no consent form, no SDK, no request, and no slot in the list.
        if (!enabled) return
        // The Supporter pack: no consent form, no SDK, no request.
        if (removed.adsRemoved) return
        started = true
        scope.launch {
            val ad = try {
                if (!consent.gather()) null else {
                    source.initialize()
                    // The flag may have been set while the form was up.
                    if (removed.adsRemoved) null else source.load()
                }
            } catch (e: Exception) {
                // An ad that cannot be loaded is no ad, never a failure of the list.
                null
            }
            _state.value = if (ad == null) AdSlotState.Hidden else AdSlotState.Ready(ad)
        }
    }

    /** Takes the ad away at once, as when the Supporter pack is bought. */
    fun remove() {
        (_state.value as? AdSlotState.Ready)?.ad?.destroy()
        _state.value = AdSlotState.Hidden
    }
}

/** Where in the list the ad goes: after the third row of Next up. Never above the spotlight or Next up, never inside Date TBD. */
object AdPlacement {
    /** The place of the ad among the rows of Next up, counted from the top: after this many rows. */
    const val AFTER_ROW = 3

    /** Whether Next up has enough rows for the ad to follow the third. With fewer there is no ad: it would sit under the spotlight. */
    fun fits(rowsInNextUp: Int) = rowsInNextUp >= AFTER_ROW
}

/** The ad the list draws, or null for none. Provided by the app where the list is; nothing else reads it, so no other screen can show one. */
val LocalListAd = staticCompositionLocalOf<ListAd?> { null }
