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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.alerts.NotificationsOff
import app.rocketjunkie.alerts.NotificationsOffPrompt
import app.rocketjunkie.ads.AdPlacement
import app.rocketjunkie.ads.ListAdRow
import app.rocketjunkie.ads.LocalListAd
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import app.rocketjunkie.events.EventListing
import app.rocketjunkie.events.EventRow
import app.rocketjunkie.events.ListEntries
import app.rocketjunkie.events.LiveEvents
import app.rocketjunkie.events.eventPageKey
import app.rocketjunkie.events.ListEntry
import app.rocketjunkie.events.EventFilter
import app.rocketjunkie.events.EventKind
import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.eventFollowKey
import app.rocketjunkie.follow.FollowButton
import app.rocketjunkie.launchpage.TimelineStep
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
import app.rocketjunkie.visibility.ExplainedVisibilityChip
import app.rocketjunkie.visibility.VisibilityConfig
import app.rocketjunkie.visibility.launchToAskAbout
import app.rocketjunkie.visibility.sightingContext
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.LaunchVisibility
import app.rocketjunkie.visibility.SetHomePrompt
import app.rocketjunkie.visibility.VisibilityEstimate
import app.rocketjunkie.visibility.estimate
import app.rocketjunkie.visibility.launchVisibility
import app.rocketjunkie.weather.SkyForecast
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay

/** Test tags for the parts of the list a test needs to find. */
object LaunchListTags {
    const val ROW_PREFIX = "launch-row-"
    const val EVENT_ROW_PREFIX = "event-row-"

    /** The Event the spotlight card shows (#156); a Launch's card keeps [ROW_PREFIX]. */
    const val EVENT_SPOTLIGHT_PREFIX = "event-spotlight-"
    const val EVENT_STRIP_PREFIX = "strip-event-"

    /** The "Live now / Next up" strip, and its items by Launch id. */
    const val STRIP = "strip"
    const val STRIP_PREFIX = "strip-"

