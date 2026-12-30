package app.rocketjunkie.events

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.rocketjunkie.alerts.SubjectKey
import app.rocketjunkie.launchlist.LaunchListJson
import app.rocketjunkie.launchlist.rememberMoment
import app.rocketjunkie.launchpage.LaunchPageEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

/** The id an Event's page goes by in the app's page stack, apart from every Launch's. */
fun eventPageKey(eventId: String) = SubjectKey.Event(eventId).wireKey

fun isEventPageKey(key: String) = SubjectKey.parse(key) is SubjectKey.Event

/** The page of the Event with [id] (its own id, not the stack key). */
@Composable
fun EventPageRoute(
    environment: LaunchPageEnvironment,
    id: String,
    onBack: () -> Unit,
    onOpenLaunch: (String) -> Unit,
    /** A Stream to select and start playing, from a live item on the list; null to just open the page. */
    watchStreamId: String? = null,
) {
    val controller = remember(environment, id) {
        EventPageController(id, environment.eventSource, environment.cache, environment.wallClock, environment.elapsedRealtime)
    }
    val state by controller.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    // Like the Launch page: refresh on becoming visible, then on the interval, only while visible.
    LaunchedEffect(controller, lifecycle) {
        controller.restore()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val settings = withContext(Dispatchers.IO) { environment.settings() }
                controller.refresh()
                delay(settings.refreshEvery.toMillis())
            }
        }
    }
    // The names of the Launches the phone has, from the list's saved copy, to label the Launch an Event is about.
    val names = remember(environment, id) {
        val cached = environment.listCache.load()
        try {
            cached?.let { LaunchListJson.parse(it.body, it.freshness.serverTime).launches.associate { l -> l.id to l.name } }.orEmpty()
        } catch (e: JSONException) {
            emptyMap()
        }
    }
    val followed by environment.follows.followed.collectAsState()
    EventPageScreen(
        state = state,
        moment = rememberMoment(environment),
        onBack = onBack,
        onRetry = { scope.launch { controller.refresh() } },
        onOpenLaunch = onOpenLaunch,
        launchNames = { names[it] },
        watchStreamId = watchStreamId,
        followed = eventFollowKey(id) in followed,
        onFollow = { environment.follows.set(eventFollowKey(id), it) },
    )
}
