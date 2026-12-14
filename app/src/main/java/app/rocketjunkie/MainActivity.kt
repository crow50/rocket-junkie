package app.rocketjunkie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.rocketjunkie.launches.HttpLaunchListFetcher
import app.rocketjunkie.launches.LaunchListCache
import app.rocketjunkie.launches.LaunchListRepository
import app.rocketjunkie.launches.LaunchListRoute

class MainActivity : ComponentActivity() {
    companion object {
        /** Id of the Launch whose page to open, set when the user taps an alert. */
        const val EXTRA_LAUNCH_ID = "app.rocketjunkie.LAUNCH_ID"
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = LaunchListRepository(HttpLaunchListFetcher(BuildConfig.API_BASE_URL), LaunchListCache(this))
        setContent {
            MaterialTheme {
                Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
                    Box(Modifier.padding(padding)) { LaunchListRoute(repository) }
                }
            }
        }
    }
}
