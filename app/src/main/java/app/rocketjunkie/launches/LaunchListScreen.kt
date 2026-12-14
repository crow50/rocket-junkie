package app.rocketjunkie.launches

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The upcoming Launches: Next up, in Target time order, then the Date TBD Launches in their own
 * group. [now], [zone] and [locale] are passed in so the screen shows exactly what it is given.
 */
@Composable
fun LaunchListScreen(state: LaunchListState, now: Instant, zone: ZoneId, locale: Locale, onRetry: () -> Unit) {
    when (state) {
        LaunchListState.Loading -> Centered {
            CircularProgressIndicator()
            Text(stringResource(R.string.launch_list_loading), modifier = Modifier.padding(top = 16.dp))
        }
        is LaunchListState.Failed -> Centered {
            Text(
                text = stringResource(if (state.offline) R.string.launch_list_offline_nothing_saved else R.string.launch_list_failed),
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRetry, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.launch_list_retry)) }
        }
        is LaunchListState.Loaded -> Launches(state, now, zone, locale)
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun Launches(state: LaunchListState.Loaded, now: Instant, zone: ZoneId, locale: Locale) {
    val (dateTbd, nextUp) = state.list.launches.partition { it.dateTbd }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        if (state.offline) {
            item(key = "offline") {
                Text(
                    text = stringResource(R.string.launch_list_offline_saved),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        state.list.dataAsOf?.let { dataAsOf -> item(key = "freshness") { Freshness(dataAsOf, now) } }
        if (state.list.launches.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.launch_list_empty),
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        group(R.string.launch_list_next_up, nextUp, now, zone, locale)
        group(R.string.launch_list_date_tbd, dateTbd, now, zone, locale)
    }
}

/**
 * How old the data is. The backend polls about hourly, and every 5 minutes near a launch (ADR-0005),
 * so data older than this means polling is failing.
 */
val STALE_AFTER: Duration = Duration.ofHours(2)

@Composable
private fun Freshness(dataAsOf: Instant, now: Instant) {
    val age = Duration.between(dataAsOf, now)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = when {
                age.toMinutes() < 1 -> stringResource(R.string.launch_list_updated_just_now)
                age.toHours() < 1 -> stringResource(R.string.launch_list_updated_minutes, age.toMinutes())
                else -> stringResource(R.string.launch_list_updated_hours, age.toHours())
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (age > STALE_AFTER) {
            Text(
                text = stringResource(R.string.launch_list_stale),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun LazyListScope.group(title: Int, launches: List<Launch>, now: Instant, zone: ZoneId, locale: Locale) {
    if (launches.isEmpty()) return
    item(key = "header-$title") {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    items(launches, key = { it.id }) { launch ->
        LaunchRow(launch, now, zone, locale)
        HorizontalDivider()
    }
}

@Composable
private fun LaunchRow(launch: Launch, now: Instant, zone: ZoneId, locale: Locale) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text = launch.name, style = MaterialTheme.typography.bodyLarge)
        targetTimeText(launch, zone, locale)?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
        launch.status?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
        countdown(launch, now)?.let {
            Text(text = it, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
        }
    }
}

/**
 * When the Launch is planned, in the phone's [zone] and [locale]. A Time TBD Launch shows only its
 * day, read in UTC because its Target time is a placeholder at the start of the day the source gives:
 * shifting it to the phone's zone could show the wrong day. A Date TBD Launch shows no time at all.
 */
@Composable
private fun targetTimeText(launch: Launch, zone: ZoneId, locale: Locale): String? {
    val target = launch.targetTime ?: return null
    return when {
        launch.dateTbd -> null
        launch.timeTbd -> stringResource(
            R.string.launch_list_time_tbd,
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).withZone(ZoneOffset.UTC).format(target),
        )
        else -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale).withZone(zone).format(target)
    }
}
