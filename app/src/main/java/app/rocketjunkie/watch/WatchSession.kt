package app.rocketjunkie.watch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.openWebPage
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent

/** Visual state of the Watch panel. */
sealed interface WatchMode {
    /** Nothing playing: the panel invites a tap. */
    data object Idle : WatchMode

    data class Playing(val videoId: String) : WatchMode

    /** The player could not play the video; the way out is to open it in YouTube. */
    data class Failed(val failure: PlayerFailure, val videoId: String) : WatchMode
}

/**
 * Owns the Watch state machine shared by the Launch page and the Event page (#218):
 * Stream selection, pinning once playing so a refresh never swaps the video under the viewer,
 * initial auto-start from a live strip / alert, the first-video privacy notice (#172),
 * deduplicated failure reporting, and Picture-in-Picture eligibility.
 */
class WatchSession(
    streams: List<ApiStream>,
    private val watchStreamId: String?,
    private val choices: WatchChoices,
    private val onUsage: (UsageEvent) -> Unit,
    private val onOpenExternal: (String) -> Unit,
    private val onScrollToPlayer: () -> Unit = {},
    initialPickedId: String? = null,
    initialPlaying: Boolean? = null,
    initialAskingStreamId: String? = null,
    initialOpenedPlaying: Boolean = false,
    private val hasRestoredState: Boolean = false,
) {
    var entries: List<PickerEntry> by mutableStateOf(StreamPlayback.picker(streams))
        private set

    private val startWith: PickerEntry?
        get() = entries.firstOrNull { it.stream.id == watchStreamId && it.playback is Playback.Embedded }

    internal val startWithId: String? get() = startWith?.stream?.id

    var pickedId: String? by mutableStateOf(if (hasRestoredState) initialPickedId else startWith?.stream?.id)
        private set

    var playing: Boolean by mutableStateOf(
        if (hasRestoredState) initialPlaying == true else startWith != null && choices.decide() == WatchDecision.PLAY_HERE,
    )
        private set

    var askingStreamId: String? by mutableStateOf(initialAskingStreamId)
        private set

    var openedPlaying: Boolean by mutableStateOf(initialOpenedPlaying)
        private set

    private var failed: Pair<String, PlayerFailure>? by mutableStateOf(null)

    /** The Stream shown in the Watch panel: the one the viewer chose, or the default playable one. */
    val selected: PickerEntry?
        get() = entries.firstOrNull { it.stream.id == pickedId } ?: StreamPlayback.default(entries)

    /** All remaining Streams, shown under "Other streams". */
    val others: List<PickerEntry>
        get() = entries.filterNot { it === selected }

    val failure: PlayerFailure?
        get() = failed?.takeIf { it.first == selected?.stream?.id }?.second

    private val embedded: Playback.Embedded?
        get() = selected?.playback as? Playback.Embedded

    val watching: Boolean
        get() = playing && embedded != null && selected?.stream?.id == pickedId

    val mode: WatchMode
        get() {
            val currentEmbedded = embedded
            val currentFailure = failure
            return when {
                !watching || currentEmbedded == null -> WatchMode.Idle
                currentFailure != null -> WatchMode.Failed(currentFailure, currentEmbedded.videoId)
                else -> WatchMode.Playing(currentEmbedded.videoId)
            }
        }

    /** True while an embedded video that supports PiP is playing cleanly. */
    val pipEligible: Boolean
        get() = watching && failure == null && embedded?.pictureInPicture == true

    /** The Stream waiting on the first-video privacy notice (#172), if any. */
    val askingEntry: PickerEntry?
        get() = askingStreamId?.let { id -> entries.firstOrNull { it.stream.id == id } }

    fun updateStreams(streams: List<ApiStream>) {
        entries = StreamPlayback.picker(streams)
    }

    /**
     * Handles a page opened with a pre-selected live Stream (from the live strip or a "Stream is live" alert).
     * Counted once: a rotation or restored page must not count it again.
     */
    fun onInitialOpen() {
        val target = startWith ?: return
        if (openedPlaying) return
        openedPlaying = true
        when (choices.decide()) {
            WatchDecision.PLAY_HERE -> onUsage(UsageEvent.StreamStartedInApp)
            WatchDecision.ASK -> askingStreamId = target.stream.id
            WatchDecision.OPEN_IN_YOUTUBE -> {
                val playback = target.playback as? Playback.Embedded ?: return
                openInYouTube(playback)
            }
        }
    }

    fun watchSelected() {
        selected?.let(::watch)
    }

    fun watch(entry: PickerEntry) {
        when (val playback = entry.playback) {
            is Playback.Embedded -> when (choices.decide()) {
                WatchDecision.PLAY_HERE -> startHere(entry)
                WatchDecision.OPEN_IN_YOUTUBE -> openInYouTube(playback)
                WatchDecision.ASK -> askingStreamId = entry.stream.id
            }
            is Playback.OpenLink -> {
                onUsage(UsageEvent.StreamStartedExternal)
                onOpenExternal(playback.url)
            }
        }
    }

    fun confirmWatchHere() {
        val entry = askingEntry ?: return
        choices.answer(WatchChoice.WATCH_HERE)
        askingStreamId = null
        startHere(entry)
    }

    fun confirmOpenInYouTube() {
        val entry = askingEntry ?: return
        val playback = entry.playback as? Playback.Embedded ?: return
        choices.answer(WatchChoice.OPEN_IN_YOUTUBE)
        askingStreamId = null
        openInYouTube(playback)
    }

    fun cancelNotice() {
        askingStreamId = null
    }

    fun onPlayerError(code: Int) {
        val current = selected ?: return
        // The player may report the same Stream failing more than once; it is one failure.
        if (failed?.first != current.stream.id) onUsage(UsageEvent.StreamFailed)
        failed = current.stream.id to StreamPlayback.failure(code)
    }

    private fun startHere(entry: PickerEntry) {
        pickedId = entry.stream.id
        playing = true
        failed = null
        onUsage(UsageEvent.StreamStartedInApp)
        onScrollToPlayer()
    }

    private fun openInYouTube(playback: Playback.Embedded) {
        onUsage(UsageEvent.StreamStartedExternal)
        onOpenExternal(StreamPlayback.openInYouTube(playback.videoId))
    }

    companion object {
        fun saver(
            streams: List<ApiStream>,
            watchStreamId: String?,
            choices: WatchChoices,
            onUsage: (UsageEvent) -> Unit,
            onOpenExternal: (String) -> Unit,
            onScrollToPlayer: () -> Unit,
        ): Saver<WatchSession, Any> = listSaver(
            save = { listOf(it.pickedId, it.playing, it.askingStreamId, it.openedPlaying) },
            restore = { saved ->
                WatchSession(
                    streams = streams,
                    watchStreamId = watchStreamId,
                    choices = choices,
                    onUsage = onUsage,
                    onOpenExternal = onOpenExternal,
                    onScrollToPlayer = onScrollToPlayer,
                    initialPickedId = saved[0] as String?,
                    initialPlaying = saved[1] as Boolean,
                    initialAskingStreamId = saved[2] as String?,
                    initialOpenedPlaying = saved[3] as Boolean,
                    hasRestoredState = true,
                )
            },
        )
    }
}

