package app.rocketjunkie.launchlist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.rocketjunkie.alerts.ExactAlarmSetup
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.about.AboutSheet
import app.rocketjunkie.about.AppAbout
import app.rocketjunkie.follow.FollowButton
import app.rocketjunkie.launchpage.openWebPage
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.theme.BigCountdown
import app.rocketjunkie.theme.Flame
import app.rocketjunkie.theme.Pill
import app.rocketjunkie.theme.SectionLabel
import app.rocketjunkie.theme.Sky
import app.rocketjunkie.theme.SkyDim
import app.rocketjunkie.theme.SkyText
import app.rocketjunkie.telemetry.ErrorReportsButton
import app.rocketjunkie.telemetry.ErrorReportsOption
import app.rocketjunkie.theme.ThemeChoice
import app.rocketjunkie.visibility.ExplainedVisibilityChip
import app.rocketjunkie.visibility.VisibilityConfig
import app.rocketjunkie.visibility.launchToAskAbout
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.LaunchVisibility
import app.rocketjunkie.visibility.SetHomePrompt
import app.rocketjunkie.visibility.VisibilityEstimate
import app.rocketjunkie.visibility.estimate
import app.rocketjunkie.visibility.launchVisibility
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay

/** Test tags for the parts of the list a test needs to find. */
object LaunchListTags {
    const val ROW_PREFIX = "launch-row-"

