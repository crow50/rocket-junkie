package app.rocketjunkie.launchpage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.imagery.NasaSection
import app.rocketjunkie.imagery.NasaSubject
import app.rocketjunkie.imagery.nasaWhyKey
import app.rocketjunkie.imagery.nasaWhys
import app.rocketjunkie.follow.FollowButton
import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.Centered
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.launchlist.LaunchTiming
import app.rocketjunkie.launchlist.SightingQuestion
import app.rocketjunkie.launchlist.SightingQuestionCard
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.RowTiming
import app.rocketjunkie.launchlist.StatusBanners
import app.rocketjunkie.launchlist.StatusLine
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.launchlist.TimingText
import app.rocketjunkie.launchlist.currentLocale
import app.rocketjunkie.theme.BigCountdown
import app.rocketjunkie.theme.Flame
import app.rocketjunkie.theme.Pill
import app.rocketjunkie.theme.PlayBadge
import app.rocketjunkie.theme.SectionLabel
import app.rocketjunkie.theme.Sky
import app.rocketjunkie.theme.SkyDim
import app.rocketjunkie.theme.SkyText
import app.rocketjunkie.visibility.ExplainedVisibilityChip
import app.rocketjunkie.weather.SkyForecast
import app.rocketjunkie.visibility.VisibilityConfig
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.LaunchVisibility
import app.rocketjunkie.visibility.SetHomePrompt
import app.rocketjunkie.visibility.estimate
import app.rocketjunkie.visibility.launchVisibility
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.CountOnce
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.watch.LocalStreamPlayer
import app.rocketjunkie.watch.PictureInPictureWhen
import app.rocketjunkie.watch.PickerEntry
import app.rocketjunkie.watch.Playback
import app.rocketjunkie.watch.PlayerFailure
import app.rocketjunkie.watch.StreamLabel
import app.rocketjunkie.watch.StreamPlayback
import app.rocketjunkie.watch.LocalWatchChoices
import app.rocketjunkie.watch.WatchChoice
import app.rocketjunkie.watch.WatchDecision
import app.rocketjunkie.watch.WatchNotice
import app.rocketjunkie.watch.rememberInPictureInPicture
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

@Composable
fun LaunchPageScreen(
    state: LaunchPageState,
    moment: Moment,
    settings: LaunchListSettings,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenLaunch: (String) -> Unit,
    /** The Stream to choose and start playing as the page opens (from a live item on the list), if any. */
    watchStreamId: String? = null,
    /** Whether the user follows this Launch. */
    followed: Boolean = false,
    onFollow: (Boolean) -> Unit = {},
    /** Home, from which the Launch's Visibility is estimated; null until the user sets it. */
    home: GeoPoint? = null,
    /** Opens the screen where Home is set. */
    onSetHome: () -> Unit = {},
    /** The Visibility thresholds as the user's answers have tuned them. */
    visibilityConfig: VisibilityConfig = VisibilityConfig.Default,
    onResetTuning: () -> Unit = {},
    /** "Did you see it?" for this Launch, when it is time to ask; the same question as at the top of the list. */
    sightingQuestion: SightingQuestion? = null,
    /** The forecast for Home when the user opted in to "Weather where you are"; null otherwise. */
    skyForecast: SkyForecast? = null,
) {
    // In a picture-in-picture window the page is just the player.
    val inPip = rememberInPictureInPicture()
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!inPip) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(stringResource(R.string.back))
                    }
                    Spacer(Modifier.weight(1f))
                    if (state is LaunchPageState.Loaded) {
                        FollowButton(
                            launchName = state.detail.launch.name,
                            followed = followed,
                            onFollow = onFollow,
                            withLabel = true,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
            when (state) {
                LaunchPageState.Loading -> Centered {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.page_loading), modifier = Modifier.padding(top = 12.dp))
                }
                LaunchPageState.NotFound -> Centered {
                    Text(stringResource(R.string.page_not_found), style = MaterialTheme.typography.titleLarge)
                }
                is LaunchPageState.Unavailable -> Centered {
                    val title = if (state.offline) R.string.list_offline_title else R.string.page_error_title
                    val body = if (state.offline) R.string.page_offline_body else R.string.list_error_body
                    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(body), modifier = Modifier.padding(vertical = 8.dp))
                    Button(onClick = onRetry) { Text(stringResource(R.string.list_retry)) }
                }
                is LaunchPageState.Loaded -> LoadedPage(state, moment, settings, inPip, onOpenLaunch, watchStreamId, home, onSetHome, visibilityConfig, onResetTuning, sightingQuestion, skyForecast)
            }
        }
    }
}

