package app.rocketjunkie.launches

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The Launch list fed by [repository], with a clock that ticks every second for the countdowns. */
@Composable
fun LaunchListRoute(repository: LaunchListRepository, clock: Clock = Clock.systemUTC()) {
    var state by remember { mutableStateOf<LaunchListState>(LaunchListState.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        state = LaunchListState.Loading
        state = withContext(Dispatchers.IO) { repository.load() }
    }
    var now by remember { mutableStateOf(clock.instant()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = clock.instant()
            delay(1_000 - now.toEpochMilli() % 1_000)
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    LaunchListScreen(state, now, ZoneId.systemDefault(), locale, onRetry = { attempt++ })
}