    /** The "Live now / Next up" strip, and its items by Launch id. */
    const val STRIP = "strip"
    const val STRIP_PREFIX = "strip-"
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
fun LaunchListRoute(
    viewModel: LaunchListViewModel,
    onOpen: (String) -> Unit,
    onWatch: (launchId: String, streamId: String) -> Unit,
    onSetHome: () -> Unit,
    theme: ThemeChoice,
    onTheme: (ThemeChoice) -> Unit,
    errorReports: ErrorReportsOption? = null,
    about: AppAbout? = null,
) {
    val state by viewModel.state.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val moment = rememberMoment(viewModel.environment)
    val follows = viewModel.environment.follows
    val followed by follows.followed.collectAsState()
    val home by viewModel.environment.home.collectAsState()
    val exactReminders = rememberExactReminders(viewModel.environment.exactAlarms, followed.isNotEmpty())
    val sightings = viewModel.environment.sightings
    val answers by sightings.sightings.collectAsState()
    val tuned by sightings.config.collectAsState()
    val loaded = state as? LaunchListState.Loaded
    // Looked at again each minute, which is as fine as the delay it waits for.
    val question = remember(loaded?.launches, followed, home, answers, tuned, settings.askAfter, settings.recentFor, moment.wall.epochSecond / 60) {
        loaded?.let {
            launchToAskAbout(it.launches, followed, home, answers, moment.wall, settings.askAfter, settings.recentFor, tuned)
        }?.let { launch -> SightingQuestion(launch) { sightings.answer(launch.id, it) } }
    }
    LaunchListScreen(
        state = state,
        refreshing = refreshing,
        moment = moment,
        settings = settings,
        onRefresh = viewModel::refresh,
        onOpen = onOpen,
        onWatch = onWatch,
        theme = theme,
        onTheme = onTheme,
        errorReports = errorReports,
        about = about,
        followed = followed,
        onFollow = follows::set,
        home = home,
        onSetHome = onSetHome,
        lateReminders = exactReminders?.notice,
        sightingQuestion = question,
        visibilityConfig = tuned,
        onResetTuning = sightings::reset,
        onAllowExactReminders = exactReminders?.openSettings,
    )
}

/**
 * What the list offers while exact alarms are off: [openSettings] for the bell at the top, always, and
 * the [notice] that reminders can be late too, while something is followed and "Not now" has not been
 * chosen. The permission is read again on each return to the app, which is where the user comes back
 * from the system switch.
 */
private class ExactReminders(val openSettings: () -> Unit, val notice: LateReminders?)

@Composable
private fun rememberExactReminders(setup: ExactAlarmSetup?, following: Boolean): ExactReminders? {
    if (setup == null) return null
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(setup.canSetExactAlarms()) }
    var dismissed by remember { mutableStateOf(setup.promptDismissed) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, setup) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = setup.canSetExactAlarms()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (allowed) return null
    val openSettings = {
        try {
            context.startActivity(setup.settingsIntent())
        } catch (e: ActivityNotFoundException) {
            // A phone without that screen: the app's own settings page has the same switch on most.
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                )
            } catch (ignored: Throwable) {
                // Nothing left to try: the button then does nothing, as it did when this was a runCatching.
            }
        }
        Unit
    }
    val notice = if (following && !dismissed) {
        LateReminders(
            onAllow = openSettings,
            onDismiss = {
                setup.promptDismissed = true
                dismissed = true
            },
        )
    } else {
        null
    }
    return ExactReminders(openSettings, notice)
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
    theme: ThemeChoice = ThemeChoice.SYSTEM,
    onTheme: (ThemeChoice) -> Unit = {},
    /** The opt-in for crash reports; null in a build that cannot send them, which shows no control. */
    errorReports: ErrorReportsOption? = null,
    /** The build and server versions, behind "About" in the theme menu; null shows no such entry. */
    about: AppAbout? = null,
    /** A live item of the strip: the Launch's page, with this Stream chosen to watch. */
    onWatch: (launchId: String, streamId: String) -> Unit = { launchId, _ -> onOpen(launchId) },
    /** The ids of the followed Launches. */
    followed: Set<String> = emptySet(),
    onFollow: (launchId: String, follow: Boolean) -> Unit = { _, _ -> },
    /** Home, from which each Launch's Visibility is estimated; null until the user sets it. */
    home: GeoPoint? = null,
    /** Opens the screen where Home is set. */
    onSetHome: () -> Unit = {},
    /** The notice that reminders can be late, or null when there is none to show. */
    lateReminders: LateReminders? = null,
    /** Opens the system switch for exact reminders; the bell at the top shows while this is not null. */
    onAllowExactReminders: (() -> Unit)? = null,
    /** "Did you see it?" about a followed Launch that has flown, or null when there is nothing to ask. */
    sightingQuestion: SightingQuestion? = null,
    /** The Visibility thresholds as the user's answers have tuned them. */
    visibilityConfig: VisibilityConfig = VisibilityConfig.Default,
    /** Puts the tuned distances back to their starting values. */
    onResetTuning: () -> Unit = {},
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                onAllowExactReminders?.let { ExactRemindersButton(it) }
                HomeButton(onSetHome)
                errorReports?.let { ErrorReportsButton(it) }
                ThemeButton(theme, onTheme, about)
            }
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
                    is LaunchListState.Loaded -> LoadedList(
                        state, moment, settings, onOpen, onWatch, followed, onFollow, home, onSetHome, lateReminders,
                        sightingQuestion, visibilityConfig, onResetTuning,
                    )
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
private fun ExactRemindersButton(onClick: () -> Unit) {
    val description = stringResource(R.string.exact_reminders_button)
    IconButton(onClick = onClick) {
        Icon(Icons.Outlined.Notifications, contentDescription = description, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun HomeButton(onSetHome: () -> Unit) {
    val description = stringResource(R.string.home_button)
    IconButton(onClick = onSetHome) {
        Icon(Icons.Outlined.LocationOn, contentDescription = description, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ThemeButton(theme: ThemeChoice, onTheme: (ThemeChoice) -> Unit, about: AppAbout?) {
    var open by remember { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val description = stringResource(if (about == null) R.string.theme else R.string.theme_and_about)
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = description }) {
            Text("◐", style = MaterialTheme.typography.headlineSmall)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ThemeChoice.entries.forEach { choice ->
                val name = when (choice) {
                    ThemeChoice.SYSTEM -> R.string.theme_system
                    ThemeChoice.LIGHT -> R.string.theme_light
                    ThemeChoice.DARK -> R.string.theme_dark
                }
                DropdownMenuItem(
                    text = { Text(stringResource(name)) },
                    trailingIcon = if (choice == theme) ({ Text("✓") }) else null,
                    onClick = {
                        open = false
                        onTheme(choice)
                    },
                )
            }
            if (about != null) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.about)) },
                    onClick = {
                        open = false
                        aboutOpen = true
                    },
                )
            }
        }
    }
    if (about != null && aboutOpen) AboutSheet(about, onDismiss = { aboutOpen = false })
}

