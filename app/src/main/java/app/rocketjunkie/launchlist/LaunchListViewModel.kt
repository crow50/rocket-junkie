package app.rocketjunkie.launchlist

import android.os.SystemClock
import app.rocketjunkie.alerts.ExactAlarmSetup
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.LaunchUpdate
import app.rocketjunkie.events.EventAlerts
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.launchpage.TimelineStep
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.follow.visibilitiesAtHome
import app.rocketjunkie.events.EventsStore
import app.rocketjunkie.events.EventSource
import app.rocketjunkie.weather.SkyForecast
import app.rocketjunkie.weather.SkyFetcher
import app.rocketjunkie.weather.OwnSky
import app.rocketjunkie.weather.InMemoryOwnSkyPersistence
import app.rocketjunkie.visibility.VisibilityConfig
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.InMemorySightingPersistence
import app.rocketjunkie.visibility.SightingStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant

/** The two clocks the screen reads: the phone's wall clock and the monotonic one. */
data class Moment(val wall: Instant, val elapsedMillis: Long)

/** The time on both clocks, for a screen that ticks. */
interface Clocks {
    fun now(): Moment
}

/** Everything the list screen depends on, so a test can swap the network and the clocks for fixtures. */
class LaunchListEnvironment(
    val source: LaunchSource,
    val cache: LaunchCache,
    val settings: () -> LaunchListSettings,
    val wallClock: Clock = Clock.systemUTC(),
    val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
    /** The Launches the user follows, which this screen also adds the Visible ones to. */
    val follows: FollowStore = FollowStore(InMemoryFollowPersistence()),
    /** Home as the device has it, or null if the user has not set one. */
    val home: StateFlow<GeoPoint?> = MutableStateFlow(null),
    /** Reminders and change alerts for followed Launches, or null for a screen that raises none. */
    val alerts: LaunchAlerts? = null,
    /** Permission to set exact alarms, which the list asks for once something is followed; null if it raises no alerts. */
    val exactAlarms: ExactAlarmSetup? = null,
    /** The user's "Did you see it?" answers and the Visibility thresholds they tune; kept on this phone only. */
    val sightings: SightingStore = SightingStore(InMemorySightingPersistence()),
    /** "Weather where you are": the user's opt-in, and the forecast it fetched for Home. Off, and fetching nothing, unless the app wires it. */
    val ownSky: OwnSky = OwnSky(InMemoryOwnSkyPersistence(), SkyFetcher { _, _, _ -> null }),
    /** The Events (#28) that sit beside the Launches in the list. None unless the app wires a source. */
    val events: EventsStore = EventsStore(EventSource { FetchResult.Unavailable(offline = false) }),
    /** The same for followed Events (#116): reminders 1 h and 10 min before, and an alert when the date moves. */
    val eventAlerts: LaunchAlerts? = null,
    /** Where a Launch's planned steps come from, for the spotlight's tracker (#55). None unless the app wires it. */
    val timelines: TimelineSource = TimelineSource { null },
    /** The kinds of Event the list shows, as chosen and kept on this phone (#200). */
    val eventKinds: app.rocketjunkie.events.EventKindStore = app.rocketjunkie.events.EventKindStore(),
) : Clocks {
    override fun now() = Moment(wallClock.instant(), elapsedRealtime())
}

/** A Launch's planned steps (#107), read from its page's data. Blocking; null when they could not be had. */
fun interface TimelineSource {
    fun steps(launchId: String): List<TimelineStep>?
}

class LaunchListViewModel(val environment: LaunchListEnvironment) : ViewModel() {
    private val controller = LaunchListController(
        environment.source,
        environment.cache,
        environment.wallClock,
        environment.elapsedRealtime,
    )
    val state = controller.state
    val refreshing = controller.refreshing

    private val _settings = MutableStateFlow(LaunchListSettings())

    /** Read from disk off the main thread: at start, then each time the list refreshes by itself. */
    val settings: StateFlow<LaunchListSettings> = _settings.asStateFlow()

    private var loop: Job? = null

    private val _autoFollowed = MutableStateFlow<Set<String>?>(null)

    /**
     * The Launches that were followed by themselves right after Home was set or changed (#89), for the line that says so, or null.
     * Later rounds, as new Launches come on the list, follow quietly: the line says that they will.
     */
    val autoFollowed: StateFlow<Set<String>?> = _autoFollowed.asStateFlow()

    /** Unfollows what that line told of, so none of them is followed again by itself, and takes the line away. */
    fun undoAutoFollow() {
        _autoFollowed.value?.forEach(environment.follows::unfollow)
        _autoFollowed.value = null
    }

    fun dismissAutoFollowed() {
        _autoFollowed.value = null
    }

    private val _timelines = MutableStateFlow<Map<String, List<TimelineStep>>>(emptyMap())

    /** The planned steps of the Launches the tracker has needed (#55), by Launch id. */
    val timelines: StateFlow<Map<String, List<TimelineStep>>> = _timelines.asStateFlow()
    private val timelineAttempts = HashMap<String, Long>()

