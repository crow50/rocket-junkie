package app.rocketjunkie.visibility

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/**
 * The Visibility of a Launch from Home, labeled as an estimate. For the Launch list (#11) and the
 * Launch page (#12) to place. Shows nothing when the Launch has no Visibility.
 */
@Composable
fun VisibilityChip(visibility: Visibility?, modifier: Modifier = Modifier) {
    if (visibility == null) return
    val text = stringResource(
        when (visibility) {
            Visibility.Likely -> R.string.visibility_likely
            Visibility.Possible -> R.string.visibility_possible
            Visibility.Unlikely -> R.string.visibility_unlikely
        },
    )
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