    /** The unified Events filter chip. */
    const val EVENTS_CHIP = "filter-events"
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
    onSettings: () -> Unit,
    /** The notice that notifications are off while something is followed (#91); null when there is none to show. */
    notificationsOff: NotificationsOff? = null,
) {
    val state by viewModel.state.collectAsState()
    val autoFollowed by viewModel.autoFollowed.collectAsState()
    val timelines by viewModel.timelines.collectAsState()
    val eventKinds by viewModel.environment.eventKinds.kinds.collectAsState()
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
    val sky by viewModel.environment.ownSky.forecast.collectAsState()
    val events by viewModel.environment.events.events.collectAsState()
    val uris = LocalUriHandler.current
    val loaded = state as? LaunchListState.Loaded
    // Looked at again each minute, which is as fine as the delay it waits for.
    val question = remember(loaded?.launches, followed, home, answers, tuned, sky, settings.askAfter, settings.recentFor, moment.wall.epochSecond / 60) {
        loaded?.let {
            launchToAskAbout(it.launches, followed, home, answers, moment.wall, settings.askAfter, settings.recentFor, tuned)
        }?.let { launch ->
            SightingQuestion(launch) { answer, reason ->
                sightings.answer(launch.id, answer, reason, sightingContext(launch, home, tuned, sky))
            }
        }
    }
    LaunchListScreen(
        state = state,
        refreshing = refreshing,
        moment = moment,
        settings = settings,
        onRefresh = viewModel::refresh,
        onOpen = onOpen,
        onWatch = onWatch,
        onSettings = onSettings,
        followed = followed,
        onFollow = follows::set,
        home = home,
        onSetHome = onSetHome,
        lateReminders = exactReminders?.notice,
        notificationsOff = notificationsOff,
        autoFollowed = autoFollowed?.let { AutoFollowedNotice(it.size, viewModel::undoAutoFollow, viewModel::dismissAutoFollowed) },
        timelines = timelines,
        onNeedTimeline = viewModel::needTimeline,
        eventKinds = eventKinds,
        onEventKinds = viewModel.environment.eventKinds::set,
        sightingQuestion = question,
        visibilityConfig = tuned,
        skyForecast = sky,
        events = events,
        // Every Event row opens the Event's page (#29), whether or not it has a Stream.
        onOpenEvent = { event -> onOpen(eventPageKey(event.id)) },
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
    val usage = LocalUsage.current
    DisposableEffect(lifecycle, setup) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val was = allowed
                allowed = setup.canSetExactAlarms()
                // Coming back from the system switch with it now on: counted once, when it turns on.
                if (!was && allowed) usage(UsageEvent.ExactAlarmsTurnedOn)
            }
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
    /** Opens Settings, from the gear at the top. */
    onSettings: () -> Unit = {},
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
    notificationsOff: NotificationsOff? = null,
    /** What setting Home followed, with Undo (#89); null when there is none to say. */
    autoFollowed: AutoFollowedNotice? = null,
    /** The planned steps of the Launches the tracker has needed (#55), by Launch id, and the ask for one. */
    timelines: Map<String, List<TimelineStep>> = emptyMap(),
    onNeedTimeline: (String) -> Unit = {},
    /** The kinds of Event shown, and the change of them (#200). */
    eventKinds: Set<EventKind> = EventKind.DEFAULT,
    onEventKinds: (Set<EventKind>) -> Unit = {},
    /** Opens the system switch for exact reminders; the bell at the top shows while this is not null. */
    onAllowExactReminders: (() -> Unit)? = null,
    /** "Did you see it?" about a followed Launch that has flown, or null when there is nothing to ask. */
    sightingQuestion: SightingQuestion? = null,
    /** The Visibility thresholds as the user's answers have tuned them. */
    visibilityConfig: VisibilityConfig = VisibilityConfig.Default,
    /** Puts the tuned distances back to their starting values. */
    onResetTuning: () -> Unit = {},
    /** The forecast for Home when the user opted in to "Weather where you are"; null otherwise. */
    skyForecast: SkyForecast? = null,
    /** The Events (#28), which the Launches and Events chips narrow the list to. */
    events: List<ApiEvent> = emptyList(),
    /** A tap on an Event row that has something to open. */
    onOpenEvent: (ApiEvent) -> Unit = {},
) {
    // What the user meets when the backend or the connection is down (#87), counted when it appears, not on each redraw.
    val usage = LocalUsage.current
    val problem = when (state) {
        is LaunchListState.Failed -> if (state.offline) UsageEvent.ListOffline else UsageEvent.ListFailed
        is LaunchListState.Loaded -> if (state.offline) UsageEvent.ListOffline else if (state.refreshFailed) UsageEvent.ListFailed else null
        LaunchListState.Loading -> null
    }
    LaunchedEffect(problem) { problem?.let(usage) }
    val stale = state is LaunchListState.Loaded &&
        (state.freshness.age(moment.elapsedMillis, moment.wall)?.let { it > settings.staleAfter } ?: false)
    LaunchedEffect(stale) { if (stale) usage(UsageEvent.ListStale) }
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
                SettingsButton(onSettings)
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
                        state, moment, settings, onOpen, onWatch, followed, onFollow, home, onSetHome, lateReminders, notificationsOff, autoFollowed, timelines, onNeedTimeline, eventKinds, onEventKinds,
                        sightingQuestion, visibilityConfig, onResetTuning, skyForecast, events, onOpenEvent, onOpen,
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
private fun SettingsButton(onClick: () -> Unit) {
    val description = stringResource(R.string.settings)
    IconButton(onClick = onClick) {
        Icon(Icons.Outlined.Settings, contentDescription = description, tint = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    notificationsOff: NotificationsOff?,
    autoFollowed: AutoFollowedNotice?,
    timelines: Map<String, List<TimelineStep>>,
    onNeedTimeline: (String) -> Unit,
    eventKinds: Set<EventKind>,
    onEventKinds: (Set<EventKind>) -> Unit,
    sightingQuestion: SightingQuestion?,
    visibilityConfig: VisibilityConfig,
    onResetTuning: () -> Unit,
    skyForecast: SkyForecast?,
    events: List<ApiEvent>,
    onOpenEvent: (ApiEvent) -> Unit,
    onOpenLaunch: (String) -> Unit,
) {
    // The list's one ad, if there is one (#21): the app provides it only here, so no other screen can show one.
    val ad = LocalListAd.current
    var followedOnly by rememberSaveable { mutableStateOf(false) }
    // The chips (#28): neither Launches nor Events on shows both. They are kept while the screen is open, like Followed.
    var launchesOnly by rememberSaveable { mutableStateOf(false) }
    var eventsOnly by rememberSaveable { mutableStateOf(false) }
    var choosingEvents by rememberSaveable { mutableStateOf(false) }
    val filter = EventFilter(launches = launchesOnly, events = eventsOnly, kinds = eventKinds, followedOnly = followedOnly)
    val locale = currentLocale()
    // Read each recomposition (cheap) so a zone change shows; the formatters are rebuilt only then.
    val zone = ZoneId.systemDefault()
    val display = remember(locale, zone) { TimeDisplay(locale, zone) }
    val rows = remember(state.launches, moment.wall.epochSecond, settings.recentFor, followedOnly, followed, launchesOnly, eventsOnly) {
        val shown = if (followedOnly) state.launches.filter { it.id in followed } else state.launches
        if (filter.showLaunches) LaunchTiming.rows(shown, moment.wall, settings.recentFor) else emptyList()
    }
    val eventRows = remember(events, moment.wall.epochSecond, settings.recentFor, followedOnly, followed, launchesOnly, eventsOnly, eventKinds) {
        EventListing.rows(events, filter, moment.wall, settings.recentFor, followed)
    }
    // Events with a Stream live now sit in the strip too, unless the chips narrow the list to launches.
    val liveEvents = remember(events, filter.showEvents) { if (filter.showEvents) LiveEvents.of(events) else emptyList() }
    val strip = remember(state.launches, moment.wall.epochSecond, settings.stripNextUp) {
        LiveStrip.items(state.launches, moment.wall, settings.stripNextUp)
    }
    // The next item, a Launch or an Event, from what the chips leave in the list (#156). What the Live now strip already shows is not also
    // the spotlight (#201): the card is then the next thing to come. The strip is not shown for the followed view, so nothing is left out there.
    val inStrip = remember(strip, liveEvents, followedOnly) {
        if (followedOnly) emptySet() else strip.filterIsInstance<StripItem.Live>().mapTo(HashSet()) { it.launch.id } + liveEvents.map { "event-" + it.event.id }
    }
    val spotlight = ListEntries.spotlight(
        rows.filterNot { it.launch.id in inStrip },
        eventRows.filterNot { "event-" + it.event.id in inStrip },
        moment.wall,
    )
    // The tracker (#55): for the spotlight Launch only, while it is in its window, from its planned steps (asked for when it enters it).
    val trackedLaunch = (spotlight as? ListEntry.OfLaunch)?.row?.launch
    val inTrackerWindow = trackedLaunch?.let { FlightTracker.inWindow(it, moment.wall) } == true
    // An In Flight Launch with no stream shows the mission clock instead (#198): it needs the same steps, for as long as it flies.
    val missionClock = trackedLaunch?.let { MissionClock.view(it, timelines[it.id], moment.wall) }
    val needsSteps = inTrackerWindow || (trackedLaunch?.let { MissionClock.applies(it, moment.wall) } == true)
    LaunchedEffect(trackedLaunch?.id, needsSteps) { if (needsSteps) trackedLaunch?.let { onNeedTimeline(it.id) } }
    val tracker = if (missionClock != null) null else trackedLaunch?.let { FlightTracker.view(it, timelines[it.id], moment.wall) }
    val visibilities = remember(rows, home, visibilityConfig, skyForecast) {
        rows.associate { it.launch.id to launchVisibility(it.launch, home, visibilityConfig, skyForecast) }
    }
    fun estimate(row: LaunchRow) = visibilities[row.launch.id].estimate
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "status") { StatusBanners(state.freshness, state.offline, state.refreshFailed, moment, settings) }
        // The strip is about what is on now, so it stays out of the view of followed Launches.
        if ((strip.isNotEmpty() || liveEvents.isNotEmpty()) && !followedOnly) item(key = "strip") { StripView(strip, display, onOpen, onWatch, liveEvents) }
        sightingQuestion?.let { item(key = "sighting") { SightingQuestionCard(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } }
        autoFollowed?.let { notice ->
            item(key = "auto-followed") {
                AutoFollowedPrompt(
                    notice,
                    onShowFollowed = {
                        followedOnly = true
                        notice.onDismiss()
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
        notificationsOff?.let { item(key = "notifications-off") { NotificationsOffPrompt(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } }
        lateReminders?.let { item(key = "late-reminders") { LateRemindersPrompt(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } }
        // Asked once for the whole list rather than on every row that would have an estimate.
        if (LaunchVisibility.NeedsHome in visibilities.values) {
            item(key = "set-home") { SetHomePrompt(onSetHome, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        }
        item(key = "filter") {
            // Chips that can wrap on a narrow screen or a large font. Each is ticked while on: the fill alone does not say that the list is filtered.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                FilterChip(
                    selected = followedOnly,
                    onClick = { followedOnly = !followedOnly },
                    label = { Text(stringResource(R.string.filter_followed)) },
                    leadingIcon = if (followedOnly) ({ Text("✓") }) else null,
                )
                // Chips for Events appear once there are some to filter by.
                if (events.isNotEmpty()) {
                    FilterChip(
                        selected = launchesOnly,
                        onClick = {
                            launchesOnly = !launchesOnly
                            if (launchesOnly) eventsOnly = false
                        },
                        label = { Text(stringResource(R.string.filter_launches)) },
                        leadingIcon = if (launchesOnly) ({ Text("✓") }) else null,
                    )
                    // One chip for Events and their types (#200): tapping opens the sheet to switch between "With launches" and "Events only" and pick types.
                    val present = remember(events) { events.map { EventKind.of(it) }.distinct().sorted() }
                    val onCount = present.count { it in eventKinds }
                    // Ticked when viewing events only, or when the person has changed the types from what the list starts with.
                    val kindsChanged = eventKinds != EventKind.DEFAULT
                    val eventsActive = eventsOnly || kindsChanged
                    val eventsLabel = when {
                        eventsOnly && kindsChanged && onCount < present.size ->
                            stringResource(R.string.filter_events_only_some, onCount, present.size)
                        eventsOnly -> stringResource(R.string.filter_events_only)
                        kindsChanged && onCount < present.size ->
                            stringResource(R.string.filter_events_some, onCount, present.size)
                        else -> stringResource(R.string.filter_events)
                    }
                    FilterChip(
                        selected = eventsActive,
                        onClick = { choosingEvents = true },
                        label = { Text(eventsLabel) },
                        leadingIcon = if (eventsActive) ({ Text("✓") }) else null,
                        trailingIcon = {
                            Icon(
                                Icons.Filled.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                        modifier = Modifier.semantics { testTag = LaunchListTags.EVENTS_CHIP },
                    )
                    if (choosingEvents) {
                        EventKindsSheet(
                            present = present,
                            selected = eventKinds,
                            onChange = onEventKinds,
                            eventsOnly = eventsOnly,
                            launchesOnly = launchesOnly,
                            onScope = { only ->
                                eventsOnly = only
                                launchesOnly = false
                            },
                            onDismiss = { choosingEvents = false },
                        )
                    }
                }
            }
        }
        // Before the first poll the status line already says "Waiting for first update".
        if (rows.isEmpty() && eventRows.isEmpty() && (state.freshness.dataAsOf != null || followedOnly)) {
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
            val happenings = eventRows.filter { it.group == group }
            if (members.isEmpty() && happenings.isEmpty()) continue
            item(key = "group-$group") { GroupHeader(group) }
            if (spotlight?.group == group) {
                item(key = spotlight.key) {
                    when (spotlight) {
                        is ListEntry.OfLaunch ->
                            SpotlightCard(spotlight.row, display, onOpen, onWatch, spotlight.row.launch.id in followed, onFollow, estimate(spotlight.row), onSetHome, onResetTuning, skyForecast, tracker, missionClock)
                        is ListEntry.OfEvent ->
                            EventSpotlightCard(spotlight.row, display, onOpenEvent, eventFollowKey(spotlight.row.event.id) in followed, onFollow)
                    }
                }
            }
            // Launches and Events together, ordered by time (latest first in Recent), as one list. The spotlight is not listed again.
            val entries = ListEntries.merge(
                members.filter { spotlight?.key != it.launch.id },
                happenings.filter { spotlight?.key != "event-" + it.event.id },
                reverse = group == LaunchGroup.RECENT,
            )
            // The one ad (#21): after the third row of Next up (the spotlight is the first), and nowhere else.
            val spotlightRows = if (spotlight?.group == group) 1 else 0
            val adAfter = if (ad != null && group == LaunchGroup.NEXT_UP && AdPlacement.fits(spotlightRows + entries.size)) AdPlacement.AFTER_ROW - spotlightRows else null
            val shown = entries.take(adAfter ?: entries.size)
            items(shown, key = { it.key }) { entry ->
                ListEntryView(entry, display, onOpen, followed, onFollow, ::estimate, onSetHome, onResetTuning, skyForecast, onOpenEvent, onOpenLaunch)
            }
            if (adAfter != null && ad != null) {
                item(key = "ad") { ListAdRow(ad) }
                items(entries.drop(adAfter), key = { it.key }) { entry ->
                    ListEntryView(entry, display, onOpen, followed, onFollow, ::estimate, onSetHome, onResetTuning, skyForecast, onOpenEvent, onOpenLaunch)
                }
            }
        }
    }
}

@Composable
private fun ListEntryView(
    entry: ListEntry,
    display: TimeDisplay,
    onOpen: (String) -> Unit,
    followed: Set<String>,
    onFollow: (String, Boolean) -> Unit,
    estimate: (LaunchRow) -> VisibilityEstimate?,
    onSetHome: () -> Unit,
    onResetTuning: () -> Unit,
    skyForecast: SkyForecast?,
    onOpenEvent: (ApiEvent) -> Unit,
    onOpenLaunch: (String) -> Unit,
) {
    when (entry) {
        is ListEntry.OfLaunch ->
            LaunchRowView(entry.row, display, onOpen, entry.row.launch.id in followed, onFollow, estimate(entry.row), onSetHome, onResetTuning, skyForecast)
        is ListEntry.OfEvent -> EventRowView(entry.row, display, onOpenEvent, onOpenLaunch, eventFollowKey(entry.row.event.id) in followed, onFollow)
    }
}

/** The leading Launch, large, on the night sky, with its Stream one tap away. */
@Composable
private fun SpotlightCard(
    row: LaunchRow,
    display: TimeDisplay,
    onOpen: (String) -> Unit,
    onWatch: (launchId: String, streamId: String) -> Unit,
    followed: Boolean,
    onFollow: (String, Boolean) -> Unit,
    estimate: VisibilityEstimate?,
    onChangeHome: () -> Unit,
    onResetTuning: () -> Unit,
    skyForecast: SkyForecast?,
    tracker: TrackerView? = null,
    missionClock: MissionClockView? = null,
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
                estimate?.let { ExplainedVisibilityChip(launch.id, it, onChangeHome, onResetTuning = onResetTuning, padWeather = launch.padWeather, ownSky = skyForecast) }
                tracker?.let { FlightTrackerPanel(it) }
                missionClock?.let { MissionClockPanel(it) }
                val url = launch.watchUrl
                // Follow sits with the card's other action, clear of the flight path drawn up its right side.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (url != null) {
                        // A Stream that plays in the app plays there, from the Launch's page, as from the Live now strip (#90); only one that
                        // cannot goes outside, and says so with an arrow.
                        val inApp = launch.watchStreamId
                        val outsideLabel = stringResource(R.string.watch_outside_description)
                        Button(
                            onClick = {
                                if (inApp != null) {
                                    onWatch(launch.id, inApp)
                                } else {
                                    usage(UsageEvent.StreamStartedExternal)
                                    uris.openWebPage(url)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Flame, contentColor = Color.White),
                            modifier = Modifier.weight(1f).then(if (inApp == null) Modifier.semantics { contentDescription = outsideLabel } else Modifier),
                        ) { Text(stringResource(if (inApp != null) R.string.watch else R.string.watch_outside), fontWeight = FontWeight.Bold) }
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

/**
 * The leading Event (#156), drawn like the Launch spotlight: large, on the night sky, with its type, name, countdown or "Underway", and whether
 * there is a Stream, and the Follow star. Tapping the card opens the Event page, as a tap on the Event's row does.
 */
@Composable
private fun EventSpotlightCard(
    row: EventRow,
    display: TimeDisplay,
    onOpenEvent: (ApiEvent) -> Unit,
    followed: Boolean,
    onFollow: (String, Boolean) -> Unit,
) {
    val event = row.event
    val stream = event.visibleStreams.firstOrNull()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable { onOpenEvent(event) }
            .semantics(mergeDescendants = true) { testTag = LaunchListTags.EVENT_SPOTLIGHT_PREFIX + event.id },
    ) {
        Sky(event.id.hashCode(), Modifier.matchParentSize())
        CompositionLocalProvider(LocalContentColor provides SkyText) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                eventTypeLabel(event.typeName)?.let { Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = SkyDim) }
                Text(event.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                event.location?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = SkyDim) }
                val timing = row.timing
                when (timing) {
                    is RowTiming.Countdown -> {
                        BigCountdown(timing.remaining, stringResource(R.string.timing_countdown, TimeDisplay.countdown(timing.remaining)), SkyText, SkyDim)
                        Text(display.dateTime(timing.target), style = MaterialTheme.typography.bodyLarge)
                    }
                    // In the card's own light text: the row's primary colour is for a light background.
                    RowTiming.Underway -> Text(stringResource(R.string.event_underway), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    else -> TimingText(timing, display)
                }
                // Follow sits with the card's other content, clear of the flight path drawn up its right side.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val marker = when {
                        event.webcastLive -> R.string.event_live
                        stream != null -> R.string.stream_listed
                        else -> R.string.event_stream_not_posted
                    }
                    Surface(color = Color.White.copy(alpha = 0.10f), contentColor = if (stream != null) Flame else SkyText, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                        Text(stringResource(marker), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
                    }
                    FollowButton(
                        launchName = event.name,
                        followed = followed,
                        onFollow = { onFollow(eventFollowKey(event.id), it) },
                        withLabel = true,
                        color = SkyText,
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
    skyForecast: SkyForecast?,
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
                    estimate?.let { ExplainedVisibilityChip(launch.id, it, onChangeHome, onResetTuning = onResetTuning, padWeather = launch.padWeather, ownSky = skyForecast) }
                }
            }
            // Beside the row's own tap target, not in it, so following does not open the Launch.
            FollowButton(launch.name, followed, { onFollow(launch.id, it) })
        }
    }
}

/** The label a type goes by in the list: "Spacewalk" for LL2's "EVA", the rest as given. */
@Composable
private fun eventTypeLabel(typeName: String?): String? = when (typeName) {
    null -> null
    "EVA" -> stringResource(R.string.event_type_eva)
    else -> typeName
}

/**
 * An Event's row (#28): the day, its type and name, the timing, and whether there is a Stream, with the Follow star (#155). Tapping opens its
 * Stream, or its Launch when it has no Stream; one with neither is not tappable. With both, "Launch" opens the Launch.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventRowView(
    row: EventRow,
    display: TimeDisplay,
    onOpenEvent: (ApiEvent) -> Unit,
    onOpenLaunch: (String) -> Unit,
    followed: Boolean,
    onFollow: (String, Boolean) -> Unit,
) {
    val event = row.event
    val stream = event.visibleStreams.firstOrNull()
    val launchId = event.launchIds.firstOrNull()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpenEvent(event) }
                    .semantics(mergeDescendants = true) { testTag = LaunchListTags.EVENT_ROW_PREFIX + event.id }
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EventDateTile(event, display)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    eventTypeLabel(event.typeName)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
                    Text(event.name, style = MaterialTheme.typography.titleMedium)
                    event.location?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    RowTimingText(row.timing, display)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (event.webcastLive) Text(stringResource(R.string.event_live), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        if (stream != null) {
                            Text(stringResource(R.string.stream_listed), style = MaterialTheme.typography.labelMedium, color = Flame, fontWeight = FontWeight.Bold)
                        } else if (row.group != LaunchGroup.RECENT) {
                            Text(stringResource(R.string.event_stream_not_posted), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            // Beside the row's own tap target, so it opens the Launch while the row opens the page. Under the star, not
            // beside it: a button beside it took a fifth of the row's width and made a long name wrap (#212).
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                // The same star as a Launch's, through the same FollowStore as the Event page (#155): the key is the Event's follow key.
                FollowButton(event.name, followed, { onFollow(eventFollowKey(event.id), it) })
                if (launchId != null) {
                    Text(
                        stringResource(R.string.event_open_launch),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onOpenLaunch(launchId) }
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

/** The day, at a glance, as for a Launch. "TBD" where the day is not known. */
@Composable
private fun EventDateTile(event: ApiEvent, display: TimeDisplay) {
    val date = event.date
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.width(56.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 8.dp)) {
            if (event.dateTbd || date == null) {
                Text(stringResource(R.string.tile_tbd), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            } else {
                val (month, day) = display.tile(date, coarse = event.timeTbd)
                Text(month, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(day, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

/** The status in a row: its colour as a dot, the words, and whether there is a Stream. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun RowStatus(launch: ApiLaunch) {
    // Wraps, so a long status leaves the Stream marker a line of its own instead of squeezing it (#211).
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        RowTiming.Underway -> Text(stringResource(R.string.event_underway), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        RowTiming.StatusOnly -> Unit
    }
}

@Composable
internal fun currentLocale(): Locale {
    val configuration = LocalConfiguration.current
    return configuration.locales[0] ?: Locale.getDefault()
}
