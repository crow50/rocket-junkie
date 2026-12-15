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

    private fun sheet(provenance: Provenance, statement: String? = null, evidence: String? = null) =
        provenanceSheet(provenance, statement, evidence, now, resources, display).let { s ->
            // Newer locale data puts a narrow no-break space before "PM"; read it as a space.
            s.copy(added = s.added.replace('\u202f', ' '))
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
    fun anAssertedItemSaysWhichSourceListedItAndAsWhat() {
        assertEquals(
            ProvenanceSheet(
                origin = "Listed by Launch Library 2",
                detail = listOf("It's their map link for this pad."),
                sourcePage = SourcePage("See their record ›", "https://ll.thespacedevs.com/2.3.0/launches/1/"),
                added = "Added 2 h ago · Dec 10, 2026, 12:00 PM UTC",
            ),
            sheet(asserted, statement = "It's their map link for this pad."),
        )
    }

    @Test
    fun aDerivedItemSaysItWasMatchedByUsUnderWhichRuleAndOnWhatEvidence() {
        val evidence = "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC"

        assertEquals(
            ProvenanceSheet(
                origin = "Matched by us",
                detail = listOf("Rule: scrub-inference, version 1", "Matched on: target-time-moved", evidence),
                sourcePage = null,
                added = "Added 12 min ago · Dec 10, 2026, 1:48 PM UTC",
            ),
            // What a source "lists it as" is never said of something we matched ourselves.
            sheet(derived, statement = "It's a stream they list for this launch.", evidence = evidence),
        )
    }

    @Test
    fun whatTheApiDoesNotGiveIsNotMadeUp() {
        assertEquals(
            ProvenanceSheet(
                origin = "Matched by us",
                detail = listOf("Rule: scrub-inference"),
                sourcePage = null,
                added = "Time added not given",
            ),
            sheet(derived.copy(agentVersion = null, method = null, retrievedAt = null)),
        )
    }

    private fun reference(kind: String?, about: String?) =
        ApiReference("1", "https://example.test/", null, kind, about, "Name", asserted)

    @Test
    fun aReferenceIsDescribedByItsKindAndWhatItIsAbout() {
        assertEquals(
            listOf(
                "It's their map link for this pad.",
                "It's their official page for this rocket.",
                "It's their Wikipedia article for this agency.",
                "It's their web page for this program.",
                "It's a page they list.",
            ),
            listOf("map" to "pad", "official" to "rocket", "wikipedia" to "agency", null to "program", "official" to null)
                .map { (kind, about) -> referenceStatement(reference(kind, about), resources) },
        )
    }
}
