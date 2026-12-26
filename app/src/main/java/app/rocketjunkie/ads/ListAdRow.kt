package app.rocketjunkie.ads

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.rocketjunkie.R
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAdView

/** Test tag of the list's ad. */
object AdTags {
    const val LIST_AD = "list-ad"
}

/**
 * The list's one ad (#21), drawn like a card of the list but marked "Ad" so it cannot be taken for a Launch. An AdMob ad is drawn
 * by Google's own [NativeAdView], which carries the AdChoices icon and the attribution the native ad policies require; any other
 * [ListAd] (the tests') is drawn by the same card in Compose.
 */
@Composable
fun ListAdRow(ad: ListAd, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.ad_description, ad.headline)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).semantics { contentDescription = description; testTag = AdTags.LIST_AD },
    ) {
        if (ad is AdMobListAd) {
            val text = MaterialTheme.colorScheme.onSurface.toArgb()
            val muted = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
            val accent = MaterialTheme.colorScheme.primary.toArgb()
            val badge = stringResource(R.string.ad_badge)
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { context -> nativeAdView(context, badge, text, muted, accent) },
                update = { view -> bind(view, ad) },
                onRelease = { view -> view.destroy() },
            )
        } else {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.ad_badge),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    ad.advertiser?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Text(ad.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ad.body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                ad.callToAction?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

private fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/** Google's native ad view, laid out as a card: the "Ad" badge and advertiser, headline, body, the media, and the call to action. */
private fun nativeAdView(context: Context, badge: String, text: Int, muted: Int, accent: Int): NativeAdView {
    val view = NativeAdView(context)
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(14))
    }
    fun label(size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    // The attribution is ours and always there: an ad is marked as one before anything is read.
    val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    top.addView(label(12f, accent, bold = true).apply { this.text = badge; setPadding(0, 0, context.dp(8), 0) })
    val advertiser = label(12f, muted).also { top.addView(it) }
    val headline = label(16f, text, bold = true).apply { maxLines = 2 }
    val body = label(14f, text).apply { maxLines = 2 }
    // The media view is at least 120 by 120 dp, as the native ad policies ask.
    val media = MediaView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(180)).apply { topMargin = context.dp(8) } }
    val action = Button(context).apply { isAllCaps = false }
    column.addView(top)
    column.addView(headline)
    column.addView(body)
    column.addView(media)
    column.addView(action, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8) })
    view.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    view.headlineView = headline
    view.bodyView = body
    view.advertiserView = advertiser
    view.mediaView = media
    view.callToActionView = action
    return view
}

private fun bind(view: NativeAdView, ad: AdMobListAd) {
    val native = ad.nativeAd
    (view.headlineView as TextView).text = native.headline
    (view.bodyView as TextView).apply { text = native.body; visibility = if (native.body == null) View.GONE else View.VISIBLE }
    (view.advertiserView as TextView).apply { text = native.advertiser; visibility = if (native.advertiser == null) View.GONE else View.VISIBLE }
    (view.callToActionView as Button).apply { text = native.callToAction; visibility = if (native.callToAction == null) View.GONE else View.VISIBLE }
    view.mediaView?.let { media -> native.mediaContent?.let { media.mediaContent = it } }
    // Registers every asset above for click and impression tracking.
    view.setNativeAd(native)
}
