package app.rocketjunkie.launchpage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.theme.SectionLabel

/** Test tags for the Timeline section. */
object TimelineTags {
    const val SECTION = "timeline-section"
    const val SHOW_ALL = "timeline-show-all"
}

/**
 * The Launch's planned timeline (#107): a list of steps with their offset from liftoff and, when the Target time is known to the hour or
 * better, the clock time in the phone's time zone. The ascent and landing come first; the rest is behind "Show all N steps". It says it is
 * a plan, and every step has the "Why am I seeing this?" control, which explains where LL2's list was retrieved from.
 */
@Composable
internal fun TimelineSection(timeline: ApiTimeline, launch: ApiLaunch, display: TimeDisplay, why: (@Composable () -> Unit)?) {
    val steps = timeline.steps
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = TimelineView.shown(steps, expanded)
    SectionLabel(stringResource(R.string.section_timeline))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().testTag(TimelineTags.SECTION)) {
        Text(stringResource(R.string.timeline_planned), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                shown.forEachIndexed { i, step ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TimelineRow(step, TimelineView.moment(launch.targetTime, launch.dateTbd, launch.timeTbd, step), launch, display, why)
                }
            }
        }
        if (TimelineView.hasMore(steps)) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag(TimelineTags.SHOW_ALL)) {
                Text(if (expanded) stringResource(R.string.timeline_show_fewer) else pluralStringResource(R.plurals.timeline_show_all, steps.size, steps.size))
            }
        }
    }
}

@Composable
private fun TimelineRow(step: TimelineStep, moment: java.time.Instant?, launch: ApiLaunch, display: TimeDisplay, why: (@Composable () -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Text(
            TimelineView.offsetLabel(step.offsetSeconds),
            style = MaterialTheme.typography.titleSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(92.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(step.name, style = MaterialTheme.typography.bodyLarge)
            // The clock time only where the Target time is known to the hour or better; the date as well when the step falls on another day.
            if (moment != null) {
                val sameDay = launch.targetTime?.let { display.date(it) == display.date(moment) } ?: true
                Text(
                    if (sameDay) display.timeOfDay(moment) else display.dateTime(moment),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        why?.invoke()
    }
}
