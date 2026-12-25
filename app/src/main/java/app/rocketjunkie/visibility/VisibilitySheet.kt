package app.rocketjunkie.visibility

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.telemetry.CountOnce
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.launchlist.PadWeather
import app.rocketjunkie.weather.SkyForecast
import app.rocketjunkie.launchlist.currentLocale
import androidx.compose.runtime.remember
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import app.rocketjunkie.launchpage.RocketFormat

/** What went into an estimate: the distance, the sun, the sky and the rule that settled it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisibilitySheet(
    estimate: VisibilityEstimate,
    onChangeHome: () -> Unit,
    onResetTuning: () -> Unit,
    onDismiss: () -> Unit,
    padWeather: PadWeather? = null,
    ownSky: SkyForecast? = null,
) {
    // The same units as the rest of the app.
    val format = RocketFormat(currentLocale())
    CountOnce(UsageEvent.VisibilitySheetOpened)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(
                stringResource(R.string.visibility_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Canvas(Modifier.size(14.dp)) { drawCircle(estimate.visibility.colour) }
                Text(
                    stringResource(estimate.visibility.headline),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(ruleText(estimate, format), modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Fact(R.string.visibility_distance, format.aboutDistance(estimate.distanceKm))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Fact(R.string.visibility_at_liftoff, stringResource(sunText(estimate.sun)))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Fact(
                        R.string.visibility_sky,
                        estimate.skyCoverPercent?.let { stringResource(R.string.visibility_sky_percent, it) }
                            ?: stringResource(R.string.visibility_sky_unknown),
                    )
                }
            }
            ownSky?.let { OwnSkyNote(it) }
            padWeather?.let { PadWeatherNote(it) }
            val tuned = estimate.config.tunedPercent
            if (tuned != 0) {
                Text(
                    stringResource(
                        if (tuned > 0) R.string.visibility_tuned_wider else R.string.visibility_tuned_narrower,
                        kotlin.math.abs(tuned),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
                TextButton(onClick = onResetTuning, contentPadding = PaddingValues(vertical = 8.dp)) {
                    Text(stringResource(R.string.visibility_reset_tuning))
                }
            }
            Text(
                stringResource(R.string.visibility_caveat),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            TextButton(onClick = onChangeHome, contentPadding = PaddingValues(vertical = 8.dp)) {
                Text(stringResource(R.string.visibility_change_home))
            }
        }
    }
}

/** Where the sky cover over the user came from: the opt-in forecast, its service, and the credit that service asks for. */
@Composable
private fun OwnSkyNote(sky: SkyForecast) {
    val zone = ZoneId.systemDefault()
    val time = remember(sky, zone) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(sky.retrievedAt.atZone(zone)) }
    Column(modifier = Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) {}) {
        Text(
            stringResource(R.string.visibility_own_sky_detail, sky.source, time),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        sky.credit?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * The forecast cloud over the Pad (#16), with where it came from. It is not an input to the estimate:
 * it is the weather at the launch site, and a viewer far away has their own sky.
 */
@Composable
private fun PadWeatherNote(weather: PadWeather) {
    val zone = ZoneId.systemDefault()
    val time = remember(weather, zone) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(weather.forecastFor.atZone(zone))
    }
    Column(modifier = Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) {}) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.visibility_pad_sky), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.visibility_sky_percent, weather.skyCoverPercent), fontWeight = FontWeight.SemiBold)
        }
        Text(
            stringResource(R.string.visibility_pad_sky_detail, weather.source, time),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        weather.credit?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One thing that went into the estimate. Read aloud as one: what it is, then its value. */
@Composable
private fun Fact(label: Int, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

private fun sunText(sun: SunPosition): Int = when (sun) {
    SunPosition.Day -> R.string.visibility_sun_day
    SunPosition.Twilight -> R.string.visibility_sun_twilight
    SunPosition.Night -> R.string.visibility_sun_night
}

/** The rule that settled the estimate, with the threshold it compared against. */
@Composable
private fun ruleText(estimate: VisibilityEstimate, format: RocketFormat): String {
    val config = estimate.config
    val near = format.aboutDistance(config.likelyWithinKm)
    val inRange = format.aboutDistance(config.possibleWithinKm)
    return when (estimate.rule) {
        VisibilityRule.Overcast -> stringResource(R.string.visibility_rule_overcast, config.maxSkyCoverPercent)
        VisibilityRule.NearDarkClear -> stringResource(R.string.visibility_rule_near_dark_clear, near)
        VisibilityRule.NearDarkSkyUnknown -> stringResource(R.string.visibility_rule_near_dark_sky_unknown, near)
        VisibilityRule.NearDaylight -> stringResource(R.string.visibility_rule_near_daylight, near)
        VisibilityRule.FartherDark -> stringResource(R.string.visibility_rule_farther_dark, inRange)
        VisibilityRule.FartherDaylight -> stringResource(R.string.visibility_rule_farther_daylight, near)
        VisibilityRule.TooFar -> stringResource(R.string.visibility_rule_too_far, inRange)
    }
}
