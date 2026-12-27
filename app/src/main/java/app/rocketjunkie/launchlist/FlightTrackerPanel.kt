package app.rocketjunkie.launchlist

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchpage.TimelineView
import java.time.Duration

private val Amber = Color(0xFFFFB300)

/** "4:12": the wait for the next planned step, which is at most the window's 40 minutes. */
internal fun trackerWait(d: Duration): String {
    val s = d.seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * The tracker on the spotlight card (#55): the planned step the Launch should be at now, the next, and how long until it. It follows the
 * clock and the plan, so it says so, in amber until liftoff is confirmed, and has its own "Why am I seeing this?".
 */
@Composable
fun FlightTrackerPanel(view: TrackerView, modifier: Modifier = Modifier) {
    var why by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)) {
        if (view.liftoffNotConfirmed) {
            Text(stringResource(R.string.tracker_unconfirmed), color = Amber, fontWeight = FontWeight.Bold)
        }
        Text(
            view.current?.let { stringResource(R.string.tracker_now, it.name, TimelineView.offsetLabel(it.offsetSeconds)) }
                ?: stringResource(R.string.tracker_before_first),
            style = MaterialTheme.typography.titleSmall,
        )
        val next = view.next
        val wait = view.untilNext
        if (next != null && wait != null) {
            Text(stringResource(R.string.tracker_next, next.name, trackerWait(wait)), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.tracker_plan), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        TextButton(onClick = { why = true }) { Text(stringResource(R.string.tracker_why)) }
    }
    if (why) {
        AlertDialog(
            onDismissRequest = { why = false },
            title = { Text(stringResource(R.string.tracker_why_title)) },
            text = { Text(stringResource(R.string.tracker_why_body)) },
            confirmButton = { TextButton(onClick = { why = false }) { Text(stringResource(R.string.tracker_why_close)) } },
        )
    }
}
