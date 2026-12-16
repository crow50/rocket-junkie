package app.rocketjunkie.follow

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/**
 * Follows or unfollows a Launch: a star, filled while it is followed, and with [withLabel] the words
 * beside it. Read aloud as "Follow <name>" or "Unfollow <name>", so a list of them can be told apart.
 */
@Composable
fun FollowButton(
    launchName: String,
    followed: Boolean,
    onFollow: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    withLabel: Boolean = false,
    color: Color = Color.Unspecified,
) {
    val description = stringResource(if (followed) R.string.unfollow_action else R.string.follow_action, launchName)
    TextButton(
        onClick = { onFollow(!followed) },
        modifier = modifier.semantics { contentDescription = description },
    ) {
        Text(if (followed) "★" else "☆", style = MaterialTheme.typography.headlineSmall, color = color)
        if (withLabel) {
            Text(
                stringResource(if (followed) R.string.following_label else R.string.follow_label),
                color = color,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}
