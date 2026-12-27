package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.rocketjunkie.theme.Flame
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchpage.TimelineView

/** The point at [t] (0 to 1) along the sketch: up steeply, then over towards the horizontal, as a gravity turn goes. In a box of 1 by 1, y down. */
internal fun ascentPoint(t: Float): Pair<Float, Float> {
    val u = 1f - t
    // A cubic from the bottom left, rising at once, to the top right, ending nearly flat.
    val x = 3 * u * u * t * 0.08f + 3 * u * t * t * 0.55f + t * t * t
    val y = 1f - (3 * u * u * t * 0.9f + 3 * u * t * t * 1.0f + t * t * t) * 0.88f
    return x to y
}

/**
 * The ascent sketch (#199): a curve with a dot that moves along it in step with the clock. It is drawn from the plan on the clock and
 * says it is a sketch; it is not where the rocket is.
 */
@Composable
internal fun AscentSketch(progress: Float, modifier: Modifier = Modifier) {
    val track = LocalContentColor.current.copy(alpha = 0.35f)
    val done = Flame
    val sketch = stringResource(R.string.mission_sketch)
    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(modifier = Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = sketch }) {
            val pad = 8.dp.toPx()
            val w = size.width - 2 * pad
            val h = size.height - 2 * pad
            fun at(t: Float): Offset = ascentPoint(t).let { (x, y) -> Offset(pad + x * w, pad + y * h) }
            val steps = 48
            val whole = Path().apply {
                moveTo(at(0f).x, at(0f).y)
                for (i in 1..steps) at(i / steps.toFloat()).let { lineTo(it.x, it.y) }
            }
            drawPath(whole, track, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            val upTo = (progress * steps).toInt().coerceIn(0, steps)
            if (upTo > 0) {
                val travelled = Path().apply {
                    moveTo(at(0f).x, at(0f).y)
                    for (i in 1..upTo) at(i / steps.toFloat()).let { lineTo(it.x, it.y) }
                    at(progress).let { lineTo(it.x, it.y) }
                }
                drawPath(travelled, done, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
            drawCircle(done, radius = 6.dp.toPx(), center = at(progress))
        }
        Text(sketch, style = MaterialTheme.typography.bodySmall)
    }
}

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
        view.arc?.let { AscentSketch(it, Modifier.padding(vertical = 6.dp)) }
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
