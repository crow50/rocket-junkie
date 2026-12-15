package app.rocketjunkie.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

// Cards are drawn on the surfaceContainer colours. They must differ from surfaceVariant, or Material
// gives the text on them the dimmer "variant" colour.
private val Night = darkColorScheme(
    primary = Color(0xFF9CC0FF), onPrimary = Color(0xFF06214F),
    primaryContainer = Color(0xFF223B73), onPrimaryContainer = Color(0xFFDCE7FF),
    secondaryContainer = Color(0xFF2A3352), onSecondaryContainer = Color(0xFFDCE2F9),
    background = Color(0xFF090D1A), onBackground = Color(0xFFEAF0FF),
    surface = Color(0xFF090D1A), onSurface = Color(0xFFEAF0FF),
    surfaceVariant = Color(0xFF1D2540), onSurfaceVariant = Color(0xFFAFBBDD),
    surfaceContainerLow = Color(0xFF121829), surfaceContainer = Color(0xFF151C31), surfaceContainerHigh = Color(0xFF1B2339),
    outlineVariant = Color(0xFF2A3352),
)

private val Day = lightColorScheme(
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
private val Type = Typography(bodyLarge = TextStyle(fontSize = 16.sp))

@Composable
fun RocketJunkieTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Night else Day, typography = Type, content = content)
}
