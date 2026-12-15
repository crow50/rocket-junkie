package app.rocketjunkie.watch

import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.Provenance
import app.rocketjunkie.launchpage.ProvenanceClass
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamPlaybackTest {
    private fun stream(
        url: String,
        kind: String? = "youtube",
        id: String = "s",
        ll2Type: String? = null,
        hidden: Boolean = false,
        provenance: ProvenanceClass = ProvenanceClass.ASSERTED,
    ) = ApiStream(
        id = id, url = url, title = null, publisher = null, language = null, ll2Type = ll2Type, playbackKind = kind,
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
}
