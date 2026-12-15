package app.rocketjunkie.launchpage

import android.content.res.Resources
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.AgeLabel
import app.rocketjunkie.launchlist.TimeDisplay
import java.time.Duration
import java.time.Instant

/** What "Where this came from" says, top to bottom. */
data class ProvenanceSheet(
    /** The class in plain words. */
    val origin: String,
    /** How it got here and what that rests on. */
    val detail: List<String>,
    /** The source's own record, openable. */
    val sourcePage: SourcePage?,
    /** When it was retrieved. An unchanged item keeps its first time, so this is not a last check. */
    val added: String,
)

/** A line of the sheet that opens [url]. */
data class SourcePage(val text: String, val url: String)

/** What the source lists a Reference as: "It's their map link for this pad." */
fun referenceStatement(reference: ApiReference, resources: Resources): String {
    val about = reference.about ?: return resources.getString(R.string.statement_page_unplaced)
    val statement = when (reference.kind) {
        "official" -> R.string.statement_official
        "wikipedia" -> R.string.statement_wikipedia
        "map" -> R.string.statement_map
        else -> R.string.statement_page
    }
    return resources.getString(statement, about)
}

/**
 * Words a Provenance record for the viewer. Every value comes from the record, [statement] (what the
 * source lists the item as) or [evidence] (a scrub's own text); what the API does not give is said to
 * be missing, never filled in.
 */
fun provenanceSheet(
    provenance: Provenance,
    statement: String?,
    evidence: String?,
    /** The server's time now, so the age does not depend on the phone's clock. */
    now: Instant,
    resources: Resources,
    display: TimeDisplay,
): ProvenanceSheet {
    val agent = provenance.agentName
    val origin: String
    val detail: List<String>
    when (provenance.type) {
        ProvenanceClass.ASSERTED -> {
            origin = resources.getString(R.string.why_listed_by, agent ?: resources.getString(R.string.why_some_source))
            detail = listOfNotNull(statement, evidence)
        }
        ProvenanceClass.DERIVED -> {
            origin = resources.getString(R.string.why_matched_by_us)
            val version = provenance.agentVersion
            detail = listOfNotNull(
                agent?.let {
                    if (version == null) resources.getString(R.string.why_rule, it)
                    else resources.getString(R.string.why_rule_version, it, version)
                },
                provenance.method?.let { resources.getString(R.string.why_method, it) },
                evidence,
            )
        }
    }
    return ProvenanceSheet(
        origin = origin,
        detail = detail.ifEmpty { listOf(resources.getString(R.string.why_not_given)) },
        sourcePage = provenance.sourceUrl?.let { SourcePage(resources.getString(R.string.why_see_record), it) },
        added = provenance.retrievedAt?.let {
            resources.getString(R.string.why_added, ago(it, now, resources), display.dateTime(it))
        } ?: resources.getString(R.string.why_added_not_given),
    )
}

/** "12 min ago", in the same steps as the data age. */
private fun ago(then: Instant, now: Instant, resources: Resources): String {
    val label = AgeLabel.of(Duration.between(then, now))
    return when (label.unit) {
        AgeLabel.Unit.JUST_NOW -> resources.getString(R.string.ago_just_now)
        AgeLabel.Unit.MINUTES -> resources.getString(R.string.ago_minutes, label.amount)
        AgeLabel.Unit.HOURS -> resources.getString(R.string.ago_hours, label.amount)
        AgeLabel.Unit.DAYS -> resources.getString(R.string.ago_days, label.amount)
    }
}
