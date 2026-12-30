package app.rocketjunkie.events

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.follow.FollowButton
import app.rocketjunkie.imagery.NasaSection
import app.rocketjunkie.imagery.NasaSubject
import app.rocketjunkie.imagery.nasaWhyKey
import app.rocketjunkie.imagery.nasaWhys
import app.rocketjunkie.launchlist.Centered
import app.rocketjunkie.launchlist.LaunchGroup
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.RowTiming
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.launchlist.TimingText
import app.rocketjunkie.launchlist.currentLocale
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.CardGroup
import app.rocketjunkie.launchpage.Fact
import app.rocketjunkie.launchpage.LinkRow
import app.rocketjunkie.launchpage.Muted
import app.rocketjunkie.launchpage.OtherStreamsSection
import app.rocketjunkie.launchpage.Why
import app.rocketjunkie.launchpage.WhyButton
import app.rocketjunkie.launchpage.WhySheet
import app.rocketjunkie.launchpage.WatchPanel
import app.rocketjunkie.launchpage.openWebPage
import app.rocketjunkie.launchpage.precisionWords
import app.rocketjunkie.launchpage.streamTitle
import app.rocketjunkie.theme.BigCountdown
import app.rocketjunkie.theme.Pill
import app.rocketjunkie.theme.SectionLabel
import app.rocketjunkie.watch.rememberInPictureInPicture
import app.rocketjunkie.watch.rememberWatchSession
import java.time.Duration
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * An Event's page (#29): what it is and when, Watch (the same panel, picker and player as a Launch's, with the phone's
 * language first), the Launch it is about, its details, the pages to read, and where each came from. No ad, no
 * Visibility, no status: an Event has neither.
 */
@Composable
fun EventPageScreen(
    state: EventPageState,
    moment: Moment,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenLaunch: (String) -> Unit,
    /** The names of Launches the phone knows, to label the card of the one an Event is about. */
    launchNames: (String) -> String? = { null },
    /** The Stream to select and start playing, from a live item of the strip; null to just open the page. */
    watchStreamId: String? = null,
    /** Whether the user follows this Event (#116), and what Follow and Unfollow do; no button without [onFollow]. */
    followed: Boolean = false,
    onFollow: ((Boolean) -> Unit)? = null,
) {
    // In a picture-in-picture window the page is just the player (#218).
    val inPip = rememberInPictureInPicture()
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!inPip) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 4.dp)) { Text(stringResource(R.string.back)) }
                    if (state is EventPageState.Loaded && onFollow != null) {
                        Spacer(Modifier.weight(1f))
                        FollowButton(
                            launchName = state.detail.event.name,
                            followed = followed,
                            onFollow = onFollow,
                            withLabel = true,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
            when (state) {
                EventPageState.Loading -> Centered {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.event_page_loading), modifier = Modifier.padding(top = 12.dp))
                }
                EventPageState.NotFound -> Centered {
                    Text(stringResource(R.string.event_page_not_found), style = MaterialTheme.typography.titleLarge)
                }
                is EventPageState.Unavailable -> Centered {
                    val title = if (state.offline) R.string.list_offline_title else R.string.page_error_title
                    val body = if (state.offline) R.string.page_offline_body else R.string.list_error_body
                    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(body), modifier = Modifier.padding(vertical = 8.dp))
                    Button(onClick = onRetry) { Text(stringResource(R.string.list_retry)) }
                }
                is EventPageState.Loaded -> LoadedEventPage(state, moment, inPip, onOpenLaunch, launchNames, watchStreamId)
            }
        }
    }
}

private const val EVENT = "event"
private fun streamKey(s: ApiStream) = "stream:${s.id}"
private fun referenceKey(r: EventReference) = "reference:${r.id}"