@Composable
private fun LoadedPage(
    state: LaunchPageState.Loaded,
    moment: Moment,
    settings: LaunchListSettings,
    inPip: Boolean,
    onOpenLaunch: (String) -> Unit,
    watchStreamId: String?,
    home: GeoPoint?,
    onSetHome: () -> Unit,
    visibilityConfig: VisibilityConfig,
    onResetTuning: () -> Unit,
    sightingQuestion: SightingQuestion?,
    skyForecast: SkyForecast?,
) {
    val locale = currentLocale()
    val zone = ZoneId.systemDefault()
    val display = remember(locale, zone) { TimeDisplay(locale, zone) }
    val detail = state.detail
    val launch = detail.launch
    var openWhy by rememberSaveable { mutableStateOf<String?>(null) }
    val visibility = remember(launch, home, visibilityConfig, skyForecast) { launchVisibility(launch, home, visibilityConfig, skyForecast) }
    val whys = whys(state, display)
    fun why(key: String): (@Composable () -> Unit)? =
        whys[key]?.let { why -> { WhyButton(why.subject) { openWhy = key } } }
    val entries = remember(detail.streams) { StreamPlayback.picker(detail.streams) }
    // The Stream the user chose; until they choose, the best one. Pinned once playing, so a refresh that
    // re-ranks the Streams never changes the video under them. If a pinned Stream is withdrawn, the
    // panel goes back to inviting a tap on the best one rather than starting another video.
    // A Stream chosen on the list starts the page already watching it, if the Launch still has it.
    val startWith = entries.firstOrNull { it.stream.id == watchStreamId && it.playback is Playback.Embedded }
    var pickedId by rememberSaveable { mutableStateOf(startWith?.stream?.id) }
    val uris = LocalUriHandler.current
    val choices = LocalWatchChoices.current
    // A page that opens already on a Stream still asks first, until the notice has been answered (#172).
    var playing by rememberSaveable { mutableStateOf(startWith != null && choices.decide() == WatchDecision.PLAY_HERE) }
    // The Stream waiting for the answer to the notice, if the notice is showing.
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<Pair<String, PlayerFailure>?>(null) }
    val usage = LocalUsage.current
    // A page that opens already playing (a live item of the strip, a "Stream is live" alert) is a start too,
    // counted once: a rotation or a restored page must not count it again.
    var openedPlaying by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startWith?.stream?.id) {
        if (startWith != null && !openedPlaying) {
            openedPlaying = true
            when (choices.decide()) {
                WatchDecision.PLAY_HERE -> usage(UsageEvent.StreamStartedInApp)
                WatchDecision.ASK -> asking = startWith.stream.id
                WatchDecision.OPEN_IN_YOUTUBE -> {
                    usage(UsageEvent.StreamStartedExternal)
                    uris.openWebPage(StreamPlayback.openInYouTube((startWith.playback as Playback.Embedded).videoId))
                }
            }
        }
    }
    val selected = entries.firstOrNull { it.stream.id == pickedId } ?: StreamPlayback.default(entries)
    val failure = failed?.takeIf { it.first == selected?.stream?.id }?.second
    val embedded = selected?.playback as? Playback.Embedded
    val watching = playing && embedded != null && selected.stream.id == pickedId
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    PictureInPictureWhen(enabled = watching && failure == null && embedded.pictureInPicture == true)
    /** Watching starts at the top of the page, where the player is fully in view. */
    fun startHere(entry: PickerEntry) {
        pickedId = entry.stream.id
        playing = true
        failed = null
        usage(UsageEvent.StreamStartedInApp)
        scope.launch { scroll.animateScrollTo(0) }
    }
    fun openInYouTube(playback: Playback.Embedded) {
        usage(UsageEvent.StreamStartedExternal)
        uris.openWebPage(StreamPlayback.openInYouTube(playback.videoId))
    }
    fun watch(entry: PickerEntry) {
        when (val playback = entry.playback) {
            is Playback.Embedded -> when (choices.decide()) {
                WatchDecision.PLAY_HERE -> startHere(entry)
                WatchDecision.OPEN_IN_YOUTUBE -> openInYouTube(playback)
                WatchDecision.ASK -> asking = entry.stream.id
            }
            is Playback.OpenLink -> {
                usage(UsageEvent.StreamStartedExternal)
                uris.openWebPage(playback.url)
            }
        }
    }
    asking?.let { id ->
        entries.firstOrNull { it.stream.id == id }?.let { entry ->
            val playback = entry.playback as Playback.Embedded
            WatchNotice(
                onWatchHere = {
                    choices.answer(WatchChoice.WATCH_HERE)
                    asking = null
                    startHere(entry)
                },
                onOpenInYouTube = {
                    choices.answer(WatchChoice.OPEN_IN_YOUTUBE)
                    asking = null
                    openInYouTube(playback)
                },
                onCancel = { asking = null },
            )
        }
    }
    val side = if (inPip) 0.dp else 16.dp
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = side, end = side, bottom = if (inPip) 0.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!inPip) {
            // Which Launch this is, before anything about it.
            Text(launch.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            StatusLine(launch)
            sightingQuestion?.let { SightingQuestionCard(it) }
            visibility.estimate?.let { ExplainedVisibilityChip(launch.id, it, onSetHome, onResetTuning = onResetTuning, padWeather = launch.padWeather, ownSky = skyForecast) }
            ScrubBanners(
                state = state,
                display = display,
                onOpenLaunch = onOpenLaunch,
                whyScrubbed = why(SCRUB),
                whyPrevious = why(PREVIOUS),
            )
        }

        WatchPanel(
            skySeed = launch.id.hashCode(),
            finished = launch.state.isOutcome,
            entry = selected,
            mode = when {
                !watching -> WatchMode.Idle // `watching` includes embedded != null, so embedded is set below
                failure != null -> WatchMode.Failed(failure, embedded.videoId)
                else -> WatchMode.Playing(embedded.videoId)
            },
            inPip = inPip,
            why = selected?.let { why(streamKey(it.stream)) },
            onWatch = { selected?.let(::watch) },
            onFailure = { code ->
                selected?.let {
                    // The player may report the same Stream failing more than once; it is one failure.
                    if (failed?.first != it.stream.id) usage(UsageEvent.StreamFailed)
                    failed = it.stream.id to StreamPlayback.failure(code)
                }
            },
        )

        if (!inPip) {
            When(detail, moment, display)

            // Lower down than an estimate would be, so asking never pushes Watch off the top.
            if (visibility == LaunchVisibility.NeedsHome) SetHomePrompt(onSetHome)

            // Choosing one makes it the Stream above; the one it replaces joins the list.
            val others = entries.filterNot { it === selected }
            if (others.isNotEmpty()) {
                SectionLabel(stringResource(R.string.section_other_streams))
                CardGroup(others) { entry ->
                    val stream = entry.stream
                    val by = listOfNotNull(stream.publisher, stream.language).joinToString(" · ")
                    LinkRow(
                        mark = if (entry.playback is Playback.Embedded) "▶" else "↗",
                        title = streamTitle(stream),
                        under = by,
                        label = labelText(entry.label),
                        live = stream.live,
                        onClick = { watch(entry) },
                        why = why(streamKey(stream)),
                    )
                }
            }

            SectionLabel(stringResource(R.string.section_mission))
            if (detail.mission != null || detail.missionDescription != null) {
                Fact(detail.mission ?: stringResource(R.string.fact_mission)) {
                    detail.missionDescription?.let { Text(it) }
                }
            }
            if (launch.rocket != null || detail.agency != null) {
                Fact(stringResource(R.string.fact_rocket)) {
                    launch.rocket?.let { Text(it, fontWeight = FontWeight.SemiBold) }
                    detail.agency?.let { Text(stringResource(R.string.fact_flown_by, it)) }
                }
            }
            // The pad's map sits with the pad; every other Reference is listed to read.
            val (maps, pages) = detail.references.partition { it.about == "pad" && it.kind == "map" }
            launch.padName?.let { pad ->
                Fact(stringResource(R.string.fact_pad)) {
                    Text(pad, fontWeight = FontWeight.SemiBold)
                    maps.forEach { MapLink(it, why(referenceKey(it))) }
                }
            }

            // What LL2 lists of the rocket, once the Launch has had a detailed lookup.
            detail.rocketDetail?.let { rocketDetail ->
                val format = remember(locale) { RocketFormat(locale) }
                val resources = LocalContext.current.resources
                val launched = launch.state == LaunchState.IN_FLIGHT || launch.state.isOutcome
                val cards = rocketCards(rocketDetail, format, display, resources, launched, launch.padPosition)
                for (section in RocketSection.entries) {
                    val ofSection = cards.filter { it.section == section }
                    if (ofSection.isEmpty()) continue
                    SectionLabel(stringResource(if (section == RocketSection.ROCKET) R.string.section_rocket else R.string.section_landing))
                    ofSection.forEach { RocketCardFact(it, why(ROCKET)) }
                }
            }

            // What LL2 lists as planned for this Launch, once a detailed lookup has shown a timeline (#107). Nothing when there is none.
            detail.timeline?.takeIf { it.steps.isNotEmpty() }?.let { TimelineSection(it, launch, display, why(TIMELINE)) }

            // Pictures from NASA's library that matched this mission, when there are any (#31).
            NasaSection(detail.images, onWhy = { openWhy = nasaWhyKey(it) })

            if (pages.isNotEmpty()) {
                SectionLabel(stringResource(R.string.section_read_up))
                CardGroup(pages) { reference ->
                    val type = referenceType(reference)
                    LinkRow(
                        mark = if (reference.kind == "wikipedia") "W" else "↗",
                        title = reference.aboutName ?: type,
                        under = if (reference.aboutName == null) "" else type,
                        label = null,
                        live = false,
                        onClick = { uris.openWebPage(reference.url) },
                        why = why(referenceKey(reference)),
                    )
                }
            }

            // The page already has side padding, so the banners add none.
            StatusBanners(state.freshness, state.offline, state.refreshFailed, moment, settings, sidePadding = 0.dp)
        }
    }

    // The item may be gone after a refresh; then there is nothing left to explain.
    whys[openWhy]?.let { why ->
        val now = state.freshness.serverNow(moment.elapsedMillis, moment.wall)
        WhySheet(why, now, display, onDismiss = { openWhy = null })
    }
}

