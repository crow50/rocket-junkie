package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchpage.TimelineView

/**
 * The mission clock on the spotlight card (#198): the T+ time, big, and the planned steps in a short wheel under it. Every step is
 * marked planned and a note says so; with no timeline it is the clock alone with "Times are estimates."
 */
@Composable
fun MissionClockPanel(view: MissionClockView, modifier: Modifier = Modifier) {
    var why by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(R.string.mission_clock, TimeDisplay.countdown(view.elapsed)),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
        )
        for (row in view.rows) {
            val offset = TimelineView.offsetLabel(row.step.offsetSeconds)
            val wait = row.wait
            val line = if (wait != null) {
                stringResource(R.string.mission_row_next, offset, row.step.name, trackerWait(wait))
            } else {
                stringResource(R.string.mission_row, offset, row.step.name)
            }
            Text(
                line,
                style = if (row.state == WheelState.CURRENT) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                fontWeight = if (row.state == WheelState.CURRENT) FontWeight.Bold else null,
                modifier = Modifier.alpha(if (row.state == WheelState.PASSED) 0.55f else 1f),
            )
        }
        Text(
            stringResource(if (view.plan) R.string.mission_plan_note else R.string.mission_estimates),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp),
        )
        TextButton(onClick = { why = true }) { Text(stringResource(R.string.tracker_why)) }
    }
    if (why) {
        AlertDialog(
            onDismissRequest = { why = false },
            title = { Text(stringResource(R.string.mission_why_title)) },
            text = { Text(stringResource(R.string.mission_why_body)) },
            confirmButton = { TextButton(onClick = { why = false }) { Text(stringResource(R.string.tracker_why_close)) } },
        )
    }
}