@Composable
private fun LoadedList(
    state: LaunchListState.Loaded,
    moment: Moment,
    settings: LaunchListSettings,
    onOpen: (String) -> Unit,
    onWatch: (String, String) -> Unit,
    followed: Set<String>,
    onFollow: (String, Boolean) -> Unit,
    home: GeoPoint?,
    onSetHome: () -> Unit,
    lateReminders: LateReminders?,
    sightingQuestion: SightingQuestion?,
    visibilityConfig: VisibilityConfig,
    onResetTuning: () -> Unit,
) {
    var followedOnly by rememberSaveable { mutableStateOf(false) }
    val locale = currentLocale()
    // Read each recomposition (cheap) so a zone change shows; the formatters are rebuilt only then.
    val zone = ZoneId.systemDefault()
    val display = remember(locale, zone) { TimeDisplay(locale, zone) }
    val rows = remember(state.launches, moment.wall.epochSecond, settings.recentFor, followedOnly, followed) {
        val shown = if (followedOnly) state.launches.filter { it.id in followed } else state.launches
        LaunchTiming.rows(shown, moment.wall, settings.recentFor)
    }
    val spotlight = LaunchTiming.spotlight(rows)
    val visibilities = remember(rows, home, visibilityConfig) {
        rows.associate { it.launch.id to launchVisibility(it.launch, home, visibilityConfig) }
    }
    fun estimate(row: LaunchRow) = visibilities[row.launch.id].estimate
    val strip = remember(state.launches, moment.wall.epochSecond, settings.stripNextUp) {
        LiveStrip.items(state.launches, moment.wall, settings.stripNextUp)
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "status") { StatusBanners(state.freshness, state.offline, state.refreshFailed, moment, settings) }
        // The strip is about what is on now, so it stays out of the view of followed Launches.
        if (strip.isNotEmpty() && !followedOnly) item(key = "strip") { StripView(strip, display, onOpen, onWatch) }
        sightingQuestion?.let { item(key = "sighting") { SightingQuestionCard(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } }
        lateReminders?.let { item(key = "late-reminders") { LateRemindersPrompt(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } }
        // Asked once for the whole list rather than on every row that would have an estimate.
        if (LaunchVisibility.NeedsHome in visibilities.values) {
            item(key = "set-home") { SetHomePrompt(onSetHome, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        }
        item(key = "filter") {
            FilterChip(
                selected = followedOnly,
                onClick = { followedOnly = !followedOnly },
                label = { Text(stringResource(R.string.filter_followed)) },
                // Ticked while on: the fill alone does not say that the list is filtered.
                leadingIcon = if (followedOnly) ({ Text("✓") }) else null,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        // Before the first poll the status line already says "Waiting for first update".
        if (rows.isEmpty() && (state.freshness.dataAsOf != null || followedOnly)) {
            item(key = "empty") {
                Text(
                    text = stringResource(if (followedOnly) R.string.list_none_followed else R.string.list_empty),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        }
        for (group in LaunchGroup.entries) {
            val members = rows.filter { it.group == group }
            if (members.isEmpty()) continue
            item(key = "group-$group") { GroupHeader(group) }
            if (spotlight?.group == group) {
                item(key = spotlight.launch.id) {
                    SpotlightCard(spotlight, display, onOpen, spotlight.launch.id in followed, onFollow, estimate(spotlight), onSetHome, onResetTuning)
                }
            }
            items(members.filter { it != spotlight }, key = { it.launch.id }) {
                LaunchRowView(it, display, onOpen, it.launch.id in followed, onFollow, estimate(it), onSetHome, onResetTuning)
            }
        }
    }
}

/** The leading Launch, large, on the night sky, with its Stream one tap away. */
@Composable
private fun SpotlightCard(
    row: LaunchRow,
    display: TimeDisplay,
    onOpen: (String) -> Unit,
    followed: Boolean,
    onFollow: (String, Boolean) -> Unit,
    estimate: VisibilityEstimate?,
    onChangeHome: () -> Unit,
    onResetTuning: () -> Unit,
) {
    val launch = row.launch
    val uris = LocalUriHandler.current
    val usage = LocalUsage.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable { onOpen(launch.id) }
            .semantics(mergeDescendants = true) { testTag = LaunchListTags.ROW_PREFIX + launch.id },
    ) {
        Sky(launch.id.hashCode(), Modifier.matchParentSize())
        CompositionLocalProvider(LocalContentColor provides SkyText) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusLine(launch)
                Text(launch.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                val where = listOfNotNull(launch.rocket, launch.padName).joinToString(" · ")
                if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodyMedium, color = SkyDim)
                val timing = row.timing
                if (timing is RowTiming.Countdown) {
                    BigCountdown(timing.remaining, stringResource(R.string.timing_countdown, TimeDisplay.countdown(timing.remaining)), SkyText, SkyDim)
                    Text(display.dateTime(timing.target), style = MaterialTheme.typography.bodyLarge)
                } else {
                    TimingText(timing, display)
                }
                estimate?.let { ExplainedVisibilityChip(launch.id, it, onChangeHome, onResetTuning = onResetTuning) }
                val url = launch.watchUrl
                // Follow sits with the card's other action, clear of the flight path drawn up its right side.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (url != null) {
                        Button(
                            onClick = {
                                usage(UsageEvent.StreamStartedExternal)
                                uris.openWebPage(url)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Flame, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.watch), fontWeight = FontWeight.Bold) }
                    } else {
                        Surface(color = Color.White.copy(alpha = 0.10f), contentColor = SkyText, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.stream_none), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(12.dp))
                        }
                    }
                    FollowButton(
                        launchName = launch.name,
                        followed = followed,
                        onFollow = { onFollow(launch.id, it) },
                        withLabel = true,
                        color = SkyText,
                        // Solid, so the flight path drawn on the card passes behind it rather than through its words.
                        modifier = Modifier.background(Color(0xFF3A3F78), CircleShape),
                    )
                }
            }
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
    SectionLabel(stringResource(title), Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}

@Composable
private fun LaunchRowView(
    row: LaunchRow,
    display: TimeDisplay,
    onOpen: (String) -> Unit,
    followed: Boolean,
    onFollow: (String, Boolean) -> Unit,
    estimate: VisibilityEstimate?,
    onChangeHome: () -> Unit,
    onResetTuning: () -> Unit,
) {
    val launch = row.launch
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpen(launch.id) }
                    .semantics(mergeDescendants = true) { testTag = LaunchListTags.ROW_PREFIX + launch.id }
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DateTile(launch, display)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(launch.name, style = MaterialTheme.typography.titleMedium)
                    val where = listOfNotNull(launch.rocket, launch.padName).joinToString(" · ")
                    if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    RowTimingText(row.timing, display)
                    RowStatus(launch)
                    estimate?.let { ExplainedVisibilityChip(launch.id, it, onChangeHome, onResetTuning = onResetTuning) }
                }
            }
            // Beside the row's own tap target, not in it, so following does not open the Launch.
            FollowButton(launch.name, followed, { onFollow(launch.id, it) })
        }
    }
}

