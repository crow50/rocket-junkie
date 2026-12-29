package app.rocketjunkie.launchlist

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.events.EventKind

internal fun eventKindLabel(kind: EventKind): Int = when (kind) {
    EventKind.SPACEWALK -> R.string.event_kind_spacewalks
    EventKind.DOCKING -> R.string.event_kind_dockings
    EventKind.LANDING -> R.string.event_kind_landings
    EventKind.PRESS -> R.string.event_kind_press
    EventKind.TEST -> R.string.event_kind_tests
    EventKind.OTHER -> R.string.event_kind_other
}

/**
 * The sheet behind the unified "Events" chip: a scope switch ("With launches" or "Events only") above a checkbox for each kind of Event the
 * data has, and All. Every change applies at once; the kinds are kept between visits and at least one stays on, so the list is never emptied
 * by a stray tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventKindsSheet(
    present: List<EventKind>,
    selected: Set<EventKind>,
    onChange: (Set<EventKind>) -> Unit,
    eventsOnly: Boolean,
    launchesOnly: Boolean,
    onScope: (eventsOnly: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            ) {
                Text(
                    stringResource(R.string.filter_events),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.events_sheet_done))
                }
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                SegmentedButton(
                    selected = !eventsOnly && !launchesOnly,
                    onClick = { onScope(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) {
                    Text(stringResource(R.string.events_scope_with_launches))
                }
                SegmentedButton(
                    selected = eventsOnly,
                    onClick = { onScope(true) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) {
                    Text(stringResource(R.string.events_scope_only))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            ) {
                Text(
                    stringResource(R.string.event_kinds_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (selected != EventKind.DEFAULT) {
                    TextButton(onClick = { onChange(EventKind.DEFAULT) }) {
                        Text(stringResource(R.string.event_kinds_reset))
                    }
                }
            }
            val all = present.all { it in selected }
            KindRow(stringResource(R.string.event_kinds_all), checked = all, enabled = !all) { onChange(selected + present) }
            for (kind in present) {
                val on = kind in selected
                // The last one on stays on.
                val onlyOne = on && present.count { it in selected } == 1
                KindRow(stringResource(eventKindLabel(kind)), checked = on, enabled = !onlyOne) {
                    onChange(if (on) selected - kind else selected + kind)
                }
            }
        }
    }
}

@Composable
private fun KindRow(label: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() }),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}
