// PROTOTYPE (issue #53), throwaway: never merge into main.
// Question: how should the list, the Launch page and "Why am I seeing this?" look?
// Three structurally different variants over the app's real data, switched with the bar at the bottom.
package app.rocketjunkie.prototype

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.rocketjunkie.RocketJunkieApp
import app.rocketjunkie.launchlist.LaunchListState
import app.rocketjunkie.launchlist.LaunchListViewModel
import app.rocketjunkie.launchlist.LaunchTiming
import app.rocketjunkie.launchlist.rememberMoment
import app.rocketjunkie.launchpage.LaunchPageController
import app.rocketjunkie.launchpage.LaunchPageState

private val MOMENTS = listOf("Now", "T−10 min", "T+2:30", "T+9 min", "Unconfirmed")

/** For each moment, how long ago the demo Launch lifted off (negative: still to come). */
private val OFFSETS = listOf(0L, -600L, 150L, 540L, 150L)
private val THEMES = listOf("Auto", "Light", "Dark")

class PrototypeActivity : ComponentActivity() {
    private val viewModel: LaunchListViewModel by viewModels {
        LaunchListViewModel.Factory((application as RocketJunkieApp).launchListEnvironment())
    }

    override fun onStart() {
        super.onStart()
        viewModel.onVisible()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onHidden()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var variant by rememberSaveable { mutableIntStateOf(0) }
            var theme by rememberSaveable { mutableIntStateOf(0) }
            val dark = when (theme) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }
            DisposableEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                onDispose {}
            }
            MaterialTheme(colorScheme = if (dark) NightColours else DayColours, typography = TightType) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.safeDrawingPadding().fillMaxSize()) {
                        Prototype(viewModel, variant)
                        Switcher(
                            label = MOMENTS[variant],
                            theme = THEMES[theme],
                            onPrevious = { variant = (variant + MOMENTS.size - 1) % MOMENTS.size },
                            onNext = { variant = (variant + 1) % MOMENTS.size },
                            onTheme = { theme = (theme + 1) % THEMES.size },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Prototype(viewModel: LaunchListViewModel, variant: Int) {
        val listState by viewModel.state.collectAsState()
        val moment = rememberMoment(viewModel.environment)
        val words = rememberWords()
        var openId by rememberSaveable { mutableStateOf<String?>(null) }
        var why by remember { mutableStateOf<Why?>(null) }
        val loaded = listState as? LaunchListState.Loaded
        if (loaded == null) {
            Text("Waiting for the launch list…", modifier = Modifier.padding(24.dp))
            return
        }
        val rows = remember(loaded.launches, moment.wall.epochSecond) {
            LaunchTiming.rows(loaded.launches, moment.wall, viewModel.settings.value.recentFor)
        }
        // Pretend, for the demo, that one Launch is in its window: USSF-491 if it is still listed.
        val demo = rows.firstOrNull { "USSF-491" in it.launch.name } ?: rows.firstOrNull()
        val liftoffAt = remember(variant) { moment.wall.minusSeconds(OFFSETS[variant]) }
        val flight = demo?.takeIf { variant != 0 }
            ?.let { Flight(it.launch.id, liftoffAt, confirmed = MOMENTS[variant] != "Unconfirmed", DEMO_TIMELINE) }
        val id = openId
        if (id == null) {
            val environment = remember { (application as RocketJunkieApp).launchPageEnvironment() }
            // Read once per list, not on every tick of the countdown.
            val details = remember(loaded.launches) {
                itemsFrom(rows, environment.listCache.load()?.body, moment.wall).associate { it.launch.id to it.detail }
            }
            val items = rows.map { Item(it, details[it.launch.id]) }
            val age = loaded.freshness.age(moment.elapsedMillis, moment.wall)
                ?.let { "Updated ${it.toMinutes()} min ago" } ?: "Waiting for data"
            ListD(items, words, age, flight, moment.wall) { openId = it }
            return
        }
        BackHandler { openId = null }
        val environment = remember { (application as RocketJunkieApp).launchPageEnvironment() }
        val controller = remember(id) {
            LaunchPageController(
                id, environment.source, environment.cache, environment.listCache,
                environment.wallClock, environment.elapsedRealtime,
            )
        }
        LaunchedEffect(controller) { controller.refresh() }
        val state by controller.state.collectAsState()
        val page = state as? LaunchPageState.Loaded
        if (page == null || page.detail.launch.id != id) {
            Text("Loading…", modifier = Modifier.padding(24.dp))
            return
        }
        val timing = LaunchTiming.timing(page.detail.launch, moment.wall)
        val data = PageData(page.detail, timing, words, moment.wall, onBack = { openId = null }, onWhy = { why = it })
        PageD(data, flight?.takeIf { it.launchId == id })
        why?.let { open ->
            val uris = LocalUriHandler.current
            val openSource = open.provenance.sourceUrl?.let { url -> { uris.openUri(url) } }
            ModalBottomSheet(onDismissRequest = { why = null }, sheetState = rememberModalBottomSheetState(true)) {
                WhyA(open, moment.wall, openSource)
            }
        }
    }
}

/** Each row with its detail, read from the list's saved body. */
fun itemsFrom(rows: List<app.rocketjunkie.launchlist.LaunchRow>, body: String?, now: java.time.Instant): List<Item> =
    rows.map { row -> Item(row, body?.let { app.rocketjunkie.launchpage.LaunchDetailJson.fromList(it, row.launch.id, now) }) }

@Composable
private fun Switcher(
    label: String,
    theme: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onTheme: () -> Unit,
    modifier: Modifier,
) {
    Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = MaterialTheme.shapes.extraLarge, shadowElevation = 6.dp, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val colour = MaterialTheme.colorScheme.inverseOnSurface
            TextButton(onClick = onPrevious) { Text("◀", color = colour) }
            Text(label, color = colour, style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = onNext) { Text("▶", color = colour) }
            TextButton(onClick = onTheme) { Text("Theme: $theme", color = colour) }
        }
    }
}
