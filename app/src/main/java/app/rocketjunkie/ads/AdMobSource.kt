package app.rocketjunkie.ads

import android.content.Context
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** A native ad from AdMob. [nativeAd] is what the view registers its assets with. */
class AdMobListAd(val nativeAd: NativeAd) : ListAd {
    override val headline: String get() = nativeAd.headline.orEmpty()
    override val body: String? get() = nativeAd.body
    override val advertiser: String? get() = nativeAd.advertiser
    override val callToAction: String? get() = nativeAd.callToAction
    override fun destroy() = nativeAd.destroy()
}

/**
 * The Google Mobile Ads SDK, started here and nowhere else (its own start-up provider is removed in the manifest). [unitId] is the
 * build's native advanced unit: Google's sample in a debug build, ours in a release build. The phone given as [testDeviceId] (from
 * logcat, a debug build's setting) is a test device, so the real unit can be tried on it without counting.
 */
class AdMobSource(
    private val context: Context,
    private val unitId: String,
    private val testDeviceId: String,
) : NativeAdSource {
    override suspend fun initialize() {
        if (testDeviceId.isNotEmpty()) {
            MobileAds.setRequestConfiguration(RequestConfiguration.Builder().setTestDeviceIds(listOf(testDeviceId)).build())
        }
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { done -> MobileAds.initialize(context) { done.resume(Unit) } }
        }
    }

    override suspend fun load(): ListAd? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { done ->
            val loader = AdLoader.Builder(context, unitId)
                .forNativeAd { ad -> if (done.isActive) done.resume(AdMobListAd(ad)) else ad.destroy() }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        if (done.isActive) done.resume(null)
                    }
                })
                .withNativeAdOptions(NativeAdOptions.Builder().setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT).build())
                .build()
            loader.loadAd(AdRequest.Builder().build())
        }
    }
}
