package app.rocketjunkie.launchlist

import android.os.SystemClock
import app.rocketjunkie.alerts.ExactAlarmSetup
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.LaunchUpdate
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.follow.visibilitiesAtHome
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
import org.json.JSONException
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
) : Clocks {
    override fun now() = Moment(wallClock.instant(), elapsedRealtime())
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

    init {
        viewModelScope.launch {
            controller.restore()
            loadSettings()
        }
        // Each list that arrives, and each change of Home, may make Launches worth following.
        viewModelScope.launch {
            combine(controller.state, environment.home, environment.sightings.config, ::Triple).collect { (state, home, config) ->
                if (state is LaunchListState.Loaded) {
                    withContext(Dispatchers.IO) {
                        environment.follows.autoFollow(visibilitiesAtHome(state.launches, home, config))
                    }
                }
            }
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
                        withContext(Dispatchers.IO) { alerts.sync(state.launches.map(LaunchUpdate::of)) }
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
                delay(_settings.value.refreshEvery.toMillis())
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

    class Factory(private val environment: LaunchListEnvironment) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LaunchListViewModel(environment) as T
    }
}

/**
 * Brings alerts in step with the list saved on the phone, for when something outside the app (the user
 * allowing exact alarms) means reminders should be set again and the app is not open to do it.
 */
fun LaunchListEnvironment.resyncAlertsFromSavedList() {
    val alerts = alerts ?: return
    val saved = cache.load() ?: return
    // As for a list just read: one from before the backend's first poll says nothing about which Launches exist.
    if (saved.freshness.dataAsOf == null) return
    val parsed = try {
        LaunchListJson.parse(saved.body, saved.freshness.serverTime)
    } catch (e: JSONException) {
        return
    }
    alerts.sync(parsed.launches.map(LaunchUpdate::of))
}
