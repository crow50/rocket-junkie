package app.rocketjunkie.launchlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.ZoneId
import java.util.Locale

/** Test tags for the parts of the list a test needs to find. */
object LaunchListTags {
    const val ROW_PREFIX = "launch-row-"
}

/** The time on both clocks, refreshed every second so countdowns tick, online or not. */
@Composable
fun rememberMoment(environment: Clocks): Moment {
    var moment by remember(environment) { mutableStateOf(environment.now()) }
    LaunchedEffect(environment) {
        while (true) {
            delay(1000)
            moment = environment.now()
        }
    }
    return moment
}

/** The route: wires the view model to the stateless [LaunchListScreen]. */
@Composable
fun LaunchListRoute(viewModel: LaunchListViewModel, onOpen: (String) -> Unit) {
    val state by viewModel.state.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val moment = rememberMoment(viewModel.environment)
    LaunchListScreen(
        state = state,
        refreshing = refreshing,
        moment = moment,
        settings = settings,
        onRefresh = viewModel::refresh,
        onOpen = onOpen,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaunchListScreen(
    state: LaunchListState,
    refreshing: Boolean,
    moment: Moment,
    settings: LaunchListSettings,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                when (state) {
                    LaunchListState.Loading -> Centered {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.list_loading), modifier = Modifier.padding(top = 12.dp))
                    }
                    is LaunchListState.Failed -> Centered {
                        val title = if (state.offline) R.string.list_offline_title else R.string.list_error_title
                        val body = if (state.offline) R.string.list_offline_body else R.string.list_error_body
                        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(body), modifier = Modifier.padding(vertical = 8.dp))
                        Button(onClick = onRefresh) { Text(stringResource(R.string.list_retry)) }
                    }
                    is LaunchListState.Loaded -> LoadedList(state, moment, settings, onOpen)
                }
            }
        }
    }
}

@Composable
internal fun Centered(content: @Composable () -> Unit) {
    // Scrollable so pull-to-refresh still works on a full-screen message.
    Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
private fun LoadedList(state: LaunchListState.Loaded, moment: Moment, settings: LaunchListSettings, onOpen: (String) -> Unit) {
    val locale = currentLocale()
    // Read each recomposition (cheap) so a zone change shows; the formatters are rebuilt only then.
    val zone = ZoneId.systemDefault()
    val display = remember(locale, zone) { TimeDisplay(locale, zone) }
    val rows = remember(state.launches, moment.wall.epochSecond, settings.recentFor) {
        LaunchTiming.rows(state.launches, moment.wall, settings.recentFor)
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item(key = "status") { StatusBanners(state.freshness, state.offline, state.refreshFailed, moment, settings) }
        // Before the first poll the status line already says "Waiting for first update".
        if (rows.isEmpty() && state.freshness.dataAsOf != null) {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.list_empty),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        }
        var lastGroup: LaunchGroup? = null
        for (row in rows) {
            if (row.group != lastGroup) {
                lastGroup = row.group
                val group = row.group
                item(key = "group-$group") { GroupHeader(group) }
            }
            item(key = row.launch.id) { LaunchRowView(row, display, onOpen) }
        }
    }
}

/** Offline banner, "Couldn't refresh", how old the data is, and the stale warning. */
@Composable
internal fun StatusBanners(
    freshness: DataFreshness,
    offline: Boolean,
    refreshFailed: Boolean,
    moment: Moment,
    settings: LaunchListSettings,
    sidePadding: Dp = 16.dp,
) {
    val age = freshness.age(moment.elapsedMillis, moment.wall)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding, vertical = 4.dp)) {
        if (offline) Banner(stringResource(R.string.banner_offline))
        if (refreshFailed) Banner(stringResource(R.string.banner_refresh_failed))
        if (age == null) {
            Text(stringResource(R.string.list_waiting_first_update), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(ageText(AgeLabel.of(age)), style = MaterialTheme.typography.bodyMedium)
            if (age > settings.staleAfter) Banner(stringResource(R.string.banner_stale), warning = true)
        }
    }
}

@Composable
private fun ageText(label: AgeLabel): String = when (label.unit) {
    AgeLabel.Unit.JUST_NOW -> stringResource(R.string.updated_just_now)
    AgeLabel.Unit.MINUTES -> stringResource(R.string.updated_minutes_ago, label.amount)
    AgeLabel.Unit.HOURS -> stringResource(R.string.updated_hours_ago, label.amount)
    AgeLabel.Unit.DAYS -> stringResource(R.string.updated_days_ago, label.amount)
}

@Composable
private fun Banner(text: String, warning: Boolean = false) {
    val color = if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    Surface(color = color, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

@Composable
private fun GroupHeader(group: LaunchGroup) {
    val title = when (group) {
        LaunchGroup.NEXT_UP -> R.string.group_next_up
        LaunchGroup.DATE_TBD -> R.string.group_date_tbd
        LaunchGroup.RECENT -> R.string.group_recent
    }
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun LaunchRowView(row: LaunchRow, display: TimeDisplay, onOpen: (String) -> Unit) {
    val launch = row.launch
    Column {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpen(launch.id) }
                .semantics(mergeDescendants = true) { testTag = LaunchListTags.ROW_PREFIX + launch.id }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(launch.name, style = MaterialTheme.typography.titleMedium)
            val where = listOfNotNull(launch.rocket, launch.padName).joinToString(" · ")
            if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodyMedium)
            StatusLine(launch)
            TimingText(row.timing, display)
        }
        HorizontalDivider()
    }
}

/** The status as Launch Library 2 gives it, with a chip for a hold or an outcome. */
@Composable
internal fun StatusLine(launch: ApiLaunch) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (launch.state != LaunchState.SCRUBBED) {
            Text(launch.status ?: stringResource(R.string.status_unknown), style = MaterialTheme.typography.labelLarge)
        }
        when (launch.state) {
            LaunchState.HOLD -> Chip(stringResource(R.string.chip_on_hold))
            LaunchState.SUCCESS -> Chip(stringResource(R.string.outcome_success))
            LaunchState.FAILURE -> Chip(stringResource(R.string.outcome_failure))
            LaunchState.SCRUBBED -> Chip(stringResource(R.string.outcome_scrubbed))
            else -> Unit
        }
    }
}

@Composable
private fun Chip(text: String) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
internal fun TimingText(timing: RowTiming, display: TimeDisplay) {
    when (timing) {
        is RowTiming.Countdown -> {
            Text(
                stringResource(R.string.timing_countdown, TimeDisplay.countdown(timing.remaining)),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(display.dateTime(timing.target), style = MaterialTheme.typography.bodySmall)
        }
        is RowTiming.TargetTime -> Text(display.dateTime(timing.target), style = MaterialTheme.typography.bodyMedium)
        is RowTiming.TimeTbd -> Text(
            stringResource(R.string.timing_time_tbd, display.utcDate(timing.day)),
            style = MaterialTheme.typography.bodyMedium,
        )
        is RowTiming.DateTbd -> Text(
            display.dateTbdLabel(timing.precision, timing.target) ?: stringResource(R.string.timing_date_tbd),
            style = MaterialTheme.typography.bodyMedium,
        )
        RowTiming.Overdue -> Text(stringResource(R.string.timing_overdue), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
        RowTiming.AwaitingUpdate -> Text(stringResource(R.string.timing_awaiting_update), style = MaterialTheme.typography.titleSmall)
        RowTiming.StatusOnly -> Unit
    }
}

@Composable
internal fun currentLocale(): Locale {
    val configuration = LocalConfiguration.current
    return configuration.locales[0] ?: Locale.getDefault()
}