    /**
     * The tracker's Launch is in its window: get its planned steps once (they change rarely), and again after a minute if the first
     * try found none. A Launch whose lookup shows no steps keeps an empty list, so the tracker is simply absent.
     */
    fun needTimeline(launchId: String) {
        if (_timelines.value.containsKey(launchId)) return
        val now = environment.elapsedRealtime()
        synchronized(timelineAttempts) {
            val last = timelineAttempts[launchId]
            if (last != null && now - last < RETRY_TIMELINE_MS) return
            timelineAttempts[launchId] = now
        }
        viewModelScope.launch {
            val steps = withContext(Dispatchers.IO) { environment.timelines.steps(launchId) } ?: return@launch
            _timelines.value = _timelines.value + (launchId to steps)
        }
    }

    init {
        viewModelScope.launch {
            controller.restore()
            environment.events.restore()
            loadSettings()
        }
        // Each list that arrives, and each change of Home, may make Launches worth following.
        viewModelScope.launch {
            var lastHome = environment.home.value
            var homeJustSet = false
            combine(controller.state, environment.home, environment.sightings.config, environment.ownSky.forecast) { state, home, config, sky ->
                listOf(state, home, config, sky)
            }.collect { (state, home, config, sky) ->
                // Home set or changed since the app started (not the one read from storage at start): what that follows is told of.
                if (home != lastHome) {
                    lastHome = home as GeoPoint?
                    homeJustSet = home != null
                    if (home == null) _autoFollowed.value = null
                }
                if (state is LaunchListState.Loaded) {
                    val newly = withContext(Dispatchers.IO) {
                        environment.follows.autoFollow(visibilitiesAtHome(state.launches, home as GeoPoint?, config as VisibilityConfig, sky as SkyForecast?))
                    }
                    if (homeJustSet) {
                        homeJustSet = false
                        if (newly.isNotEmpty()) _autoFollowed.value = newly
                    }
                }
            }
        }
        // The user's opt-in or Home changed: get the forecast for where Home is now, or forget it.
        viewModelScope.launch {
            combine(environment.ownSky.enabled, environment.home) { _, home -> home }.collect { home -> environment.ownSky.refresh(home) }
        }
    }

    init {
        // Each list, and each follow or unfollow, may change what the phone should announce. A list
        // from before the backend's first poll says nothing about which Launches exist.
        val alerts = environment.alerts
        if (alerts != null) {
            viewModelScope.launch {
                combine(controller.state, environment.follows.followed, ::Pair).collect { (state, _) ->
                    if (state is LaunchListState.Loaded && state.freshness.dataAsOf != null) {
                        // The saved copy may be older than a push, so it is not authoritative until the server answers.
                        withContext(Dispatchers.IO) {
                            alerts.sync(state.launches.map(LaunchUpdate::of), state.freshness.fetchedWall, state.confirmed)
                        }
                    }
                }
            }
        }
    }

    init {
        // The same for followed Events, from the Events the list holds.
        val eventAlerts = environment.eventAlerts
        if (eventAlerts != null) {
            viewModelScope.launch {
                combine(environment.events.events, environment.follows.followed, environment.events.confirmed) { events, _, confirmed -> events to confirmed }
                    .collect { (events, confirmed) ->
                        // Nothing heard of yet says nothing about which Events exist.
                        if (events.isNotEmpty() || confirmed) {
                            withContext(Dispatchers.IO) { eventAlerts.sync(events.map(EventAlerts::updateOf), authoritative = confirmed) }
                        }
                    }
            }
        }
    }

    private suspend fun loadSettings() {
        _settings.value = withContext(Dispatchers.IO) { environment.settings() }
    }

    /**
     * The screen is visible: refresh now (that covers coming to the foreground) and then every
     * refresh interval until [onHidden].
     */
    fun onVisible() {
        if (loop?.isActive == true) return
        loop = viewModelScope.launch {
            while (true) {
                loadSettings()
                controller.refresh()
                // Events are best effort and come with the list; a failure says nothing here.
                environment.events.refresh()
                // Only fetches when opted in and what is held has expired or is for another place.
                environment.ownSky.refresh(environment.home.value)
                // While a Launch is in the tracker's window the list follows it closely, so a liftoff or a hold shows within a minute (#55).
                val tracking = (controller.state.value as? LaunchListState.Loaded)?.launches?.any { FlightTracker.inWindow(it, environment.wallClock.instant()) } == true
                delay(if (tracking) minOf(TRACKING_REFRESH_MS, _settings.value.refreshEvery.toMillis()) else _settings.value.refreshEvery.toMillis())
            }
        }
    }

    fun onHidden() {
        loop?.cancel()
        loop = null
    }

    /** Pull-to-refresh and Retry. */
    fun refresh() {
        viewModelScope.launch { controller.refresh() }
    }

    private companion object {
        const val TRACKING_REFRESH_MS = 45_000L
        const val RETRY_TIMELINE_MS = 60_000L
    }

    class Factory(private val environment: LaunchListEnvironment) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LaunchListViewModel(environment) as T
    }
}
