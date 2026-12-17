package app.rocketjunkie

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.rocketjunkie.home.HomeRoute
import app.rocketjunkie.launchlist.LaunchListRoute
import app.rocketjunkie.launchlist.LaunchListViewModel
import app.rocketjunkie.launchpage.LaunchPageRoute
import app.rocketjunkie.theme.RocketJunkieTheme
import app.rocketjunkie.theme.ThemeStore

class MainActivity : ComponentActivity() {
    companion object {
        /** Id of the Launch whose page to open, set when the user taps an alert. */
        const val EXTRA_LAUNCH_ID = "app.rocketjunkie.LAUNCH_ID"

        /** The list's key among the screens whose state is held; no Launch id is empty. */
        private const val LIST = ""
    }

    private val viewModel: LaunchListViewModel by viewModels {
        LaunchListViewModel.Factory((application as RocketJunkieApp).launchListEnvironment())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Visible means refreshing: on coming to the foreground, then on the refresh interval.
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> viewModel.onVisible()
                    Lifecycle.Event.ON_STOP -> viewModel.onHidden()
                    else -> Unit
                }
            },
        )
        val pages = (application as RocketJunkieApp).launchPageEnvironment()
        // Read before the first frame, so the app never flashes the wrong theme.
        val themes = ThemeStore(this)
        setContent {
            var theme by remember { mutableStateOf(themes.choice()) }
            val dark = theme.isDark(isSystemInDarkTheme())
            // Android 15 draws every app under the system bars. Do the same on older versions, with
            // bar icons that show against the theme's background.
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            RocketJunkieTheme(dark) {
                // The background reaches the screen's edges; what is on it keeps clear of the bars.
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.safeDrawingPadding()) {
                        // Few kinds of screen, so a saved stack of ids and a flag stand in for a navigation library.
                        var openPages by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
                        // The Stream a tap on a live item of the list chose: (Launch id, Stream id).
                        var watchStream by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
                        // Only a visit to Home returns to a screen as it was; going to another starts it afresh.
                        val beneathHome = rememberSaveableStateHolder()
                        // A page already open is returned to, so following a scrub chain back and forth
                        // does not pile up copies.
                        fun open(id: String) {
                            watchStream = null
                            beneathHome.removeState(id)
                            val at = openPages.indexOf(id)
                            openPages = ArrayList(if (at >= 0) openPages.take(at + 1) else openPages + id)
                        }
                        fun watch(id: String, streamId: String) {
                            open(id)
                            watchStream = id to streamId
                        }
                        fun back() {
                            openPages = ArrayList(openPages.dropLast(1))
                            beneathHome.removeState(openPages.lastOrNull() ?: LIST)
                        }
                        // Set where Home is asked for; the screen beneath is returned to.
                        var settingHome by rememberSaveable { mutableStateOf(false) }
                        fun setHome() {
                            settingHome = true
                        }
                        val id = openPages.lastOrNull()
                        if (settingHome) {
                            BackHandler { settingHome = false }
                            HomeRoute((application as RocketJunkieApp).homeStore, onDone = { settingHome = false })
                        } else if (id == null) {
                            beneathHome.SaveableStateProvider(LIST) {
                                LaunchListRoute(viewModel, onOpen = ::open, onWatch = ::watch, onSetHome = ::setHome, theme = theme, onTheme = {
                                    theme = it
                                    themes.save(it)
                                })
                            }
                        } else {
                            BackHandler(onBack = ::back)
                            // Keyed, so nothing of one Launch's page (scroll, open sheet) carries to another.
                            key(id) {
                                beneathHome.SaveableStateProvider(id) {
                                    LaunchPageRoute(
                                        pages, id, onBack = ::back, onOpenLaunch = ::open,
                                        watchStreamId = watchStream?.takeIf { it.first == id }?.second,
                                        onSetHome = ::setHome,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
