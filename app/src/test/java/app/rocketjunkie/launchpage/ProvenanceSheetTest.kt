package app.rocketjunkie.launchpage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.launchlist.TimeDisplay
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Seam: the pure function from a Provenance record to the four parts of "Why am I seeing this?". */
@RunWith(RobolectricTestRunner::class)
class ProvenanceSheetTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val display = TimeDisplay(Locale.US, ZoneId.of("UTC"))
    private val now = Instant.parse("2026-12-10T14:00:00Z")

    private fun sheet(provenance: Provenance, evidence: String? = null) =
        provenanceSheet(provenance, evidence, now, resources, display).let { s ->
            // Newer locale data puts a narrow no-break space before "PM"; read it as a space.
            s.copy(retrieved = s.retrieved.replace(' ', ' '))
        }

    private val asserted = Provenance(
        type = ProvenanceClass.ASSERTED, agentName = "Launch Library 2", agentVersion = null,
        method = "ll2-sweep", retrievedAt = Instant.parse("2026-12-10T12:00:00Z"),
        sourceUrl = "https://ll.thespacedevs.com/2.3.0/launches/1/", fields = listOf("pad.wiki_url", "pad.map_url"),
    )

    private val derived = Provenance(
        type = ProvenanceClass.DERIVED, agentName = "scrub-inference", agentVersion = "1",
        method = "target-time-moved", retrievedAt = Instant.parse("2026-12-10T13:48:00Z"),
        sourceUrl = null, fields = emptyList(),
    )

    @Test
    fun anAssertedItemSaysWhichSourceStatedIt() {
        assertEquals(
            ProvenanceSheet(
                origin = "From Launch Library 2",
                how = listOf("Source: Launch Library 2"),
                basedOn = listOf("Source fields: pad.wiki_url, pad.map_url"),
                sourcePage = SourcePage(
                    "Source page: https://ll.thespacedevs.com/2.3.0/launches/1/",
                    "https://ll.thespacedevs.com/2.3.0/launches/1/",
                ),
                retrieved = "Retrieved 2 h ago · Dec 10, 2026, 12:00 PM UTC",
            ),
            sheet(asserted),
        )
    }

    @Test
    fun aDerivedItemSaysItWasMatchedByUsUnderWhichRuleAndOnWhatEvidence() {
        val evidence = "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC"

        assertEquals(
            ProvenanceSheet(
                origin = "Matched by us",
                how = listOf("Rule: scrub-inference, version 1", "Method: target-time-moved"),
                basedOn = listOf(evidence),
                sourcePage = null,
                retrieved = "Retrieved 12 min ago · Dec 10, 2026, 1:48 PM UTC",
            ),
            sheet(derived, evidence),
        )
    }

    @Test
    fun whatTheApiDoesNotGiveIsNotMadeUp() {
        assertEquals(
            ProvenanceSheet(
                origin = "Matched by us",
                how = listOf("Rule: scrub-inference"),
                basedOn = listOf("Not given"),
                sourcePage = null,
                retrieved = "Retrieval time not given",
            ),
            sheet(derived.copy(agentVersion = null, method = null, retrievedAt = null)),
        )
    }
}
