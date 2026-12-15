package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.ApiDocExamples
import app.rocketjunkie.launchlist.LaunchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Seam: reading `GET /launches/:id`. Expected values are literals from docs/api.md. */
@RunWith(RobolectricTestRunner::class)
class LaunchDetailJsonTest {
    private val serverTime = Instant.parse("2026-12-10T12:00:00Z")

    @Test
    fun readsTheDocumentedDetailExample() {
        val response = LaunchDetailJson.parse(ApiDocExamples.body("/launches/1"), serverTime)
        val detail = response.detail

        assertEquals(Instant.parse("2026-12-10T12:00:00Z"), response.dataAsOf)
        assertEquals("1", detail.launch.id)
        assertEquals("Falcon 9 Block 5 | Starlink Group 12-1", detail.launch.name)
        assertEquals(LaunchState.GO, detail.launch.state)
        assertEquals("SpaceX", detail.agency)
        assertEquals("Starlink Group 12-1", detail.mission)
        assertEquals("A batch of satellites for the Starlink mega-constellation.", detail.missionDescription)
        assertEquals(Instant.parse("2026-12-12T03:15:00Z"), detail.windowStart)
        assertNull(detail.scrub)
        assertNull(detail.previousLaunchId)
        assertNull(detail.nextLaunchId)

        assertEquals(
            listOf(
                ApiStream(
                    id = "1", url = "https://www.youtube.com/watch?v=exampleVid1", title = "Starlink Mission",
                    publisher = null, language = null, playbackKind = "youtube", hidden = false, live = false,
                    provenance = Provenance(
                        type = ProvenanceClass.DERIVED, agentName = "stream-match", agentVersion = "1",
                        method = "channel+window+mission", retrievedAt = Instant.parse("2026-12-11T02:30:00Z"),
                        sourceUrl = null, fields = emptyList(),
                    ),
                ),
            ),
            detail.streams,
        )

        val pad = detail.references[0]
        assertEquals("wikipedia", pad.kind)
        assertEquals("pad", pad.about)
        assertEquals("Space Launch Complex 40", pad.aboutName)
        assertEquals(
            Provenance(
                type = ProvenanceClass.ASSERTED, agentName = "Launch Library 2", agentVersion = null,
                method = "ll2-sweep", retrievedAt = Instant.parse("2026-12-10T12:00:00Z"),
                sourceUrl = "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/",
                fields = listOf("pad.wiki_url"),
            ),
            pad.provenance,
        )
        assertEquals(listOf("1", "2"), detail.references.map { it.id })
    }
}
