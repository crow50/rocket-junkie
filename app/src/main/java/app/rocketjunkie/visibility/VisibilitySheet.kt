package app.rocketjunkie.visibility

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.currentLocale
import app.rocketjunkie.launchpage.RocketFormat

/** What went into an estimate: the distance, the sun, the sky and the rule that settled it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisibilitySheet(estimate: VisibilityEstimate, onChangeHome: () -> Unit, onDismiss: () -> Unit) {
    // The same units as the rest of the app.
    val format = RocketFormat(currentLocale())
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(stringResource(R.string.visibility_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.visibility_caveat),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(estimate.visibility.chipText),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
            )
            for (line in listOf(
                ruleText(estimate, format),
                stringResource(R.string.visibility_distance, format.distance(estimate.distanceKm)),
                stringResource(sunText(estimate.sun)),
                estimate.skyCoverPercent?.let { stringResource(R.string.visibility_sky, it) }
                    ?: stringResource(R.string.visibility_sky_unknown),
            )) {
                Text(line, modifier = Modifier.padding(bottom = 4.dp))
            }
            Button(onClick = onChangeHome, modifier = Modifier.padding(top = 12.dp)) {
                Text(stringResource(R.string.visibility_change_home))
            }
        }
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
    val config = VisibilityConfig.Default
    val near = format.distance(config.likelyWithinKm)
    val inRange = format.distance(config.possibleWithinKm)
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
