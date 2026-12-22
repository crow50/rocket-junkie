package app.rocketjunkie.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

private class ServerAnswer(val commit: String?)

/** Which build of the app this is, and which the server runs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(about: AppAbout, onDismiss: () -> Unit) {
    // Null while asking.
    val server by produceState<ServerAnswer?>(null, about) { value = ServerAnswer(about.serverVersion()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.about_version, about.version))
            val answer = server
            Text(
                when {
                    answer == null -> stringResource(R.string.about_server_checking)
                    answer.commit == null -> stringResource(R.string.about_server_unknown)
                    else -> stringResource(R.string.about_server, answer.commit)
                },
            )
        }
    }
}
