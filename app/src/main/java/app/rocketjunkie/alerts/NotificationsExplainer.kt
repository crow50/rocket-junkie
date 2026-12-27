package app.rocketjunkie.alerts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/** The line before Android's own question (#91): why the app wants to show notifications. "Continue" goes on to Android's dialog. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsExplainer(onContinue: () -> Unit, onMaybeLater: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onMaybeLater, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(stringResource(R.string.notifications_explain_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.notifications_explain_body), modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.notifications_explain_continue)) }
            TextButton(onClick = onMaybeLater, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.notifications_explain_later)) }
        }
    }
}

/** Notifications are off while launches are followed (#91): [onOpenSettings] leads to the app's notification settings. */
class NotificationsOff(val onOpenSettings: () -> Unit)

/** The list's notice that reminders and alerts cannot arrive. Gone once notifications are allowed; there is no "Not now" for it. */
@Composable
fun NotificationsOffPrompt(notice: NotificationsOff, modifier: Modifier = Modifier) {
    Surface(
        onClick = notice.onOpenSettings,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Notifications, contentDescription = null)
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    Text(stringResource(R.string.notifications_off_title), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.notifications_off_body), style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = notice.onOpenSettings) { Text(stringResource(R.string.notifications_off_button)) }
            }
        }
    }
}
