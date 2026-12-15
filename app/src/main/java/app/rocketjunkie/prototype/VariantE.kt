// PROTOTYPE (issue #53), throwaway. E "Flight plan": everything hangs on a timeline: when to tune in.
package app.rocketjunkie.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rocketjunkie.launchlist.LaunchGroup
import app.rocketjunkie.launchlist.RowTiming
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One stop on a vertical line: a dot, the line through it, and what happens there. */
@Composable
private fun Stop(colour: Color, big: Boolean = false, first: Boolean = false, last: Boolean = false, content: @Composable () -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Canvas(Modifier.width(28.dp).fillMaxHeight()) {
            val x = size.width / 2
            val y = 22.dp.toPx()
            drawLine(line, Offset(x, if (first) y else 0f), Offset(x, if (last) y else size.height), strokeWidth = 2.dp.toPx())
            if (big) drawCircle(colour.copy(alpha = 0.25f), 12.dp.toPx(), Offset(x, y))
            drawCircle(colour, (if (big) 7 else 5).dp.toPx(), Offset(x, y))
        }
        Box(modifier = Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 6.dp)) { content() }
    }
}

@Composable
fun ListE(items: List<Item>, words: Words, age: String, now: java.time.Instant, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 96.dp)) {
        item {
            Column(modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)) {
                Text("Flight plan", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text("Rocket Junkie · $age", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        var last: String? = null
        items.forEach { item ->
            val l = item.launch
            val t = l.targetTime
            val header = when {
                item.row.group == LaunchGroup.RECENT -> "Recently flown"
                l.dateTbd || t == null -> "Date not set"
                else -> {
                    val day = t.atZone(if (l.timeTbd) ZoneId.of("UTC") else zone).toLocalDate()
                    when (ChronoUnit.DAYS.between(today, day)) {
                        0L -> "Today"
                        1L -> "Tomorrow"
                        else -> words.day(t)
                    }
                }
            }
            if (header != last) {
                last = header
                item(key = "h-$header") { Box(Modifier.padding(start = 36.dp)) { SectionLabel(header) } }
            }
            item(key = l.id) {
                Stop(statusColour(l.state)) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.clickable { onOpen(l.id) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val timed = t != null && !l.dateTbd && !l.timeTbd
                                    Text(if (timed) words.clock(t!!) else "Time TBD", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                                    roughly(item.row.timing)?.let { Text(it, fontSize = 13.sp, color = Flame, fontWeight = FontWeight.Bold) }
                                }
                                Text(l.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                                Text(l.padName ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Text(
                                    (l.status ?: "Unknown") + if (item.streams.isNotEmpty()) "  ·  ▶ stream listed" else "",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("›", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** A ring that closes over the last week before liftoff. */
@Composable
private fun Ring(t: RowTiming, centre: @Composable () -> Unit) {
    val remaining = (t as? RowTiming.Countdown)?.remaining?.seconds
    val done = remaining?.let { (1f - it / (7f * 86_400)).coerceIn(0.03f, 1f) } ?: 0f
    val track = MaterialTheme.colorScheme.outlineVariant
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(232.dp)) {
        Canvas(Modifier.size(232.dp)) {
            val w = 12.dp.toPx()
            val inset = Offset(w / 2, w / 2)
            val arc = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, inset, arc, style = Stroke(w))
            drawArc(Flame, -90f, 360f * done, false, inset, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        centre()
    }
}

@Composable
private fun SourceLink(title: String, url: String, why: Why, onWhy: (Why) -> Unit) {
    val uris = LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$title ↗", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).clickable { uris.openUri(url) }.padding(vertical = 12.dp))
        Info(why, onWhy)
    }
}

@Composable
fun PageE(p: PageData) {
    val d = p.detail
    val l = d.launch
    val uris = LocalUriHandler.current
    val streams = d.streams.filterNot { it.hidden }
    val timed = l.targetTime != null && !l.dateTbd && !l.timeTbd
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
        TextButton(onClick = p.onBack, contentPadding = PaddingValues(0.dp)) { Text("‹ Flight plan") }
        Text(l.name, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold)
        Text(listOfNotNull(l.rocket, d.agency).joinToString(" · "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
            Ring(p.timing) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val left = (p.timing as? RowTiming.Countdown)?.remaining
                    if (left != null) {
                        if (left.toDays() > 0) Text("${left.toDays()} day${if (left.toDays() > 1) "s" else ""}", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("%02d:%02d:%02d".format(left.toHours() % 24, left.toMinutes() % 60, left.seconds % 60), fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    } else {
                        Text(countdown(p.timing) ?: l.status ?: "", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Pill(l.status ?: "Unknown", statusColour(l.state))
                }
            }
        }
        val stream = streams.firstOrNull()
        if (stream != null) {
            Button(onClick = { uris.openUri(stream.url) }, colors = ButtonDefaults.buttonColors(containerColor = Flame, contentColor = Color.White), modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text("▶  ${watchWord(l)}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (stream != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stream.title ?: "Stream", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Text(listOfNotNull(stream.publisher, stream.language).joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Info(why(stream), p.onWhy)
            }
        } else {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("No stream listed yet", fontWeight = FontWeight.SemiBold)
                    Text(noStreamText(l), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        SectionLabel("When to tune in")
        if (p.timing is RowTiming.Countdown) {
            Stop(MaterialTheme.colorScheme.onSurfaceVariant, first = true) { Text("Now") }
        }
        if (timed && d.windowStart != null && d.windowStart != l.targetTime) {
            Stop(MaterialTheme.colorScheme.onSurfaceVariant) { Text("${p.words.clock(d.windowStart!!)}  Window opens") }
        }
        Stop(Flame, big = true, last = !(timed && l.windowEnd != null && l.windowEnd != l.targetTime)) {
            Column {
                Text(if (timed) "${p.words.clock(l.targetTime!!)}  Liftoff target" else p.words.whenIs(l), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (timed) "${p.words.day(l.targetTime!!)} · ${p.words.precision(l)}" else p.words.precision(l), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (timed && l.windowEnd != null && l.windowEnd != l.targetTime) {
            Stop(MaterialTheme.colorScheme.onSurfaceVariant, last = true) { Text("${p.words.clock(l.windowEnd!!)}  Window closes") }
        }

        if (streams.size > 1) {
            SectionLabel("Other streams")
            streams.drop(1).forEach { SourceLink(it.title ?: "Stream", it.url, why(it), p.onWhy) }
        }
        SectionLabel("Mission · ${d.mission ?: l.name}")
        Text(d.missionDescription ?: "No description yet.", fontSize = 15.sp, lineHeight = 22.sp)

        SectionLabel("Pad")
        Text(l.padName ?: "Unknown", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        d.references.filter { it.about == "pad" }.forEach { SourceLink(typeName(it), it.url, why(it), p.onWhy) }

        val pages = d.references.filter { it.about != "pad" }
        if (pages.isNotEmpty()) {
            SectionLabel("Read up")
            pages.forEach { SourceLink(label(it), it.url, why(it), p.onWhy) }
        }
    }
}
