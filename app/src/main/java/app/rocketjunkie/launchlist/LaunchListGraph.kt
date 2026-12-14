package app.rocketjunkie.launchlist

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.rocketjunkie.BuildConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant

/** The two clocks the screen reads: the phone's wall clock and the monotonic one. */
data class Moment(val wall: Instant, val elapsedMillis: Long)

/** Everything the list screen depends on, so a test can swap the network and the clocks for fixtures. */
class LaunchListEnvironment(
    val source: LaunchSource,
    val cache: LaunchCache,
    val settings: () -> LaunchListSettings,
    val wallClock: Clock = Clock.systemUTC(),
    val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
) {
    fun now() = Moment(wallClock.instant(), elapsedRealtime())
}

object LaunchListGraph {
    /**
     * Builds the environment for the app. The base URL is the `rocketjunkie.apiBaseUrl` build
     * setting, so a build can point at a fixture server. Tests replace this to avoid the network.
     */
    @Volatile
    var environmentFactory: (Context) -> LaunchListEnvironment = { context ->
        val settings = LaunchListSettingsStore(context)
        LaunchListEnvironment(
            source = HttpLaunchSource(BuildConfig.API_BASE_URL, userAgent = "RocketJunkie/${BuildConfig.VERSION_NAME}"),
            cache = SharedPreferencesLaunchCache(context),
            settings = settings::settings,
        )
    }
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

    private var loop: Job? = null

    /**
     * The screen is visible: refresh now (that covers coming to the foreground) and then every
     * refresh interval until [onHidden].
     */
    fun onVisible() {
        if (loop?.isActive == true) return
        loop = viewModelScope.launch {
            while (true) {
                controller.refresh()
                delay(environment.settings().refreshEvery.toMillis())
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
