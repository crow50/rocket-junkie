package app.rocketjunkie.watch

import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.ProvenanceClass
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** How a Stream is watched. */
sealed interface Playback {
    /**
     * Played inside the app by YouTube's embedded player.
     *
     * [pictureInPicture] is whether this kind of playback can go to a small floating window. It is
     * a property of the kind, not a promise: the phone must support it too, and it is never needed.
     */
    data class Embedded(val videoId: String, val pictureInPicture: Boolean = true) : Playback

    /** Opened outside the app, as the API gave it. */
    data class OpenLink(val url: String) : Playback
}

/** Why the embedded player could not play a video, from the code its `onError` gives. */
enum class PlayerFailure {
    /** The owner does not allow embedding (101, 150), or the player could not identify the app (153). */
    NOT_EMBEDDABLE,

    /** Removed or private (100). */
    UNAVAILABLE,

    /** Any other error. */
    OTHER,
}

/** What a Stream says about itself in the picker. We never claim a Stream is official ourselves. */
sealed interface StreamLabel {
    /** LL2's own name for the Stream's type, shown as LL2's claim. */
    data class Ll2Type(val name: String) : StreamLabel

    /** A Stream we matched to the Launch by a rule: third-party, and said to be matched by us. */
    data object ThirdPartyMatchedByUs : StreamLabel

    data object None : StreamLabel
}

/** One Stream in the picker. */
data class PickerEntry(val stream: ApiStream, val label: StreamLabel, val playback: Playback)

/** The rules for watching a Stream, kept apart from the screen and the WebView so they can be tested. */
object StreamPlayback {
    private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
    private val youTubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "www.youtube-nocookie.com")

    fun of(stream: ApiStream): Playback {
        val id = if (stream.playbackKind == "youtube") videoIdOf(stream.url) else null
        return if (id != null) Playback.Embedded(id) else Playback.OpenLink(stream.url)
    }

    /**
     * The Streams to offer: hidden ones left out, in the API's ranking with the phone's language
     * put first (see [StreamLanguage]). The first entry is the default Stream.
     */
    fun picker(streams: List<ApiStream>, phone: List<Locale> = StreamLanguage.phoneLanguages()): List<PickerEntry> =
        StreamLanguage.order(streams.filterNot { it.hidden }, phone) { it.language }.map { stream ->
        val label = when {
            stream.provenance.type == ProvenanceClass.DERIVED -> StreamLabel.ThirdPartyMatchedByUs
            stream.ll2Type != null -> StreamLabel.Ll2Type(stream.ll2Type)
            else -> StreamLabel.None
        }
        PickerEntry(stream, label, of(stream))
    }

    /**
     * The Stream a page offers before the user chooses one (#180): the first, in the picker's order, that plays
     * in the app; if none can, the first. So an Official Webcast that is only a page on the publisher's site
     * (NASA+) is not what Watch opens while the same broadcast plays here from YouTube; the page stays in the
     * list as the fallback.
     */
    fun default(entries: List<PickerEntry>): PickerEntry? =
        entries.firstOrNull { it.playback is Playback.Embedded } ?: entries.firstOrNull()

    /** Our own codes, beside YouTube's: the player's page failed, or never became ready. */
    const val PAGE_ERROR = -2
    const val NEVER_READY = -3

    fun isVideoId(text: String) = videoIdPattern.matches(text)

    fun failure(code: Int): PlayerFailure = when (code) {
        101, 150, 153 -> PlayerFailure.NOT_EMBEDDABLE
        100 -> PlayerFailure.UNAVAILABLE
        else -> PlayerFailure.OTHER
    }

    /** Where "Open in YouTube" goes: the video's own page, which the YouTube app takes when installed. */
    fun openInYouTube(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

    /** The video id of a YouTube address that plays in the app, or null for any other (the list uses it to know which Stream plays here). */
    fun embeddedVideoId(url: String): String? = videoIdOf(url)

    /** The id in `watch?v=`, `youtu.be/`, `/live/` and `/embed/` addresses of YouTube itself; null for any other. */
    private fun videoIdOf(url: String): String? {
        val uri = try {
            URI(url.trim())
        } catch (e: java.net.URISyntaxException) {
            return null
        }
        if (uri.scheme?.lowercase() != "https" && uri.scheme?.lowercase() != "http") return null
        val host = uri.host?.lowercase() ?: return null
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val candidate = when {
            host == "youtu.be" -> segments.singleOrNull()
            host !in youTubeHosts -> null
            segments.size == 1 && segments[0] == "watch" -> queryValue(uri.rawQuery, "v")
            segments.size == 2 && (segments[0] == "live" || segments[0] == "embed") -> segments[1]
            else -> null
        }
        return candidate?.takeIf { isVideoId(it) }
    }

    private fun queryValue(query: String?, name: String): String? =
        query?.split('&')?.firstNotNullOfOrNull { pair ->
            val (key, value) = pair.split('=', limit = 2).let { it[0] to it.getOrNull(1) }
            if (key == name) value?.let { URLDecoder.decode(it, "UTF-8") } else null
        }
}
