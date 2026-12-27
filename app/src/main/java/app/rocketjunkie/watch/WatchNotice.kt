package app.rocketjunkie.watch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/**
 * The notice before the first video plays in the app (#172): watching loads YouTube's player, and YouTube can see the phone's
 * IP address and may store cookies on it. Three ways out; the first two are remembered on this phone ([WatchChoices]), the
 * third is not.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchNotice(onWatchHere: () -> Unit, onOpenInYouTube: () -> Unit, onCancel: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onCancel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(stringResource(R.string.watch_notice_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.watch_notice_body), modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Button(onClick = onWatchHere, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.watch_notice_here)) }
            OutlinedButton(onClick = onOpenInYouTube, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(stringResource(R.string.watch_notice_youtube))
            }
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.watch_notice_cancel)) }
        }
    }
}
