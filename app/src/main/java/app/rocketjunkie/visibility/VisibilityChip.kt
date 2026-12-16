package app.rocketjunkie.visibility

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/** Test tags for the parts of Visibility a test needs to find. */
object VisibilityTags {
    /** The chip of one Launch, by id. */
    const val CHIP_PREFIX = "visibility-"
}

/** The name of a level: "Likely", "Possible" or "Unlikely". */
internal val Visibility.chipText: Int
    get() = when (this) {
        Visibility.Likely -> R.string.visibility_likely
        Visibility.Possible -> R.string.visibility_possible
        Visibility.Unlikely -> R.string.visibility_unlikely
    }

/**
 * The Visibility of a Launch from Home, labeled as an estimate. Shows nothing when the Launch has no
 * Visibility. [explains] marks it as something to tap for the reasons.
 */
@Composable
fun VisibilityChip(visibility: Visibility?, modifier: Modifier = Modifier, explains: Boolean = false) {
    if (visibility == null) return
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(stringResource(visibility.chipText), style = MaterialTheme.typography.labelMedium)
            if (explains) {
                // Decoration: the chip is already announced as a button.
                Text("ⓘ", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp).clearAndSetSemantics {})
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
) {
    var explaining by rememberSaveable { mutableStateOf(false) }
    Box(
        modifier = modifier
            .testTag(VisibilityTags.CHIP_PREFIX + launchId)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button) { explaining = true }
            .minimumInteractiveComponentSize(),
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
            onDismiss = { explaining = false },
        )
    }
}
