package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/** A notice that reminders can arrive late, and what its two controls do. Null of this means no notice. */
class LateReminders(val onAllow: () -> Unit, val onDismiss: () -> Unit)

/** Tapped anywhere to open the system switch; "Not now" hides it for good. */
@Composable
fun LateRemindersPrompt(notice: LateReminders, modifier: Modifier = Modifier) {
    Surface(
        onClick = notice.onAllow,
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Notifications, contentDescription = null)
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    Text(stringResource(R.string.late_reminders_title), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.late_reminders_body), style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = notice.onDismiss) { Text(stringResource(R.string.late_reminders_not_now)) }
            }
        }
    }
}