/**
 * Creates and remembers a [WatchSession] wired to the page's [LocalWatchChoices], [LocalUsage],
 * [LocalUriHandler], Picture-in-Picture registration, and first-video [WatchNotice] sheet.
 */
@Composable
fun rememberWatchSession(
    streams: List<ApiStream>,
    watchStreamId: String?,
    onScrollToPlayer: () -> Unit,
): WatchSession {
    val choices = LocalWatchChoices.current
    val usage = LocalUsage.current
    val uris = LocalUriHandler.current
    val openExternal: (String) -> Unit = { uris.openWebPage(it) }
    val session = rememberSaveable(
        watchStreamId,
        saver = WatchSession.saver(streams, watchStreamId, choices, usage, openExternal, onScrollToPlayer),
    ) {
        WatchSession(streams, watchStreamId, choices, usage, openExternal, onScrollToPlayer)
    }
    session.updateStreams(streams)

    LaunchedEffect(session.startWithId) {
        session.onInitialOpen()
    }
    PictureInPictureWhen(enabled = session.pipEligible)

    if (session.askingEntry != null) {
        WatchNotice(
            onWatchHere = session::confirmWatchHere,
            onOpenInYouTube = session::confirmOpenInYouTube,
            onCancel = session::cancelNotice,
        )
    }
    return session
}
