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
import app.rocketjunkie.launchlist.rememberMoment
import app.rocketjunkie.launchlist.rememberSightingQuestion
import app.rocketjunkie.visibility.LocalVisibility
import app.rocketjunkie.visibility.VisibilityUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    /** Device-local Visibility state (Home, tuned Sighting thresholds, and opt-in local sky cover; #222). */
    val visibility: LocalVisibility = LocalVisibility(),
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
    val localVisibility = environment.visibility
    val visibilitySnapshot by localVisibility.updates.collectAsState(initial = localVisibility.current())
    val moment = rememberMoment(environment)
    // The same question as the list's, asked here too: this is where the viewer is while watching the stream.
    val launch = (state as? LaunchPageState.Loaded)?.detail?.launch
    val question = rememberSightingQuestion(localVisibility, visibilitySnapshot, launch?.let(::listOf), followed, moment, settings)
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
        visibility = VisibilityUi(visibilitySnapshot, onSetHome = onSetHome, onResetTuning = localVisibility::resetTuning),
        sightingQuestion = question,
    )
}