/** The status in a row: its colour as a dot, the words, and whether there is a Stream. */
@Composable
private fun RowStatus(launch: ApiLaunch) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val colour = statusColour(launch.state)
        Canvas(Modifier.size(9.dp)) { drawCircle(colour) }
        val status = if (launch.state == LaunchState.SCRUBBED) {
            stringResource(R.string.outcome_scrubbed)
        } else {
            launch.status ?: stringResource(R.string.status_unknown)
        }
        Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (launch.state == LaunchState.HOLD) {
            Text(stringResource(R.string.chip_on_hold), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = colour)
        }
        if (launch.watchUrl != null) {
            Text(stringResource(R.string.stream_listed), style = MaterialTheme.typography.labelMedium, color = Flame, fontWeight = FontWeight.Bold)
        }
    }
}

/** The day, at a glance. "TBD" where the day is not known. */
@Composable
private fun DateTile(launch: ApiLaunch, display: TimeDisplay) {
    val target = launch.targetTime
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.width(56.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 8.dp)) {
            if (launch.dateTbd || target == null) {
                Text(stringResource(R.string.tile_tbd), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            } else {
                val (month, day) = display.tile(target, coarse = launch.timeTbd)
                Text(month, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(day, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

/** The row's timing. The tile has the date, so a dated Launch shows only its time. */
@Composable
internal fun RowTimingText(timing: RowTiming, display: TimeDisplay) {
    when (timing) {
        is RowTiming.Countdown -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.timing_countdown, TimeDisplay.countdown(timing.remaining)),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(display.timeOfDay(timing.target), style = MaterialTheme.typography.bodySmall)
        }
        is RowTiming.TargetTime -> Text(display.timeOfDay(timing.target), style = MaterialTheme.typography.bodyMedium)
        else -> TimingText(timing, display)
    }
}

/** The status as Launch Library 2 gives it, in its colour, with a second pill for a hold or an outcome. */
@Composable
internal fun StatusLine(launch: ApiLaunch) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val colour = statusColour(launch.state)
        if (launch.state != LaunchState.SCRUBBED) Pill(launch.status ?: stringResource(R.string.status_unknown), colour)
        when (launch.state) {
            LaunchState.HOLD -> Pill(stringResource(R.string.chip_on_hold), colour)
            LaunchState.SUCCESS -> Pill(stringResource(R.string.outcome_success), colour)
            LaunchState.FAILURE -> Pill(stringResource(R.string.outcome_failure), colour)
            LaunchState.SCRUBBED -> Pill(stringResource(R.string.outcome_scrubbed), colour)
            else -> Unit
        }
    }
}

private fun statusColour(state: LaunchState): Color = when (state) {
    LaunchState.GO, LaunchState.SUCCESS -> Color(0xFF2E7D32)
    LaunchState.TO_BE_CONFIRMED -> Color(0xFF7A5F00)
    LaunchState.HOLD, LaunchState.SCRUBBED -> Color(0xFFA14A07)
    LaunchState.FAILURE -> Color(0xFFB3261E)
    LaunchState.IN_FLIGHT -> Color(0xFF1565C0)
    LaunchState.UNKNOWN -> Color(0xFF5F6368)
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
