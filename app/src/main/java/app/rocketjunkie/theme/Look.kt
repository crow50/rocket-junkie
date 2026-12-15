package app.rocketjunkie.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import kotlin.random.Random

/** The colour of the one thing to do: watch. */
val Flame = Color(0xFFFF7A3D)

/** Text on the night sky, which is dark in both themes. */
val SkyText = Color(0xFFF2F5FF)
val SkyDim = Color(0xFFAFBBDD)

private val SkyBrush = Brush.linearGradient(listOf(Color(0xFF0B1230), Color(0xFF1B2B6B), Color(0xFF43357E)))

/** A night sky with a climbing flight path: the app's own drawing, so there is no image to license. */
@Composable
fun Sky(seed: Int, modifier: Modifier) {
    Canvas(modifier) {
        drawRect(SkyBrush)
        stars(seed)
        flightPath()
    }
}

/** Kept faint and small where text sits, on the left. */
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

private fun DrawScope.flightPath() {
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

/** A countdown as large digits with their units. It is read aloud, and tested, as one [label]. */
@Composable
fun BigCountdown(remaining: Duration, label: String, colour: Color, dim: Color) {
    val total = maxOf(0L, remaining.seconds)
    val parts = listOfNotNull(
        (total / 86_400).takeIf { it > 0 }?.let { it to "DAYS" },
        total % 86_400 / 3600 to "HRS",
        total % 3600 / 60 to "MIN",
        total % 60 to "SEC",
    )
    Row(modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(label) }) {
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

/** A round play button, drawn so it looks the same on every phone. */
@Composable
fun PlayBadge(diameter: Int) {
    Surface(color = Flame, shape = CircleShape) {
        Canvas(Modifier.size(diameter.dp)) {
            val triangle = Path().apply {
                moveTo(size.width * 0.39f, size.height * 0.29f)
                lineTo(size.width * 0.73f, size.height * 0.50f)
                lineTo(size.width * 0.39f, size.height * 0.71f)
                close()
            }
            drawPath(triangle, Color.White)
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 13.sp,
        letterSpacing = 1.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 10.dp, bottom = 2.dp),
    )
}
