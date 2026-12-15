package app.rocketjunkie.launchpage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.Centered
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchTiming
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.RowTiming
import app.rocketjunkie.launchlist.StatusBanners
import app.rocketjunkie.launchlist.StatusLine
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.launchlist.TimingText
import app.rocketjunkie.launchlist.currentLocale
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
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.back))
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
                is LaunchPageState.Loaded -> LoadedPage(state, moment, settings, onOpenLaunch)
            }
        }
    }
}

@Composable
private fun LoadedPage(
    state: LaunchPageState.Loaded,
    moment: Moment,
    settings: LaunchListSettings,
    onOpenLaunch: (String) -> Unit,
) {
    val locale = currentLocale()
    val zone = ZoneId.systemDefault()
    val display = remember(locale, zone) { TimeDisplay(locale, zone) }
    val detail = state.detail
    val launch = detail.launch
    var openWhy by rememberSaveable { mutableStateOf<String?>(null) }
    val whys = whys(state)
    fun why(key: String): (@Composable () -> Unit)? =
        whys[key]?.let { why -> { WhyButton(why.subject) { openWhy = key } } }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        Text(launch.name, style = MaterialTheme.typography.headlineSmall)
        StatusLine(launch)
        // The list's own rule, so the header and the row can never disagree.
        TimingText(LaunchTiming.timing(launch, moment.wall), display)
        ScrubBanners(
            state = state,
            display = display,
            onOpenLaunch = onOpenLaunch,
            whyScrubbed = why(SCRUB),
            whyPrevious = why(PREVIOUS),
        )

        SectionTitle(R.string.section_timing)
        Timing(detail, display)

        SectionTitle(R.string.section_where_what)
        launch.padName?.let { Text(stringResource(R.string.page_pad, it)) }
        // The pad's map sits with the pad; every other Reference is listed under References.
        val (maps, pages) = detail.references.partition { it.about == "pad" && it.kind == "map" }
        maps.forEach { ReferenceRow(it, why(referenceKey(it))) }
        launch.rocket?.let { Text(stringResource(R.string.page_rocket, it)) }
        detail.agency?.let { Text(stringResource(R.string.page_agency, it)) }
        detail.mission?.let { Text(stringResource(R.string.page_mission, it)) }
        detail.missionDescription?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

        val streams = detail.streams.filterNot { it.hidden }
        if (streams.isNotEmpty()) {
            SectionTitle(R.string.section_streams)
            streams.forEach { StreamRow(it, why(streamKey(it))) }
        }

        if (pages.isNotEmpty()) {
            SectionTitle(R.string.section_references)
            pages.forEach { ReferenceRow(it, why(referenceKey(it))) }
        }

        // The page already has side padding, so the banners add none.
        StatusBanners(state.freshness, state.offline, state.refreshFailed, moment, settings, sidePadding = 0.dp)
    }

    // The item may be gone after a refresh; then there is nothing left to explain.
    whys[openWhy]?.let { why ->
        val now = state.freshness.serverNow(moment.elapsedMillis, moment.wall)
        WhySheet(why, now, display, onDismiss = { openWhy = null })
    }
}

/** What one info control explains. */
private data class Why(
    val subject: String,
    val provenance: Provenance,
    val statement: String? = null,
    val evidence: String? = null,
)

private const val SCRUB = "scrub"
private const val PREVIOUS = "previous"
private fun streamKey(stream: ApiStream) = "stream:${stream.id}"
private fun referenceKey(reference: ApiReference) = "reference:${reference.id}"

