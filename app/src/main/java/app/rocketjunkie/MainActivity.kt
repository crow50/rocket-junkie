package app.rocketjunkie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.rocketjunkie.launchlist.LaunchListGraph
import app.rocketjunkie.launchlist.LaunchListRoute
import app.rocketjunkie.launchlist.LaunchListViewModel
import app.rocketjunkie.launchlist.LaunchPlaceholderScreen

class MainActivity : ComponentActivity() {
    companion object {
        /** Id of the Launch whose page to open, set when the user taps an alert. */
        const val EXTRA_LAUNCH_ID = "app.rocketjunkie.LAUNCH_ID"
    }

    private val viewModel: LaunchListViewModel by viewModels {
        LaunchListViewModel.Factory(LaunchListGraph.environmentFactory(applicationContext))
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
        setContent {
            MaterialTheme {
                // Only one destination so far, so a saved id stands in for a navigation library.
                var openLaunchId by rememberSaveable { mutableStateOf<String?>(null) }
                val id = openLaunchId
                if (id == null) {
                    LaunchListRoute(viewModel, onOpen = { openLaunchId = it })
                } else {
                    BackHandler { openLaunchId = null }
                    LaunchPlaceholderScreen(id, onBack = { openLaunchId = null })
                }
            }
        }
    }
}
