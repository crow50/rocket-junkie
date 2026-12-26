package app.rocketjunkie.launchpage

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.launchlist.Clocks
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.LaunchCache
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.SightingQuestion
import app.rocketjunkie.launchlist.rememberMoment
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.InMemorySightingPersistence
import app.rocketjunkie.visibility.SightingStore
import app.rocketjunkie.visibility.launchToAskAbout
import app.rocketjunkie.visibility.sightingContext
import app.rocketjunkie.weather.InMemoryOwnSkyPersistence
import app.rocketjunkie.weather.OwnSky
import app.rocketjunkie.weather.SkyFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock

/** Everything a Launch page depends on, so a test can swap the network and the clocks for fixtures. */
class LaunchPageEnvironment(
    val source: LaunchDetailSource,
    val cache: LaunchDetailCache,
    val listCache: LaunchCache,
    val settings: () -> LaunchListSettings,
    val wallClock: Clock = Clock.systemUTC(),
    val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
    /** The Launches the user follows; the same store as the list's. */
    val follows: FollowStore = FollowStore(InMemoryFollowPersistence()),
    /** Home as the device has it, or null if the user has not set one; the same as the list's. */
    val home: StateFlow<GeoPoint?> = MutableStateFlow(null),
    /** The user's answers and the thresholds they tune; the same store as the list's. */
    val sightings: SightingStore = SightingStore(InMemorySightingPersistence()),
    /** "Weather where you are" and its forecast; the same as the list's. */
    val ownSky: OwnSky = OwnSky(InMemoryOwnSkyPersistence(), SkyFetcher { _, _, _ -> null }),
    /** Where an Event's page comes from (#29); nothing unless the app wires it. */
    val eventSource: LaunchDetailSource = LaunchDetailSource { _, _ -> FetchResult.Unavailable(offline = false) },
) : Clocks {
    override fun now() = Moment(wallClock.instant(), elapsedRealtime())
}

/** The page of the Launch with [id]. It needs nothing else, so anything can link to it. */
@Composable
fun LaunchPageRoute(
    environment: LaunchPageEnvironment,
    id: String,
    onBack: () -> Unit,
    onOpenLaunch: (String) -> Unit,
    /** A Stream to select and start playing, from a live item on the list; null to just open the page. */
    watchStreamId: String? = null,
    /** Opens the screen where Home is set. */
    onSetHome: () -> Unit = {},
) {
    val controller = remember(environment, id) {
        LaunchPageController(
            id, environment.source, environment.cache, environment.listCache,
            environment.wallClock, environment.elapsedRealtime,
        )
    }
    val state by controller.state.collectAsState()
    var settings by remember { mutableStateOf(LaunchListSettings()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    // Like the list: refresh on becoming visible, then on the interval, only while visible.
    LaunchedEffect(controller, lifecycle) {
        controller.restore()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                settings = withContext(Dispatchers.IO) { environment.settings() }
                controller.refresh()
                delay(settings.refreshEvery.toMillis())
            }
        }
    }
    val followed by environment.follows.followed.collectAsState()
    val home by environment.home.collectAsState()
    val tuned by environment.sightings.config.collectAsState()
    val sky by environment.ownSky.forecast.collectAsState()
    val answers by environment.sightings.sightings.collectAsState()
    val moment = rememberMoment(environment)
    // The same question as the list's, asked here too: this is where the viewer is while watching the stream.
    // Looked at again each minute, as on the list. One answer clears both.
    val question = remember(state, followed, home, answers, tuned, sky, settings.askAfter, settings.recentFor, moment.wall.epochSecond / 60) {
        (state as? LaunchPageState.Loaded)?.detail?.launch
            ?.let { launchToAskAbout(listOf(it), followed, home, answers, moment.wall, settings.askAfter, settings.recentFor, tuned) }
            ?.let { launch ->
                SightingQuestion(launch) { answer, reason ->
                    environment.sightings.answer(launch.id, answer, reason, sightingContext(launch, home, tuned, sky))
                }
            }
    }
    LaunchPageScreen(
        state = state,
        moment = moment,
        settings = settings,
        onBack = onBack,
        onRetry = { scope.launch { controller.refresh() } },
        onOpenLaunch = onOpenLaunch,
        watchStreamId = watchStreamId,
        followed = id in followed,
        onFollow = { environment.follows.set(id, it) },
        home = home,
        onSetHome = onSetHome,
        visibilityConfig = tuned,
        skyForecast = sky,
        onResetTuning = environment.sightings::reset,
        sightingQuestion = question,
    )
}