/** Everything on the page that can be explained: each Stream, Reference and inferred fact. */
@Composable
private fun whys(state: LaunchPageState.Loaded): Map<String, Why> = buildMap {
    val detail = state.detail
    val resources = LocalContext.current.resources
    detail.streams.forEach {
        put(streamKey(it), Why(streamTitle(it), it.provenance, statement = stringResource(R.string.statement_stream)))
    }
    detail.references.forEach {
        put(referenceKey(it), Why(referenceLabel(it), it.provenance, statement = referenceStatement(it, resources)))
    }
    detail.scrub?.let { scrub ->
        scrub.provenance?.let { put(SCRUB, Why(stringResource(R.string.scrub_this_try), it, evidence = scrub.evidence)) }
    }
    // What makes this a retry is the earlier try's scrub.
    state.previous?.scrub?.let { scrub ->
        scrub.provenance?.let { put(PREVIOUS, Why(stringResource(R.string.scrub_previous_subject), it, evidence = scrub.evidence)) }
    }
}

@Composable
private fun streamTitle(stream: ApiStream): String = stream.title ?: stringResource(R.string.stream_untitled)

@Composable
private fun WhyButton(subject: String, onClick: () -> Unit) {
    val description = stringResource(R.string.why_about, subject)
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) { Text("ⓘ") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhySheet(why: Why, now: Instant, display: TimeDisplay, onDismiss: () -> Unit) {
    val sheet = provenanceSheet(why.provenance, why.statement, why.evidence, now, LocalContext.current.resources, display)
    // Read here: the sheet is its own window, which would bring the platform's handler back.
    val uris = LocalUriHandler.current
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

@Composable
private fun StreamRow(stream: ApiStream, why: (@Composable () -> Unit)?) {
    val uris = LocalUriHandler.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(streamTitle(stream), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            why?.invoke()
        }
        val by = listOfNotNull(stream.publisher, stream.language).joinToString(" · ")
        if (by.isNotEmpty()) Text(by, style = MaterialTheme.typography.bodyMedium)
        if (stream.live) Text(stringResource(R.string.stream_live), style = MaterialTheme.typography.labelLarge)
        // Playing a Stream is #13's; until then only a plain link can be opened.
        if (stream.playbackKind == "open_link") {
            LinkText(stringResource(R.string.stream_open_link)) { uris.openWebPage(stream.url) }
        }
    }
}

/** What the page is about and its type: "Falcon 9 · Wikipedia". */
@Composable
private fun referenceLabel(reference: ApiReference): String {
    val type = stringResource(
        when (reference.kind) {
            "official" -> R.string.reference_official
            "wikipedia" -> R.string.reference_wikipedia
            "map" -> R.string.reference_map
            else -> R.string.reference_page
        },
    )
    return listOfNotNull(reference.aboutName, type).joinToString(" · ")
}

@Composable
private fun ReferenceRow(reference: ApiReference, why: (@Composable () -> Unit)?) {
    val label = referenceLabel(reference)
    val uris = LocalUriHandler.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) {
            LinkText(label) { uris.openWebPage(reference.url) }
        }
        why?.invoke()
    }
}

/**
 * A tappable line in the link colour. It has no side padding, unlike a text button, so it lines up
 * with the text above and below; the vertical padding keeps it big enough to tap.
 */
@Composable
private fun LinkText(text: String, underline: Boolean = false, onClick: () -> Unit) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyLarge,
        textDecoration = if (underline) TextDecoration.Underline else null,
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

/** The Target time with its precision as given, and the window where the hour is known. */
@Composable
private fun Timing(detail: LaunchDetail, display: TimeDisplay) {
    val launch = detail.launch
    val target = launch.targetTime
    when {
        launch.dateTbd || target == null -> Text(stringResource(R.string.page_date_tbd))
        launch.timeTbd -> TimingText(RowTiming.TimeTbd(target), display)
        else -> {
            Text(stringResource(R.string.page_target_time, display.dateTime(target)))
            launch.targetTimePrecision?.let { Text(stringResource(R.string.page_precision, it)) }
            val start = detail.windowStart
            val end = launch.windowEnd
            if (start != null && end != null) {
                Text(
                    if (start == end) stringResource(R.string.page_window_instant, display.dateTime(start))
                    else stringResource(R.string.page_window, display.dateTime(start), display.dateTime(end)),
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}