/** What one info control explains. */
internal data class Why(
    val subject: String,
    val provenance: Provenance,
    val statement: String? = null,
    val evidence: String? = null,
)

private const val SCRUB = "scrub"
private const val PREVIOUS = "previous"
private const val ROCKET = "rocket"
private const val TIMELINE = "timeline"
private fun streamKey(stream: ApiStream) = "stream:${stream.id}"
private fun referenceKey(reference: ApiReference) = "reference:${reference.id}"

/** Everything on the page that can be explained: each Stream, Reference and inferred fact. */
@Composable
private fun whys(state: LaunchPageState.Loaded, display: TimeDisplay): Map<String, Why> = buildMap {
    val detail = state.detail
    putAll(nasaWhys(detail.images, NasaSubject.LAUNCH, display))
    val resources = LocalContext.current.resources
    detail.streams.forEach {
        put(streamKey(it), Why(streamTitle(it), it.provenance, statement = stringResource(R.string.statement_stream)))
    }
    detail.references.forEach {
        put(referenceKey(it), Why(referenceLabel(it), it.provenance, statement = referenceStatement(it, resources)))
    }
    detail.rocketDetail?.let { put(ROCKET, Why(stringResource(R.string.rocket_details), it.provenance, statement = stringResource(R.string.statement_rocket))) }
    detail.timeline?.let { put(TIMELINE, Why(stringResource(R.string.timeline_subject), it.provenance, statement = stringResource(R.string.statement_timeline))) }
    detail.scrub?.let { scrub ->
        scrub.provenance?.let { put(SCRUB, Why(stringResource(R.string.scrub_this_try), it, evidence = scrub.evidence)) }
    }
    // What makes this a retry is the earlier try's scrub.
    state.previous?.scrub?.let { scrub ->
        scrub.provenance?.let { put(PREVIOUS, Why(stringResource(R.string.scrub_previous_subject), it, evidence = scrub.evidence)) }
    }
}

