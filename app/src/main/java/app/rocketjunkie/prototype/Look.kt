// PROTOTYPE (issue #53), throwaway. The shared look for round two: palette, sky art, small parts.
package app.rocketjunkie.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rocketjunkie.launchlist.LaunchRow
import app.rocketjunkie.launchlist.RowTiming
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.LaunchDetail
import kotlin.random.Random

val Flame = Color(0xFFFF7A3D)
val SkyText = Color(0xFFF2F5FF)
val SkyDim = Color(0xFFAFBBDD)

val NightColours: ColorScheme = darkColorScheme(
    primary = Color(0xFF9CC0FF), onPrimary = Color(0xFF06214F),
    primaryContainer = Color(0xFF223B73), onPrimaryContainer = Color(0xFFDCE7FF),
    secondaryContainer = Color(0xFF2A3352), onSecondaryContainer = Color(0xFFDCE2F9),
    background = Color(0xFF090D1A), onBackground = Color(0xFFEAF0FF),
    surface = Color(0xFF090D1A), onSurface = Color(0xFFEAF0FF),
    surfaceVariant = Color(0xFF1D2540), onSurfaceVariant = Color(0xFFAFBBDD),
    surfaceContainerLow = Color(0xFF121829), surfaceContainer = Color(0xFF151C31), surfaceContainerHigh = Color(0xFF1B2339),
    outlineVariant = Color(0xFF2A3352),
)

val DayColours: ColorScheme = lightColorScheme(
    primary = Color(0xFF2152B8), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF), onPrimaryContainer = Color(0xFF0B2560),
    secondaryContainer = Color(0xFFE5E9F6), onSecondaryContainer = Color(0xFF1A2240),
    background = Color(0xFFF3F5FA), onBackground = Color(0xFF111729),
    surface = Color(0xFFF3F5FA), onSurface = Color(0xFF111729),
    surfaceVariant = Color(0xFFE9ECF5), onSurfaceVariant = Color(0xFF505A78),
    surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFFFFFFF),
    outlineVariant = Color(0xFFDDE2F0),
)

/** Natural line heights: the default body style's 24 sp spreads small text apart. */
val TightType = androidx.compose.material3.Typography(
    bodyLarge = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
)

/** A night sky with a climbing trajectory: our own art, no imagery to license. */
val SkyBrush = Brush.linearGradient(listOf(Color(0xFF0B1230), Color(0xFF1B2B6B), Color(0xFF43357E)))

@Composable
fun Sky(seed: Int, modifier: Modifier, trajectory: Boolean = true) {
    Canvas(modifier) {
        drawRect(SkyBrush)
        stars(seed)
        if (trajectory) trajectory()
    }
}

private fun DrawScope.stars(seed: Int) {
    val r = Random(seed)
    repeat(60) {
        val x = r.nextFloat()
        val y = r.nextFloat()
        val overText = x < 0.7f && y > 0.15f
        drawCircle(
            Color.White.copy(alpha = if (overText) 0.10f else 0.20f + r.nextFloat() * 0.45f),
            radius = (0.4f + r.nextFloat() * (if (overText) 0.6f else 1.1f)) * density,
            center = Offset(x * size.width, y * size.height),
        )
    }
}

private fun DrawScope.trajectory() {
    val start = Offset(size.width * 0.80f, size.height * 1.05f)
    val end = Offset(size.width * 0.93f, size.height * 0.10f)
    val path = Path().apply {
        moveTo(start.x, start.y)
        quadraticTo(size.width * 0.82f, size.height * 0.40f, end.x, end.y)
    }
    drawPath(path, Flame.copy(alpha = 0.45f), style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f))))
    drawCircle(Flame.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = end)
    drawCircle(Flame, radius = 4.dp.toPx(), center = end)
}

/** Large digits with their units underneath. Words stand in where nothing counts down. */
@Composable
fun BigCountdown(t: RowTiming, colour: Color, dim: Color) {
    val d = (t as? RowTiming.Countdown)?.remaining
    if (d == null) {
        countdown(t)?.let { Text(it, color = colour, fontSize = 30.sp, fontWeight = FontWeight.Bold) }
        return
    }
    val parts = listOfNotNull(
        d.toDays().takeIf { it > 0 }?.let { it to "DAYS" },
        d.toHours() % 24 to "HRS",
        d.toMinutes() % 60 to "MIN",
        d.seconds % 60 to "SEC",
    )
    Row(verticalAlignment = Alignment.Top) {
        parts.forEachIndexed { i, (n, unit) ->
            if (i > 0) Text(":", color = dim, fontSize = 30.sp, modifier = Modifier.padding(horizontal = 5.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("%02d".format(n), color = colour, fontSize = 36.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Text(unit, color = dim, fontSize = 10.sp, letterSpacing = 2.sp)
            }
        }
    }
}

@Composable
fun Pill(text: String, background: Color, colour: Color = Color.White) {
    Surface(color = background, shape = RoundedCornerShape(50)) {
        Text(text, color = colour, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

@Composable
fun Dot(colour: Color) = Box(Modifier.size(9.dp)) { Canvas(Modifier.size(9.dp)) { drawCircle(colour) } }

/** A round play button, drawn so it is the same everywhere. */
@Composable
fun PlayBadge(diameter: Int, colour: Color = Flame) {
    Surface(color = colour, shape = CircleShape) {
        Canvas(Modifier.size(diameter.dp)) {
            val p = Path().apply {
                moveTo(size.width * 0.39f, size.height * 0.29f)
                lineTo(size.width * 0.73f, size.height * 0.50f)
                lineTo(size.width * 0.39f, size.height * 0.71f)
                close()
            }
            drawPath(p, Color.White)
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 12.sp,
        letterSpacing = 1.5.sp,
        fontWeight = FontWeight.Bold,
        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
    )
}

/** A Launch in a list, with its detail so the list can say whether there is something to watch. */
data class Item(val row: LaunchRow, val detail: LaunchDetail?) {
    val launch get() = row.launch
    val streams: List<ApiStream> get() = detail?.streams?.filterNot { it.hidden }.orEmpty()
}

/** What to say where a Stream would be. */
fun noStreamText(l: app.rocketjunkie.launchlist.ApiLaunch) = when {
    l.state.isOutcome -> "No stream was listed for this launch."
    l.dateTbd || l.timeTbd -> "We look for a stream once the time is known."
    else -> "We check again 24 hours and 1 hour before liftoff."
}

fun watchWord(l: app.rocketjunkie.launchlist.ApiLaunch) = if (l.state.isOutcome) "Watch replay" else "Watch"

@Suppress("unused")
val unusedArrangement = Arrangement.Top
