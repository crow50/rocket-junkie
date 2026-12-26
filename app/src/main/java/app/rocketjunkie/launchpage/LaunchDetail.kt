package app.rocketjunkie.launchpage

import app.rocketjunkie.imagery.NasaImage
import app.rocketjunkie.launchlist.ApiLaunch
import java.time.Instant

/** The Provenance classes the app can show. Unverified items are never shown. */
enum class ProvenanceClass { ASSERTED, DERIVED }

/** Where a piece of information came from, as the read API gives it. */
data class Provenance(
    val type: ProvenanceClass,
    /** The source (for Asserted) or the rule (for Derived). */
    val agentName: String?,
    val agentVersion: String?,
    val method: String?,
    val retrievedAt: Instant?,
    val sourceUrl: String?,
    /** The fields of the source's record a Reference was seen in. */
    val fields: List<String>,
)

data class ApiStream(
    val id: String,
    val url: String,
    val title: String?,
    val publisher: String?,
    val language: String?,
    /** LL2's own name for what kind of Stream it is, such as `Official Webcast`; shown as LL2's claim. */
    val ll2Type: String? = null,
    val playbackKind: String?,
    val hidden: Boolean,
    val live: Boolean,
    val provenance: Provenance,
)

data class ApiReference(
    val id: String,
    val url: String,
    val title: String?,
    /** `official`, `wikipedia`, `map`, or something we do not know. */
    val kind: String?,
    val about: String?,
    val aboutName: String?,
    val provenance: Provenance,
)

/** Why a try is Scrubbed. */
data class ApiScrub(val evidence: String?, val provenance: Provenance?)

/** One Launch with everything its page shows. */
data class LaunchDetail(
    /** The same model the list uses, so both screens time and label a Launch the same way. */
    val launch: ApiLaunch,
    val agency: String?,
    val mission: String?,
    val missionDescription: String?,
    val windowStart: Instant?,
    /** Ranked by the API, best first. */
    val streams: List<ApiStream>,
    val references: List<ApiReference>,
    val scrub: ApiScrub?,
    val previousLaunchId: String?,
    val nextLaunchId: String?,
    /** The rocket's configuration, boosters and landings; null until the Launch has had a detailed lookup (#60). */
    val rocketDetail: ApiRocketDetail? = null,
    /** The planned timeline (#107); null until a detailed lookup has shown one. Only the detail has it, never the list. */
    val timeline: ApiTimeline? = null,
    /** Pictures from NASA's library that matched this Launch, newest first (#31). Only the detail has them, never the list. */
    val images: List<NasaImage> = emptyList(),
)
