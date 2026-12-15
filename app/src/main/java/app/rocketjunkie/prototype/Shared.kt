// PROTOTYPE (issue #53), throwaway.
package app.rocketjunkie.prototype

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.launchlist.RowTiming
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.launchpage.ApiReference
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.LaunchDetail
import app.rocketjunkie.launchpage.Provenance
import app.rocketjunkie.launchpage.ProvenanceClass
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class Words(locale: Locale, private val zone: ZoneId) {
    private val day = DateTimeFormatter.ofPattern("EEE, MMM d", locale).withZone(zone)
    private val clock = DateTimeFormatter.ofPattern("h:mm a", locale).withZone(zone)
    private val zoneName = DateTimeFormatter.ofPattern("z", locale).withZone(zone)
    private val display = TimeDisplay(locale, zone)

    fun day(t: Instant): String = day.format(t)

    /** "10:15 PM", or the coarse date, for a row that already shows the day. */
    fun whenShort(l: ApiLaunch): String {
        val t = l.targetTime
        return when {
            l.dateTbd || t == null -> display.dateTbdLabel(l.targetTimePrecision, t) ?: "Date TBD"
            l.timeTbd -> "Time TBD"
            else -> clock.format(t)
        }
    }
    fun clock(t: Instant): String = clock.format(t)

    /** "Tue, Dec 15 · 10:15 PM EST", or the coarse date. */
    fun whenIs(l: ApiLaunch): String {
        val t = l.targetTime
        return when {
            l.dateTbd || t == null -> display.dateTbdLabel(l.targetTimePrecision, t) ?: "Date TBD"
            l.timeTbd -> "${display.utcDate(t)} · time TBD"
            else -> "${day.format(t)} · ${clock.format(t)} ${zoneName.format(t)}"
        }
    }

    /** "10:11 – 11:26 PM EST": the date is already on screen. */
    fun window(d: LaunchDetail): String? {
        val start = d.windowStart ?: return null
        val end = d.launch.windowEnd ?: return null
        if (d.launch.dateTbd || d.launch.timeTbd || start == end) return null
        val endDay = if (day.format(start) == day.format(end)) "" else "${day.format(end)} "
        return "${clock.format(start)} – $endDay${clock.format(end)} ${zoneName.format(end)}"
    }

    fun precision(l: ApiLaunch): String = when (l.targetTimePrecision?.lowercase()) {
        "second", "minute" -> "Time is good to the minute"
        "hour" -> "Time is good to the hour"
        "morning", "afternoon", "day" -> "The day is set, the time isn't"
        "month" -> "Only the month is known"
        else -> "Date still loose"
    }
}

@Composable
fun rememberWords(): Words {
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    return remember(locale, zone) { Words(locale, zone) }
}

fun statusColour(state: LaunchState): Color = when (state) {
    LaunchState.GO, LaunchState.SUCCESS -> Color(0xFF2E7D32)
    LaunchState.TO_BE_CONFIRMED -> Color(0xFF8D6E00)
    LaunchState.HOLD, LaunchState.SCRUBBED -> Color(0xFFB45309)
    LaunchState.FAILURE -> Color(0xFFB3261E)
    LaunchState.IN_FLIGHT -> Color(0xFF1565C0)
    LaunchState.UNKNOWN -> Color(0xFF616161)
}

@Composable
fun StatusChip(l: ApiLaunch) {
    Surface(color = statusColour(l.state), shape = MaterialTheme.shapes.extraLarge) {
        Text(
            if (l.state == LaunchState.SCRUBBED) "Scrubbed" else l.status ?: "Unknown",
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/** "T-1d 01:38:25", or what stands in for it. */
fun countdown(t: RowTiming): String? = when (t) {
    is RowTiming.Countdown -> "T-" + TimeDisplay.countdown(t.remaining)
    RowTiming.Overdue -> "Overdue"
    RowTiming.AwaitingUpdate -> "Awaiting update"
    else -> null
}

/** "in 1d 15h" */
fun roughly(t: RowTiming): String? {
    val d: Duration = (t as? RowTiming.Countdown)?.remaining ?: return null
    return when {
        d.toDays() > 0 -> "in ${d.toDays()}d ${d.toHours() % 24}h"
        d.toHours() > 0 -> "in ${d.toHours()}h ${d.toMinutes() % 60}m"
        else -> "in ${d.toMinutes()}m ${d.seconds % 60}s"
    }
}

/** Days, hours, minutes, seconds, each in its own box. */
@Composable
fun CountdownBoxes(t: RowTiming, colour: Color) {
    val d = (t as? RowTiming.Countdown)?.remaining
    if (d == null) {
        countdown(t)?.let { Text(it, style = MaterialTheme.typography.headlineMedium) }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("days" to d.toDays(), "hrs" to d.toHours() % 24, "min" to d.toMinutes() % 60, "sec" to d.seconds % 60).forEach { (unit, n) ->
            Surface(color = colour, shape = MaterialTheme.shapes.medium) {
                Column(modifier = Modifier.widthIn(min = 60.dp).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("%02d".format(n), style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text(unit, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** What one info button explains. [what] finishes the sentence "It's their …". */
data class Why(val subject: String, val what: String, val provenance: Provenance)

fun typeName(r: ApiReference) = when (r.kind) {
    "official" -> "Official page"
    "wikipedia" -> "Wikipedia"
    "map" -> "Map"
    else -> "Web page"
}

fun label(r: ApiReference) = listOfNotNull(r.aboutName, typeName(r)).joinToString(" · ")

fun why(r: ApiReference): Why {
    val type = when (r.kind) {
        "official" -> "official page"
        "wikipedia" -> "Wikipedia article"
        "map" -> "map link"
        else -> "web page"
    }
    return Why(label(r), "$type for this ${r.about ?: "launch"}", r.provenance)
}

fun why(s: ApiStream) = Why(s.title ?: "Untitled stream", "stream for this launch", s.provenance)

fun matched(p: Provenance) = p.type == ProvenanceClass.DERIVED

fun source(p: Provenance) = p.agentName ?: "our source"

fun checked(p: Provenance, now: Instant): String {
    val at = p.retrievedAt ?: return "Time not given"
    val d = Duration.between(at, now)
    return when {
        d.toMinutes() < 1 -> "just now"
        d.toMinutes() < 120 -> "${d.toMinutes()} min ago"
        d.toHours() < 48 -> "${d.toHours()} h ago"
        else -> "${d.toDays()} days ago"
    }
}

@Composable
fun Info(why: Why, onWhy: (Why) -> Unit) {
    TextButton(onClick = { onWhy(why) }, modifier = Modifier.semantics { contentDescription = "Why ${why.subject}" }) { Text("ⓘ") }
}

data class PageData(
    val detail: LaunchDetail,
    val timing: RowTiming,
    val words: Words,
    val now: Instant,
    val onBack: () -> Unit,
    val onWhy: (Why) -> Unit,
)