@Composable
internal fun streamTitle(stream: ApiStream): String = stream.title ?: stringResource(R.string.stream_untitled)

@Composable
internal fun WhyButton(subject: String, onClick: () -> Unit) {
    val description = stringResource(R.string.why_about, subject)
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) { Text("ⓘ") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhySheet(why: Why, now: Instant, display: TimeDisplay, onDismiss: () -> Unit) {
    val sheet = provenanceSheet(why.provenance, why.statement, why.evidence, now, LocalContext.current.resources, display)
    // Read here: the sheet is its own window, which would bring the platform's handler back.
    val uris = LocalUriHandler.current
    CountOnce(UsageEvent.ProvenanceSheetOpened)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(stringResource(R.string.why_title), style = MaterialTheme.typography.titleLarge)
            Text(why.subject, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(sheet.origin, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            sheet.detail.forEach { Text(it, modifier = Modifier.padding(bottom = 4.dp)) }
            Text(sheet.added, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            sheet.sourcePage?.let { page ->
                Button(onClick = { uris.openWebPage(page.url) }, modifier = Modifier.padding(top = 12.dp)) { Text(page.text) }
            }
        }
    }
}

/** What the Watch panel is doing. */
/** The box the Watch card and the player share, for the test that they are the same size (#179). */
internal const val WATCH_BOX_TAG = "watch-box"

internal sealed interface WatchMode {
    /** Nothing playing: the panel invites a tap. */
    data object Idle : WatchMode

    data class Playing(val videoId: String) : WatchMode

    /** The player could not play the video; the way out is to open it in YouTube. */
    data class Failed(val failure: PlayerFailure, val videoId: String) : WatchMode
}

/** How a Stream says who it comes from. We never call one official ourselves; LL2's own name is shown as LL2's. */
@Composable
internal fun labelText(label: StreamLabel): String? = when (label) {
    is StreamLabel.Ll2Type -> label.name
    StreamLabel.ThirdPartyMatchedByUs -> stringResource(R.string.stream_third_party)
    StreamLabel.None -> null
}

/** The chosen Stream, large and first: one tap to watch it. Says so where there is none. */
@Composable
internal fun WatchPanel(
    /** Seeds the sky behind the panel, so each page keeps its own. */
    skySeed: Int,
    /** The thing watched is over: "Replay", and no "coming soon". */
    finished: Boolean,
    entry: PickerEntry?,
    mode: WatchMode,
    inPip: Boolean,
    why: (@Composable () -> Unit)?,
    onWatch: () -> Unit,
    onFailure: (Int) -> Unit,
    /** What the panel says where there is no Stream yet; an Event says it in its own words (#29). */
    noStreamTitle: Int = R.string.stream_none,
    noStreamHint: Int? = R.string.stream_none_hint,
) {
    val stream = entry?.stream
    val uris = LocalUriHandler.current
    val usage = LocalUsage.current
    if (stream != null && mode is WatchMode.Playing) {
        // Nothing is drawn over the player, and it is never smaller than YouTube's 200 x 200 minimum:
        // it is the width of the page at 16:9. What goes with it sits beneath.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The panel's own sky shows until the player is ready, so the change is not a flash of black. It is
            // behind the player and covered by it: nothing is ever drawn in front of the player.
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clipToBounds().testTag(WATCH_BOX_TAG)) {
                Sky(skySeed, Modifier.matchParentSize())
                LocalStreamPlayer.current.Player(
                    videoId = mode.videoId,
                    onError = onFailure,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!inPip) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(streamTitle(stream), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val by = listOfNotNull(stream.publisher, stream.language).joinToString(" · ")
                        if (by.isNotEmpty()) Muted(by)
                        labelText(entry.label)?.let { Muted(it) }
                    }
                    why?.invoke()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (stream.live) Pill(stringResource(R.string.stream_live), Color(0xFFD32F2F))
                    Box(modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        usage(UsageEvent.StreamOpenInYouTube)
                        uris.openWebPage(StreamPlayback.openInYouTube(mode.videoId))
                    }) {
                        Text(stringResource(R.string.open_in_youtube))
                    }
                }
            }
        }
        return
    }
    if (stream == null) {
        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))) {
            Sky(skySeed, Modifier.matchParentSize())
            CompositionLocalProvider(LocalContentColor provides SkyText) {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    // A try that is over has nothing more coming.
                    if (finished) {
                        Text(stringResource(R.string.stream_never), style = MaterialTheme.typography.titleMedium)
                    } else {
                        Text(stringResource(noStreamTitle), style = MaterialTheme.typography.titleMedium)
                        noStreamHint?.let { Text(stringResource(it), color = SkyDim, textAlign = TextAlign.Center) }
                    }
                }
            }
        }
        return
    }
    // The same box as the player that replaces it (16:9, the page's width), so tapping Watch changes what is in the
    // box and not its size (#179). What goes with the Stream sits beneath, as it does once it plays.
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .testTag(WATCH_BOX_TAG)
                .clip(RoundedCornerShape(20.dp))
                .let { if (mode is WatchMode.Idle) it.clickable(onClick = onWatch) else it },
        ) {
            Sky(skySeed, Modifier.matchParentSize())
            CompositionLocalProvider(LocalContentColor provides SkyText) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    if (mode is WatchMode.Failed) {
                        Text(
                            stringResource(
                                when (mode.failure) {
                                    PlayerFailure.NOT_EMBEDDABLE -> R.string.player_not_embeddable
                                    PlayerFailure.UNAVAILABLE -> R.string.player_unavailable
                                    PlayerFailure.OTHER -> R.string.player_failed
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = {
                            usage(UsageEvent.StreamOpenInYouTube)
                            uris.openWebPage(StreamPlayback.openInYouTube(mode.videoId))
                        }) {
                            Text(stringResource(R.string.open_in_youtube))
                        }
                    } else {
                        PlayBadge(68)
                        Text(
                            stringResource(if (finished) R.string.watch_replay else R.string.watch),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(streamTitle(stream), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val by = listOfNotNull(stream.publisher, stream.language).joinToString(" · ")
                if (by.isNotEmpty()) Muted(by)
                labelText(entry.label)?.let { Muted(it) }
            }
            why?.invoke()
        }
        if (stream.live) Pill(stringResource(R.string.stream_live), Color(0xFFD32F2F))
    }
}

/** The countdown, then the Target time with its precision, and the window where the hour is known. */
@Composable
private fun When(detail: LaunchDetail, moment: Moment, display: TimeDisplay) {
    val launch = detail.launch
    val target = launch.targetTime
    // The list's own rule, so the page and the row can never disagree.
    val timing = LaunchTiming.timing(launch, moment.wall)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (timing is RowTiming.Countdown) {
            BigCountdown(
                timing.remaining,
                stringResource(R.string.timing_countdown, TimeDisplay.countdown(timing.remaining)),
                MaterialTheme.colorScheme.onSurface,
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            TimingText(timing, display)
        }
        when {
            launch.dateTbd || target == null -> Text(stringResource(R.string.page_date_tbd))
            // Its day is already shown above, with "time TBD".
            launch.timeTbd -> Unit
            else -> {
                Text(display.dateTime(target), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val start = detail.windowStart
                val end = launch.windowEnd
                if (start != null && end != null) {
                    // The date is above, so a window within one day shows just its times.
                    val sameDay = display.tile(start, coarse = false) == display.tile(target, coarse = false) &&
                        display.tile(end, coarse = false) == display.tile(target, coarse = false)
                    fun at(t: Instant) = if (sameDay) display.timeOfDay(t) else display.dateTime(t)
                    Muted(
                        if (start == end) stringResource(R.string.page_window_instant, at(start))
                        else stringResource(R.string.page_window, at(start), at(end)),
                    )
                }
                launch.targetTimePrecision?.let { Muted(precisionWords(it)) }
            }
        }
    }
}

/** How good the Target time is, in plain words; a name we do not know is shown as given. */
@Composable
internal fun precisionWords(precision: String): String = when (precision.trim().lowercase()) {
    "second" -> stringResource(R.string.precision_second)
    "minute" -> stringResource(R.string.precision_minute)
    "hour" -> stringResource(R.string.precision_hour)
    else -> stringResource(R.string.page_precision, precision)
}

@Composable
internal fun Muted(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Fact(label: String, why: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                why?.invoke()
            }
            content()
        }
    }
}

/** One card of a rocket's detail, with the info control that says where it came from. */
@Composable
private fun RocketCardFact(card: RocketCard, why: (@Composable () -> Unit)?) {
    Fact(card.label, why) {
        card.title?.let { Text(it, fontWeight = FontWeight.SemiBold) }
        card.lines.forEach { Text(it) }
    }
}

/** A card of rows with a line between each. */
@Composable
internal fun <T> CardGroup(items: List<T>, row: @Composable (T) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                row(item)
            }
        }
    }
}