@Composable
private fun LoadedEventPage(
    state: EventPageState.Loaded,
    moment: Moment,
    inPip: Boolean,
    onOpenLaunch: (String) -> Unit,
    launchNames: (String) -> String?,
    watchStreamId: String?,
) {
    val detail = state.detail
    val event = detail.event
    val locale = currentLocale()
    val zone = ZoneId.systemDefault()
    val display = remember(locale, zone) { TimeDisplay(locale, zone) }
    val uris = LocalUriHandler.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var openWhy by rememberSaveable { mutableStateOf<String?>(null) }

    // Everything on the page that can be explained: the Event, each Stream and each page.
    val whys = buildMap {
        detail.provenance?.let { put(EVENT, Why(event.name, it, statement = stringResource(R.string.statement_event))) }
        detail.streams.forEach { put(streamKey(it), Why(streamTitle(it), it.provenance, statement = stringResource(R.string.statement_stream))) }
        detail.references.forEach {
            put(referenceKey(it), Why(it.title ?: it.typeName ?: it.url, it.provenance, statement = stringResource(R.string.statement_event_page)))
        }
        putAll(nasaWhys(detail.images, NasaSubject.EVENT, display))
    }
    fun why(key: String): (@Composable () -> Unit)? = whys[key]?.let { w -> { WhyButton(w.subject) { openWhy = key } } }

    // Watch: shared state machine, picker, privacy notice, and PiP eligibility (#7, #172, #218).
    val watch = rememberWatchSession(
        streams = detail.streams,
        watchStreamId = watchStreamId,
        onScrollToPlayer = { scope.launch { scroll.animateScrollTo(0) } },
    )

    val timing = EventListing.timing(event, moment.wall)
    val ended = EventListing.group(event, moment.wall, Duration.ofDays(3650)) == LaunchGroup.RECENT
    val side = if (inPip) 0.dp else 16.dp
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(start = side, end = side, bottom = if (inPip) 0.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!inPip) {
            event.typeName?.let {
                Text(
                    if (it == "EVA") stringResource(R.string.event_type_eva) else it,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(event.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            When(event, timing, display)
        }

        WatchPanel(
            skySeed = event.id.hashCode(),
            finished = ended,
            session = watch,
            inPip = inPip,
            why = watch.selected?.let { why(streamKey(it.stream)) },
            // "Stream not yet posted": they often appear only shortly before the Event.
            noStreamTitle = R.string.event_stream_not_posted,
            noStreamHint = null,
        )

        if (!inPip) {
            OtherStreamsSection(watch) { why(streamKey(it)) }

            if (event.launchIds.isNotEmpty()) {
                SectionLabel(stringResource(R.string.section_related_launch))
                CardGroup(event.launchIds) { id ->
                    LinkRow(
                        mark = "↗",
                        title = launchNames(id) ?: stringResource(R.string.event_open_launch_page),
                        under = "",
                        label = null,
                        live = false,
                        onClick = { onOpenLaunch(id) },
                        why = null,
                    )
                }
            }

            event.duration?.let { Fact(stringResource(R.string.event_duration)) { Text(durationText(it), fontWeight = FontWeight.SemiBold) } }
            event.location?.let { Fact(stringResource(R.string.event_location)) { Text(it, fontWeight = FontWeight.SemiBold) } }
            detail.description?.let { Fact(stringResource(R.string.event_about), why = why(EVENT)) { Text(it) } }

            // Pictures from NASA's library that matched this Event, when there are any (#31).
            NasaSection(detail.images, onWhy = { openWhy = nasaWhyKey(it) })

            if (detail.references.isNotEmpty()) {
                SectionLabel(stringResource(R.string.section_read_up))
                CardGroup(detail.references) { reference ->
                    LinkRow(
                        mark = "↗",
                        title = reference.title ?: reference.typeName ?: reference.url,
                        under = if (reference.title == null) "" else reference.typeName.orEmpty(),
                        label = null,
                        live = false,
                        onClick = { uris.openWebPage(reference.url) },
                        why = why(referenceKey(reference)),
                    )
                }
            }
            if (state.offline || state.refreshFailed) Muted(stringResource(R.string.event_page_saved))
        }
    }

    // The item may be gone after a refresh; then there is nothing left to explain.
    whys[openWhy]?.let { w ->
        val now = state.freshness.serverNow(moment.elapsedMillis, moment.wall)
        WhySheet(w, now, display, onDismiss = { openWhy = null })
    }
}

/** The countdown, "happening now" inside the date-plus-duration window, and the date with its precision. */
@Composable
private fun When(event: ApiEvent, timing: RowTiming, display: TimeDisplay) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (timing) {
            is RowTiming.Countdown -> BigCountdown(
                timing.remaining,
                stringResource(R.string.timing_countdown, TimeDisplay.countdown(timing.remaining)),
                MaterialTheme.colorScheme.onSurface,
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Per the plan: it says "Live" only while its webcast is on (below), never because the clock says so.
            RowTiming.Underway -> Text(stringResource(R.string.event_under_way_plan), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            else -> TimingText(timing, display)
        }
        if (event.webcastLive && event.streams.any { it.live && !it.hidden }) Pill(stringResource(R.string.stream_live), androidx.compose.ui.graphics.Color(0xFFD32F2F))
        val date = event.date
        when {
            event.dateTbd || date == null -> Text(stringResource(R.string.page_date_tbd))
            event.timeTbd -> Unit
            else -> {
                Text(display.dateTime(date), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                event.datePrecision?.let { Muted(precisionWords(it)) }
            }
        }
    }
}

@Composable
private fun durationText(duration: Duration): String {
    val hours = duration.toHours().toInt()
    val minutes = (duration.toMinutes() % 60).toInt()
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.event_duration_hm, hours, minutes)
        hours > 0 -> stringResource(R.string.event_duration_h, hours)
        else -> stringResource(R.string.event_duration_m, minutes.coerceAtLeast(1))
    }
}
