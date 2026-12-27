package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/** The line that says what setting Home followed (#89): how many, and what [onUndo] and [onDismiss] do. */
class AutoFollowedNotice(val count: Int, val onUndo: () -> Unit, val onDismiss: () -> Unit)

/**
 * Setting Home follows the Launches that may be visible from there, which used to happen with only a filled star to show for it.
 * This says how many, offers Undo (they are unfollowed and are not followed again by themselves), a way to see them, and that new
 * ones that may be visible are followed too.
 */
@Composable
fun AutoFollowedPrompt(notice: AutoFollowedNotice, onShowFollowed: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 2.dp)) {
            Text(
                pluralStringResource(R.plurals.auto_followed_title, notice.count, notice.count),
                fontWeight = FontWeight.SemiBold,
            )
            Text(stringResource(R.string.auto_followed_body), style = MaterialTheme.typography.bodySmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = notice.onUndo) { Text(stringResource(R.string.auto_followed_undo)) }
                TextButton(onClick = onShowFollowed) { Text(stringResource(R.string.auto_followed_show)) }
                TextButton(onClick = notice.onDismiss) { Text(stringResource(R.string.auto_followed_ok)) }
            }
        }
    }
}