/** A Stream or Reference: tap the row to use it, or its info button to see where it came from. */
@Composable
internal fun LinkRow(
    mark: String,
    title: String,
    under: String,
    label: String?,
    live: Boolean,
    onClick: () -> Unit,
    why: (@Composable () -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = CircleShape, modifier = Modifier.size(36.dp)) {
            // Decoration: the title and the line under it say what this is.
            Box(contentAlignment = Alignment.Center, modifier = Modifier.clearAndSetSemantics {}) { Text(mark, fontWeight = FontWeight.Bold) }
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (under.isNotEmpty()) Muted(under)
            if (label != null) Muted(label)
            if (live) Text(stringResource(R.string.stream_live), style = MaterialTheme.typography.labelLarge, color = Flame)
        }
        why?.invoke()
    }
}

@Composable
private fun MapLink(reference: ApiReference, why: (@Composable () -> Unit)?) {
    val uris = LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) {
            LinkText(stringResource(R.string.open_map)) { uris.openWebPage(reference.url) }
        }
        why?.invoke()
    }
}

@Composable
private fun referenceType(reference: ApiReference): String = stringResource(
    when (reference.kind) {
        "official" -> R.string.reference_official
        "wikipedia" -> R.string.reference_wikipedia
        "map" -> R.string.reference_map
        else -> R.string.reference_page
    },
)

