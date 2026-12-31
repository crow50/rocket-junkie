package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.SightingQuestion
import app.rocketjunkie.weather.InMemoryOwnSkyPersistence
import app.rocketjunkie.weather.OwnSky
import app.rocketjunkie.weather.SkyFetcher
import app.rocketjunkie.weather.SkyForecast
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import java.time.Duration
import java.time.Instant

/**
 * Immutable point-in-time snapshot of all device-local Visibility inputs (#222):
 * Home, tuned Visibility thresholds, opt-in local sky cover forecast, and past Sighting answers.
 */
data class VisibilitySnapshot(
    val home: GeoPoint? = null,
    val config: VisibilityConfig = VisibilityConfig.Default,
    val skyForecast: SkyForecast? = null,
    val sightings: List<Sighting> = emptyList(),
) {
    /** What [launch] has to show about Visibility from [home], or null when it has none. */
    fun of(launch: ApiLaunch): LaunchVisibility? = launchVisibility(launch, home, config, skyForecast)

    /** The Visibility level of [launch] from [home], or null when it has no estimate. */
    fun visibilityOf(launch: ApiLaunch): Visibility? = of(launch).estimate?.visibility

    /** Whether [launch] is Likely or Possible to be seen from [home]. */
    fun isVisible(launch: ApiLaunch): Boolean =
        visibilityOf(launch).let { it == Visibility.Likely || it == Visibility.Possible }

    /** Visibility level for each Launch, keyed by id (for auto-follow). */
    fun visibilitiesOf(launches: List<ApiLaunch>): Map<String, Visibility?> =
        launches.associate { it.id to visibilityOf(it) }

    /** Context captured alongside a Sighting answer about [launch]. */
    fun sightingContextFor(launch: ApiLaunch): SightingContext? =
        sightingContext(launch, home, config, skyForecast)

    /** The Launch to ask "Did you see it?" about at [now], or null when there is none. */
    fun launchToAskAbout(
        launches: List<ApiLaunch>,
        followed: Set<String>,
        now: Instant,
        askAfter: Duration,
        recentFor: Duration,
    ): ApiLaunch? = launchToAskAbout(launches, followed, home, sightings, now, askAfter, recentFor, config)
}

/**
 * UI bundle for screens and cards that render Visibility chips, explanations, and the "Set your location" prompt.
 * Replaces threading `home`, `visibilityConfig`, `skyForecast`, `onSetHome`, and `onResetTuning` separately.
 */
data class VisibilityUi(
    val snapshot: VisibilitySnapshot = VisibilitySnapshot(),
    val onSetHome: () -> Unit = {},
    val onResetTuning: () -> Unit = {},
) {
    val skyForecast: SkyForecast? get() = snapshot.skyForecast

    fun of(launch: ApiLaunch): LaunchVisibility? = snapshot.of(launch)
}

/**
 * Single owner of device-local Visibility state (#222): combines [home], [sightings] (answers + tuned
 * thresholds), and [ownSky] (opt-in local sky cover) using standard `kotlinx.coroutines.flow.combine`.
 * Everything here stays on the phone (ADR-0002).
 */
class LocalVisibility(
    val home: StateFlow<GeoPoint?> = MutableStateFlow(null),
    val sightings: SightingStore = SightingStore(InMemorySightingPersistence()),
    val ownSky: OwnSky = OwnSky(InMemoryOwnSkyPersistence(), SkyFetcher { _, _, _ -> null }),
) {
    /** Current point-in-time snapshot, readable synchronously (e.g. quiet-hours override or initial frame). */
    fun current(): VisibilitySnapshot = VisibilitySnapshot(
        home = home.value,
        config = sightings.config.value,
        skyForecast = ownSky.forecast.value,
        sightings = sightings.sightings.value,
    )

    /** Reactive stream of [VisibilitySnapshot], updating whenever Home, sightings/tuning, or sky forecast changes. */
    val updates: Flow<VisibilitySnapshot> = combine(
        home,
        sightings.config,
        ownSky.forecast,
        sightings.sightings,
    ) { h, cfg, sky, answers -> VisibilitySnapshot(h, cfg, sky, answers) }

    /** Keeps [ownSky]'s forecast fresh whenever Home or the user's opt-in changes. */
    suspend fun keepSkyFresh() {
        combine(ownSky.enabled, home) { _, h -> h }.collect { h -> ownSky.refresh(h) }
    }

    /** Refreshes the opt-in forecast for the current Home (no-op when off or still fresh). */
    suspend fun refreshSky() = ownSky.refresh(home.value)

    /** Whether [launch] is Likely or Possible to be seen under the current local state. */
    fun isVisible(launch: ApiLaunch): Boolean = current().isVisible(launch)

    /**
     * Builds the "Did you see it?" [SightingQuestion] for [launches] at [now], or null when nothing is due.
     * Answering records the answer with the matching [SightingContext] in [sightings].
     */
    fun sightingQuestionFor(
        snapshot: VisibilitySnapshot,
        launches: List<ApiLaunch>,
        followed: Set<String>,
        now: Instant,
        askAfter: Duration,
        recentFor: Duration,
    ): SightingQuestion? = snapshot
        .launchToAskAbout(launches, followed, now, askAfter, recentFor)
        ?.let { launch ->
            SightingQuestion(launch) { answer, reason ->
                sightings.answer(launch.id, answer, reason, snapshot.sightingContextFor(launch))
            }
        }

    /** Restores the starting Visibility thresholds and forgets every Sighting answer. */
    fun resetTuning() = sightings.reset()
}
