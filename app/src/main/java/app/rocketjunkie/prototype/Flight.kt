// PROTOTYPE (issue #53), throwaway. The spotlight for a Launch in its window, with a flight tracker.
// The tracker follows the PLANNED timeline by the clock. Nothing here is live tracking.
package app.rocketjunkie.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.Instant

/** A planned event, in seconds from liftoff. [booster] events happen to the returning first stage. */
data class Milestone(val at: Int, val name: String, val booster: Boolean = false)

data class Flight(val launchId: String, val liftoffAt: Instant, val confirmed: Boolean, val milestones: List<Milestone>) {
    fun elapsed(now: Instant): Int = Duration.between(liftoffAt, now).seconds.toInt()
}

/** USSF-491's timeline as Launch Library 2 gave it on 2026-12-15, with plainer names. */
val DEMO_TIMELINE = listOf(
    Milestone(-38 * 60, "Go for fuelling"), Milestone(-35 * 60, "Fuelling starts"), Milestone(-16 * 60, "Second stage oxygen loading"),
    Milestone(-7 * 60, "Engine chill"), Milestone(-60, "Flight computer takes over"), Milestone(-45, "Go for launch"),
    Milestone(-3, "Ignition"), Milestone(0, "Liftoff"), Milestone(67, "Max-Q: peak air pressure"),
    Milestone(146, "Main engines off"), Milestone(149, "Stages separate"), Milestone(156, "Second stage lights"),
    Milestone(177, "Nose cone drops away"), Milestone(364, "Booster entry burn", booster = true),
    Milestone(479, "Booster landing burn", booster = true), Milestone(502, "Booster lands", booster = true),
)