/** What the page is about and its type: "Falcon 9 · Wikipedia". */
@Composable
private fun referenceLabel(reference: ApiReference): String =
    listOfNotNull(reference.aboutName, referenceType(reference)).joinToString(" · ")

/**
 * A tappable line in the link colour. It has no side padding, unlike a text button, so it lines up
 * with the text above and below; the vertical padding keeps it big enough to tap.
 */
@Composable
internal fun LinkText(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
    )
}

/** Opens a web page outside the app. Anything that is not a web address is ignored. */
internal fun UriHandler.openWebPage(url: String) {
    if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return
    try {
        openUri(url)
    } catch (e: IllegalArgumentException) {
        // No app on the phone can open it.
    }
}

/** "This try was scrubbed" with the next try, and "Previous try scrubbed" with the one before. */
@Composable
private fun ScrubBanners(
    state: LaunchPageState.Loaded,
    display: TimeDisplay,
    onOpenLaunch: (String) -> Unit,
    whyScrubbed: (@Composable () -> Unit)?,
    whyPrevious: (@Composable () -> Unit)?,
) {
    val detail = state.detail
    if (detail.scrub != null) {
        Banner {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.scrub_this_try), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                whyScrubbed?.invoke()
            }
            val nextId = detail.nextLaunchId
            if (nextId == null) {
                Text(stringResource(R.string.scrub_no_new_date))
            } else {
                val date = state.next?.let { dateOf(it, display) }
                LinkText(
                    if (date == null) stringResource(R.string.scrub_next_try_undated)
                    else stringResource(R.string.scrub_next_try, date),
                ) { onOpenLaunch(nextId) }
            }
        }
    }
    detail.previousLaunchId?.let { previousId ->
        Banner {
            val date = state.previous?.let { dateOf(it, display) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    LinkText(
                        if (date == null) stringResource(R.string.scrub_previous_try_undated)
                        else stringResource(R.string.scrub_previous_try, date),
                    ) { onOpenLaunch(previousId) }
                }
                whyPrevious?.invoke()
            }
        }
    }
}

@Composable
private fun Banner(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { content() }
    }
}

/** Another try's date, written the way #11 writes a target of that precision. */
@Composable
private fun dateOf(other: LaunchDetail, display: TimeDisplay): String {
    val launch = other.launch
    val target = launch.targetTime
    return when {
        launch.dateTbd || target == null ->
            display.dateTbdLabel(launch.targetTimePrecision, target) ?: stringResource(R.string.timing_date_tbd)
        launch.timeTbd -> stringResource(R.string.timing_time_tbd, display.utcDate(target))
        else -> display.dateTime(target)
    }
}
