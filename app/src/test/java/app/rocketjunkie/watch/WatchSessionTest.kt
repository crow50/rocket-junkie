package app.rocketjunkie.watch

import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.Provenance
import app.rocketjunkie.launchpage.ProvenanceClass
import app.rocketjunkie.telemetry.UsageEvent
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [WatchSession] (#218): selection, pinning, withdrawal, privacy notice,
 * usage counting, failure deduplication, and Picture-in-Picture eligibility.
 */
class WatchSessionTest {
    private val provenance = Provenance(
        type = ProvenanceClass.ASSERTED,
        agentName = "Launch Library 2",
        agentVersion = null,
        method = "vid_urls",
        retrievedAt = Instant.parse("2027-03-01T12:00:00Z"),
        sourceUrl = null,
        fields = emptyList(),
    )

    private fun yt(id: String, videoId: String, live: Boolean = false) = ApiStream(
        id = id,
        url = "https://www.youtube.com/watch?v=$videoId",
        title = "Stream $id",
        publisher = "NASA",
        ll2Type = "Official Webcast",
        language = "English",
        playbackKind = "youtube",
        hidden = false,
        live = live,
        provenance = provenance,
    )

    private fun external(id: String, url: String) = ApiStream(
        id = id,
        url = url,
        title = "External $id",
        publisher = "SpaceX",
        ll2Type = "Official Webcast",
        language = "English",
        playbackKind = "open_link",
        hidden = false,
        live = false,
        provenance = provenance,
    )

    private fun session(
        streams: List<ApiStream>,
        watchStreamId: String? = null,
        initialChoice: WatchChoice? = WatchChoice.WATCH_HERE,
        usage: MutableList<UsageEvent> = mutableListOf(),
        opened: MutableList<String> = mutableListOf(),
        onScroll: () -> Unit = {},
    ) = WatchSession(
        streams = streams,
        watchStreamId = watchStreamId,
        choices = WatchChoices(InMemoryWatchChoicePersistence(initialChoice)),
        onUsage = { usage += it },
        onOpenExternal = { opened += it },
        onScrollToPlayer = onScroll,
    )

    @Test
    fun playingStreamStaysPinnedAcrossRerankingAndFallsBackToIdleWhenWithdrawn() {
        val a = yt("1", "AAAAAAAAAAA")
        val b = yt("2", "BBBBBBBBBBB")
        var scrolled = 0
        val usage = mutableListOf<UsageEvent>()
        val s = session(listOf(a, b), usage = usage) { scrolled++ }

        assertEquals("1", s.selected?.stream?.id)
        assertEquals(WatchMode.Idle, s.mode)
        assertFalse(s.pipEligible)

        s.watch(s.entries[1])
        assertEquals("2", s.selected?.stream?.id)
        assertEquals(WatchMode.Playing("BBBBBBBBBBB"), s.mode)
        assertTrue(s.pipEligible)
        assertEquals(1, scrolled)
        assertEquals(listOf(UsageEvent.StreamStartedInApp), usage)

        // Refresh reverses stream order: stream 2 remains pinned.
        s.updateStreams(listOf(a, b))
        assertEquals("2", s.selected?.stream?.id)
        assertEquals(WatchMode.Playing("BBBBBBBBBBB"), s.mode)

        // Stream 2 is withdrawn: returns to Idle on best stream without auto-starting it.
        s.updateStreams(listOf(a))
        assertEquals("1", s.selected?.stream?.id)
        assertEquals(WatchMode.Idle, s.mode)
        assertFalse(s.pipEligible)
    }

    @Test
    fun preselectedStreamCountsOnceOnInitialOpenAndRespectsPrivacyChoice() {
        val a = yt("1", "AAAAAAAAAAA", live = true)
        val usage = mutableListOf<UsageEvent>()
        val opened = mutableListOf<String>()

        val playHere = session(listOf(a), watchStreamId = "1", initialChoice = WatchChoice.WATCH_HERE, usage = usage)
        assertEquals(WatchMode.Playing("AAAAAAAAAAA"), playHere.mode)
        playHere.onInitialOpen()
        playHere.onInitialOpen()
        assertEquals(listOf(UsageEvent.StreamStartedInApp), usage)

        // With no choice yet, opening asks first and does not play until confirmed.
        val askUsage = mutableListOf<UsageEvent>()
        val asking = session(listOf(a), watchStreamId = "1", initialChoice = null, usage = askUsage)
        assertEquals(WatchMode.Idle, asking.mode)
        asking.onInitialOpen()
        assertEquals("1", asking.askingEntry?.stream?.id)
        assertEquals(emptyList<UsageEvent>(), askUsage)

        asking.confirmWatchHere()
        assertNull(asking.askingEntry)
        assertEquals(WatchMode.Playing("AAAAAAAAAAA"), asking.mode)
        assertEquals(listOf(UsageEvent.StreamStartedInApp), askUsage)

        // With OPEN_IN_YOUTUBE chosen, opens externally instead of embedding.
        val extUsage = mutableListOf<UsageEvent>()
        val ext = session(listOf(a), watchStreamId = "1", initialChoice = WatchChoice.OPEN_IN_YOUTUBE, usage = extUsage, opened = opened)
        assertEquals(WatchMode.Idle, ext.mode)
        ext.onInitialOpen()
        assertEquals(listOf("https://www.youtube.com/watch?v=AAAAAAAAAAA"), opened)
        assertEquals(listOf(UsageEvent.StreamStartedExternal), extUsage)
    }

    @Test
    fun playerErrorsDeduplicateUsageCountAndDisablePipUntilRestarted() {
        val a = yt("1", "AAAAAAAAAAA")
        val usage = mutableListOf<UsageEvent>()
        val s = session(listOf(a), usage = usage)

        s.watchSelected()
        assertTrue(s.pipEligible)

        s.onPlayerError(150)
        s.onPlayerError(150)
        assertEquals(WatchMode.Failed(PlayerFailure.NOT_EMBEDDABLE, "AAAAAAAAAAA"), s.mode)
        assertFalse(s.pipEligible)
        assertEquals(listOf(UsageEvent.StreamStartedInApp, UsageEvent.StreamFailed), usage)
    }

    @Test
    fun openLinkStreamOpensExternallyAndCountsExternalStart() {
        val ext = external("1", "https://example.test/live")
        val usage = mutableListOf<UsageEvent>()
        val opened = mutableListOf<String>()
        val s = session(listOf(ext), usage = usage, opened = opened)

        s.watchSelected()

        assertEquals(WatchMode.Idle, s.mode)
        assertEquals(listOf("https://example.test/live"), opened)
        assertEquals(listOf(UsageEvent.StreamStartedExternal), usage)
    }
}
