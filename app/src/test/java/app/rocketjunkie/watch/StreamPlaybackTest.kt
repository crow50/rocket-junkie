package app.rocketjunkie.watch

import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.Provenance
import app.rocketjunkie.launchpage.ProvenanceClass
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class StreamPlaybackTest {
    private fun stream(
        url: String,
        kind: String? = "youtube",
        id: String = "s",
        language: String? = null,
        ll2Type: String? = null,
        hidden: Boolean = false,
        provenance: ProvenanceClass = ProvenanceClass.ASSERTED,
    ) = ApiStream(
        id = id, url = url, title = null, publisher = null, language = language, ll2Type = ll2Type, playbackKind = kind,
        hidden = hidden, live = false,
        provenance = Provenance(provenance, "Launch Library 2", null, null, null, null, emptyList()),
    )

    private fun embedded(videoId: String) = Playback.Embedded(videoId)

    @Test
    fun aYouTubeStreamIsPlayedInTheAppFromTheVideoIdInItsUrl() {
        val urls = listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=5",
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "https://www.youtube.com/live/dQw4w9WgXcQ?feature=share",
            "https://www.youtube.com/embed/dQw4w9WgXcQ",
            "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ",
        )
        for (url in urls) assertEquals(url, embedded("dQw4w9WgXcQ"), StreamPlayback.of(stream(url)))
    }

    @Test
    fun anythingElseIsOpenedOutsideTheApp() {
        // Not marked as YouTube by the API, or no video id can be read: open the page as given.
        assertEquals(Playback.OpenLink("https://example.test/s"), StreamPlayback.of(stream("https://example.test/s")))
        assertEquals(
            Playback.OpenLink("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            StreamPlayback.of(stream("https://www.youtube.com/watch?v=dQw4w9WgXcQ", kind = "open_link")),
        )
        assertEquals(
            Playback.OpenLink("https://www.youtube.com/@agency"),
            StreamPlayback.of(stream("https://www.youtube.com/@agency")),
        )
        assertEquals(
            Playback.OpenLink("https://www.youtube.com/watch?v=short"),
            StreamPlayback.of(stream("https://www.youtube.com/watch?v=short")),
        )
        assertEquals(
            Playback.OpenLink("https://evil.test/watch?v=dQw4w9WgXcQ"),
            StreamPlayback.of(stream("https://evil.test/watch?v=dQw4w9WgXcQ")),
        )
    }

    @Test
    fun aVideoThatCannotBeEmbeddedFallsBackToOpeningItInYouTube() {
        // 101 and 150 are the owner's refusal; 153 is a missing Referer. Every failure offers the way out.
        for (code in listOf(101, 150, 153)) {
            assertEquals("code $code", PlayerFailure.NOT_EMBEDDABLE, StreamPlayback.failure(code))
        }
        assertEquals(PlayerFailure.UNAVAILABLE, StreamPlayback.failure(100))
        for (code in listOf(2, 5, 0, -1, 999)) {
            assertEquals("code $code", PlayerFailure.OTHER, StreamPlayback.failure(code))
        }
    }

    @Test
    fun openInYouTubeUsesTheCanonicalWatchAddress() {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", StreamPlayback.openInYouTube("dQw4w9WgXcQ"))
    }

    @Test
    fun thePickerKeepsTheApisOrderHidesHiddenStreamsAndLabelsWhoSaidWhat() {
        val official = stream("https://youtu.be/aaaaaaaaaaa", id = "1", ll2Type = "Official Webcast")
        val x = stream("https://x.com/agency/status/1", kind = "open_link", id = "2", hidden = true)
        val matched = stream("https://youtu.be/bbbbbbbbbbb", id = "3", provenance = ProvenanceClass.DERIVED)
        val plain = stream("https://example.test/s", kind = "open_link", id = "4")

        val entries = StreamPlayback.picker(listOf(official, x, matched, plain))

        assertEquals(listOf("1", "3", "4"), entries.map { it.stream.id })
        assertEquals(
            listOf(StreamLabel.Ll2Type("Official Webcast"), StreamLabel.ThirdPartyMatchedByUs, StreamLabel.None),
            entries.map { it.label },
        )
        assertEquals(listOf(embedded("aaaaaaaaaaa"), embedded("bbbbbbbbbbb"), Playback.OpenLink("https://example.test/s")), entries.map { it.playback })
    }

    @Test
    fun aMatchedStreamIsLabelledThirdPartyWhateverTypeItCarries() {
        val matched = stream("https://youtu.be/bbbbbbbbbbb", ll2Type = "Official Webcast", provenance = ProvenanceClass.DERIVED)

        assertEquals(StreamLabel.ThirdPartyMatchedByUs, StreamPlayback.picker(listOf(matched)).single().label)
    }

    // The shapes below are copied from the real captures of 2026-12-19 (see test/streams-real.test.ts),
    // with the API's ranking as given.
    private val ariane62 = listOf(
        stream("https://youtu.be/aaaaaaaaaaa", id = "arianespace-fr", language = "French", ll2Type = "Official Webcast"),
        stream("https://youtu.be/bbbbbbbbbbb", id = "esa-en", language = "English", ll2Type = "Official Webcast"),
        stream("https://youtu.be/ccccccccccc", id = "arianespace-en", language = "English", ll2Type = "Official Webcast"),
    )
    private val english = listOf(Locale.ENGLISH)
    private val french = listOf(Locale.FRENCH)

    private fun ids(streams: List<ApiStream>, phone: List<Locale>) = StreamPlayback.picker(streams, phone).map { it.stream.id }

    @Test
    fun anEnglishPhoneListsTheEnglishStreamsFirstAndAFrenchPhoneTheFrenchOne() {
        assertEquals(listOf("esa-en", "arianespace-en", "arianespace-fr"), ids(ariane62, english))
        assertEquals(listOf("arianespace-fr", "esa-en", "arianespace-en"), ids(ariane62, french))
    }

    @Test
    fun aPhoneWithTwoPreferredLanguagesOrdersByThatList() {
        val long12 = listOf(
            stream("https://youtu.be/ddddddddddd", id = "cn", language = "Chinese"),
            stream("https://youtu.be/eeeeeeeeeee", id = "en", language = "English"),
            stream("https://youtu.be/fffffffffff", id = "fr", language = "French"),
        )
        assertEquals(listOf("fr", "en", "cn"), ids(long12, listOf(Locale.FRENCH, Locale.ENGLISH)))
        assertEquals(listOf("en", "fr", "cn"), ids(long12, listOf(Locale.ENGLISH, Locale.FRENCH)))
    }

    @Test
    fun aStreamWithNoLanguageFollowsTheMatchingOnesAndComesBeforeTheOthers() {
        // Amazon Leo's shape: the English streams carry a language, one extra stream carries none.
        val streams = listOf(
            stream("https://youtu.be/aaaaaaaaaaa", id = "fr", language = "French"),
            stream("https://youtu.be/bbbbbbbbbbb", id = "none"),
            stream("https://youtu.be/ccccccccccc", id = "en", language = "English"),
            stream("https://youtu.be/ddddddddddd", id = "blank", language = "  "),
        )
        assertEquals(listOf("en", "none", "blank", "fr"), ids(streams, english))
    }

    @Test
    fun aLanguageNameNoDeviceLanguageMatchesSortsWithTheRestAndMatchingIgnoresCase() {
        val streams = listOf(
            stream("https://youtu.be/aaaaaaaaaaa", id = "klingon", language = "Klingon"),
            stream("https://youtu.be/bbbbbbbbbbb", id = "en", language = "english"),
            stream("https://youtu.be/ccccccccccc", id = "fr", language = "French"),
        )
        assertEquals(listOf("en", "klingon", "fr"), ids(streams, english))
    }

    @Test
    fun insideALanguageTheApisOrderIsKeptAndHiddenStreamsStayHidden() {
        val streams = listOf(
            stream("https://youtu.be/aaaaaaaaaaa", id = "1", language = "English"),
            stream("https://x.com/a/status/1", kind = "open_link", id = "x", language = "English", hidden = true),
            stream("https://youtu.be/bbbbbbbbbbb", id = "2", language = "French"),
            stream("https://youtu.be/ccccccccccc", id = "3", language = "English"),
        )
        assertEquals(listOf("1", "3", "2"), ids(streams, english))
    }

    @Test
    fun theDefaultStreamIsTheFirstEntryWhateverTheLanguage() {
        assertEquals("arianespace-fr", StreamPlayback.picker(ariane62, french).first().stream.id)
        assertEquals("esa-en", StreamPlayback.picker(ariane62, english).first().stream.id)
    }

    // US EVA-103, 27 Dec: NASA+ page ranked first, the same broadcast on YouTube second (#180).
    @Test
    fun theDefaultStreamIsTheFirstThatPlaysInTheAppAndThePageIsTheFallback() {
        val nasaPage = stream("https://plus.nasa.gov/scheduled-video/u-s-spacewalk-103/", kind = "open_link", id = "page")
        val youtube = stream("https://www.youtube.com/watch?v=HTJjdMPllkQ", id = "yt")
        val entries = StreamPlayback.picker(listOf(nasaPage, youtube), phone = listOf(Locale.US))

        assertEquals(listOf("page", "yt"), entries.map { it.stream.id })
        assertEquals("yt", StreamPlayback.default(entries)?.stream?.id)
        assertEquals(embedded("HTJjdMPllkQ"), StreamPlayback.default(entries)?.playback)
    }

    @Test
    fun withNoStreamThatPlaysInTheAppTheFirstIsTheDefaultAndNoneGivesNull() {
        val a = stream("https://example.test/a", kind = "open_link", id = "a")
        val b = stream("https://example.test/b", kind = "open_link", id = "b")
        assertEquals("a", StreamPlayback.default(StreamPlayback.picker(listOf(a, b), phone = listOf(Locale.US)))?.stream?.id)
        assertEquals(null, StreamPlayback.default(emptyList()))
    }
}
