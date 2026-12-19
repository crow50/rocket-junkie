package app.rocketjunkie.telemetry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/** The crash-reports switch: whether it is on, and what flipping it does. */
class ErrorReportsOption(val enabled: Boolean, val onChange: (Boolean) -> Unit)

/** The button at the top of the list that opens the explanation and the switch. */
@Composable
fun ErrorReportsButton(option: ErrorReportsOption) {
    var open by rememberSaveable { mutableStateOf(false) }
    val description = stringResource(R.string.error_reports_button)
    IconButton(onClick = { open = true }) {
        Icon(Icons.Outlined.Info, contentDescription = description, tint = MaterialTheme.colorScheme.primary)
    }
    if (open) ErrorReportsSheet(option, onDismiss = { open = false })
}

/** What a report and a usage count hold and do not, said before the switch, and the switch. Off until the user flips it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ErrorReportsSheet(option: ErrorReportsOption, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // Scrolls: the notice is long, and the switch below it must stay reachable on a small phone.
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.error_reports_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.error_reports_body))
            Text(stringResource(R.string.error_reports_includes))
            Text(stringResource(R.string.error_reports_usage))
            Text(stringResource(R.string.error_reports_excludes))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.error_reports_switch), style = MaterialTheme.typography.titleMedium)
                Switch(checked = option.enabled, onCheckedChange = option.onChange)
            }
        }
    }
}
