package app.rocketjunkie.visibility

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.PadWeather
import app.rocketjunkie.weather.SkyForecast

/** Test tags for the parts of Visibility a test needs to find. */
object VisibilityTags {
    /** The chip of one Launch, by id. */
    const val CHIP_PREFIX = "visibility-"
}

/** Inner horizontal padding and dot diameter of [VisibilityChip], shared so stacked status rows align their dots. */
val VisibilityChipHorizontalPadding = 10.dp
val VisibilityChipDotSize = 8.dp

/** The level as the chip words it, always labeled an estimate. */
private val Visibility.chipText: Int
    get() = when (this) {
        Visibility.Likely -> R.string.visibility_likely
        Visibility.Possible -> R.string.visibility_possible
        Visibility.Unlikely -> R.string.visibility_unlikely
    }

/** The level on its own, for the head of the explanation. */
internal val Visibility.headline: Int
    get() = when (this) {
        Visibility.Likely -> R.string.visibility_likely_headline
        Visibility.Possible -> R.string.visibility_possible_headline
        Visibility.Unlikely -> R.string.visibility_unlikely_headline
    }

/** The level's colour, for its dot and wash. The words carry the meaning; this only draws the eye. */
internal val Visibility.colour: Color
    get() = when (this) {
        Visibility.Likely -> Color(0xFF34B766)
        Visibility.Possible -> Color(0xFFE5A50A)
        Visibility.Unlikely -> Color(0xFF8A93AD)
    }

/**
 * The Visibility of a Launch from Home, labeled as an estimate. Shows nothing when the Launch has no
 * Visibility. [explains] marks it as something to tap for the reasons. Unlikely is drawn quietly, so
 * that a list shows at a glance which Launches are worth going outside for.
 */
@Composable
fun VisibilityChip(visibility: Visibility?, modifier: Modifier = Modifier, explains: Boolean = false) {
    if (visibility == null) return
    val worthALook = visibility != Visibility.Unlikely
    val text = LocalContentColor.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (worthALook) visibility.colour.copy(alpha = 0.18f) else Color.Transparent,
        contentColor = text,
        border = if (worthALook) null else BorderStroke(1.dp, visibility.colour.copy(alpha = 0.4f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            // Kept small, so that the longest wording stays on one line beside a row's date and star.
            modifier = Modifier.padding(horizontal = VisibilityChipHorizontalPadding, vertical = 6.dp),
        ) {
            Canvas(Modifier.size(VisibilityChipDotSize)) { drawCircle(visibility.colour) }
            Text(stringResource(visibility.chipText), style = MaterialTheme.typography.labelMedium)
            if (explains) {
                // Decoration: the chip is already announced as a button.
                Text("›", style = MaterialTheme.typography.titleSmall, modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

/** The chip of one Launch: tapping it explains the estimate, from which Home can be changed. */
@Composable
fun ExplainedVisibilityChip(
    launchId: String,
    estimate: VisibilityEstimate,
    onChangeHome: () -> Unit,
    modifier: Modifier = Modifier,
    /** Puts the distances back to their starting values; offered while they are tuned. */
    onResetTuning: () -> Unit = {},
    /** The forecast cloud over the Pad, shown in the sheet apart from the estimate; null when there is none. */
    padWeather: PadWeather? = null,
    /** The forecast for Home when the user opted in to "Weather where you are"; the sheet says where the sky cover came from. */
    ownSky: SkyForecast? = null,
) {
    var explaining by rememberSaveable { mutableStateOf(false) }
    Box(
        modifier = modifier
            .testTag(VisibilityTags.CHIP_PREFIX + launchId)
            .clip(RoundedCornerShape(50))
            .clickable(role = Role.Button) { explaining = true },
        contentAlignment = Alignment.CenterStart,
    ) {
        VisibilityChip(estimate.visibility, explains = true)
    }
    if (explaining) {
        VisibilitySheet(
            estimate,
            onChangeHome = {
                explaining = false
                onChangeHome()
            },
            onResetTuning = {
                explaining = false
                onResetTuning()
            },
            onDismiss = { explaining = false },
            padWeather = padWeather,
            ownSky = ownSky,
        )
    }
}