fun clockT(seconds: Int): String {
    val s = kotlin.math.abs(seconds)
    val h = s / 3600
    val body = if (h > 0) "%d:%02d:%02d".format(h, s % 3600 / 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
    return (if (seconds < 0) "T−" else "T+") + body
}

private val Amber = Color(0xFFFFC857)

/** E's ring and Watch button, with the tracker where "When to tune in" was. */
@Composable
fun Spotlight(item: Item, flight: Flight, now: Instant, onOpen: (() -> Unit)?) {
    val t = flight.elapsed(now)
    val l = item.launch
    val uris = LocalUriHandler.current
    val past = flight.milestones.filter { it.at <= t }
    val current = past.lastOrNull { !it.booster } ?: flight.milestones.first()
    val next = flight.milestones.firstOrNull { it.at > t }
    Box(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .let { if (onOpen != null) it.clickable { onOpen() } else it },
    ) {
        Sky(l.id.hashCode(), Modifier.matchParentSize(), trajectory = false)
        Column(modifier = Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                when {
                    t < 0 -> Pill("IN ITS WINDOW", Flame)
                    flight.confirmed -> Pill("IN FLIGHT", Color(0xFF2E7D32))
                    else -> Pill("LIFTOFF NOT CONFIRMED", Color(0xFF8D6E00))
                }
            }
            Text(l.name, color = SkyText, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(196.dp)) {
                val total = flight.milestones.last().at
                val done = if (t < 0) 1f - (-t / (40f * 60)).coerceIn(0f, 1f) else (t / total.toFloat()).coerceIn(0f, 1f)
                val colour = if (t >= 0 && !flight.confirmed) Amber else Flame
                Canvas(Modifier.size(196.dp)) {
                    val w = 10.dp.toPx()
                    val inset = Offset(w / 2, w / 2)
                    val arc = Size(size.width - w, size.height - w)
                    drawArc(Color.White.copy(alpha = 0.14f), 0f, 360f, false, inset, arc, style = Stroke(w))
                    drawArc(colour, -90f, 360f * done, false, inset, arc, style = Stroke(w, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(clockT(t), color = SkyText, fontSize = 34.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text(current.name, color = SkyDim, fontSize = 13.sp, modifier = Modifier.width(150.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Ascent(flight, t)
            next?.let { Text("Next: ${it.name} in ${clockT(it.at - t).drop(2)}", color = SkyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            Text(
                if (t >= 0 && !flight.confirmed) "We haven't heard that it left the pad. This follows the plan and may be wrong."
                else "Where it should be, from the planned timeline. Not live tracking.",
                color = if (t >= 0 && !flight.confirmed) Amber else SkyDim,
                fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            item.streams.firstOrNull()?.let { stream ->
                Button(onClick = { uris.openUri(stream.url) }, colors = ButtonDefaults.buttonColors(containerColor = Flame, contentColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                    Text("▶  Watch live", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * A drawing of the climb: pad at the left, orbit at the right, one dot per planned event, spaced
 * evenly so the busy first minutes stay readable. The booster's way home branches off downward.
 */
@Composable
private fun Ascent(flight: Flight, t: Int) {
    val climb = flight.milestones.filter { !it.booster && it.at >= 0 }
    val home = flight.milestones.filter { it.booster }
    val split = climb.indexOfFirst { it.name.startsWith("Stages") }.coerceAtLeast(0)
    Canvas(Modifier.fillMaxWidth().height(112.dp)) {
        val pad = 14.dp.toPx()
        val ground = size.height - pad
        drawArc(Color.White.copy(alpha = 0.18f), 200f, 140f, false, Offset(-size.width * 0.25f, ground), Size(size.width * 1.5f, size.height), style = Stroke(2.dp.toPx()))
        val up = Path().apply {
            moveTo(pad, ground)
            cubicTo(size.width * 0.10f, size.height * 0.20f, size.width * 0.40f, pad, size.width - pad, pad)
        }
        val measure = PathMeasure().apply { setPath(up, false) }
        fun along(index: Float) = measure.getPosition(measure.length * index / (climb.size - 1).coerceAtLeast(1))
        val fork = along(split.toFloat())
        val down = Path().apply {
            moveTo(fork.x, fork.y)
            quadraticTo(size.width * 0.52f, size.height * 0.20f, size.width * 0.58f, ground - 6.dp.toPx())
        }
        val homeMeasure = PathMeasure().apply { setPath(down, false) }

        val dashed = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
        drawPath(up, Color.White.copy(alpha = 0.35f), style = Stroke(2.dp.toPx(), pathEffect = dashed))
        if (home.isNotEmpty()) drawPath(down, Color.White.copy(alpha = 0.25f), style = Stroke(1.5.dp.toPx(), pathEffect = dashed))

        // How far up the climb the clock puts it, part-way between the two events around it.
        val before = climb.indexOfLast { it.at <= t }
        val position = when {
            before < 0 -> 0f
            before == climb.lastIndex -> before.toFloat()
            else -> before + (t - climb[before].at) / (climb[before + 1].at - climb[before].at).toFloat()
        }
        val flown = Path()
        measure.getSegment(0f, measure.length * position / (climb.size - 1).coerceAtLeast(1), flown, true)
        val colour = if (t >= 0 && !flight.confirmed) Amber else Flame
        drawPath(flown, colour, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        climb.forEachIndexed { i, m -> drawCircle(if (m.at <= t) colour else Color.White.copy(alpha = 0.55f), 3.5.dp.toPx(), along(i.toFloat())) }
        home.forEachIndexed { i, m ->
            val p = homeMeasure.getPosition(homeMeasure.length * (i + 1) / home.size)
            drawCircle(if (m.at <= t) colour else Color.White.copy(alpha = 0.45f), 3.dp.toPx(), p)
        }
        val rocket = along(position)
        drawCircle(colour.copy(alpha = 0.3f), 12.dp.toPx(), rocket)
        if (t >= 0 && !flight.confirmed) drawCircle(colour, 6.dp.toPx(), rocket, style = Stroke(2.dp.toPx()))
        else drawCircle(Color.White, 6.dp.toPx(), rocket)
    }
}

/** Every planned event, ticked off by the clock. */
@Composable
fun FlightPlanList(flight: Flight, now: Instant) {
    val t = flight.elapsed(now)
    val nextAt = flight.milestones.firstOrNull { it.at > t }?.at
    SectionLabel("Flight plan")
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            flight.milestones.forEach { m ->
                val done = m.at <= t
                val isNext = m.at == nextAt
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (done) "✓" else if (isNext) "●" else "○", color = if (done || isNext) Flame else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
                    Text(
                        m.name + if (m.booster) "  (booster)" else "",
                        fontSize = 14.sp,
                        fontWeight = if (isNext) FontWeight.Bold else FontWeight.Normal,
                        color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(clockT(m.at), fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
