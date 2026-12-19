package app.rocketjunkie.alerts

import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.LaunchDetailSource
import app.rocketjunkie.launchpage.ProvenanceClass
import org.json.JSONException
import java.time.Clock
import java.time.Instant

/**
 * Whether alerts are held back at [at] for this Launch. Quiet hours, and the Visible override that lets a
 * Launch Likely or Possible to be seen through them, are #39: until it lands, nothing is quiet. An alert
 * held back is dropped, not delayed: a Stream that went live at 03:00 is old news at 07:00.
 */
fun interface QuietHours {
    fun isQuiet(launchId: String, at: Instant): Boolean

    companion object {
        val Never = QuietHours { _, _ -> false }
    }
}

/** The Streams of a Launch as the read API gives them now, or null when they could not be read. */
fun interface StreamsOfLaunch {
    /** Blocking, and called from a push handler, so it must give up quickly. */
    fun streamsOf(launchId: String): List<ApiStream>?
}

/**
 * Which Streams have been told of, kept across restarts so a replay, or the same Stream going live again
 * after a drop, is not told twice (#19). Keyed by our Stream id.
 */
interface StreamLedger {
    /** Streams that were ever alerted as live (or held back by quiet hours, which counts as told). */
    fun told(launchId: String): Set<String>

    /** Streams told of as live and not yet told of as ended: what an end alert may follow. */
    fun open(launchId: String): Set<String>

    fun save(launchId: String, told: Set<String>, open: Set<String>)
}

/**
 * "Stream is live" and "Stream ended" alerts for followed Launches (#19).
 *
 * Launch Library 2 is the only source that says a webcast is on, so there is nothing to weigh against
 * (truth discovery needs two sources claiming the same thing); the alert says whose claim it is by
 * naming the Stream only as the read API lists it, and a Stream we matched ourselves says so.
 * Only a non-hidden `youtube` Stream alerts: it is the kind Watch plays in the app.
 */
class StreamAlerts(
    private val follows: Follows,
    private val streams: StreamsOfLaunch,
    private val ledger: StreamLedger,
    private val scheduler: AlertScheduler,
    private val quiet: QuietHours = QuietHours.Never,
    private val clock: Clock = Clock.systemUTC(),
) {
    /**
     * The backend said this Launch's webcast went live or ended. Reads the Launch's Streams, which a push
     * does not name, and alerts for each that newly went live and each alerted one that is no longer.
     * A read that fails does nothing: push is best effort (docs/push.md).
     */
    @Synchronized
    fun onStreamChange(launchId: String, launchName: String) {
        if (!follows.isFollowed(launchId)) return
        val listed = streams.streamsOf(launchId) ?: return
        val told = ledger.told(launchId)
        val open = ledger.open(launchId)

        val live = listed.filter { it.live }.mapTo(HashSet()) { it.id }
        val newlyLive = listed.filter { it.live && !it.hidden && it.playbackKind == "youtube" && it.id !in told }
        val ended = listed.filter { it.id in open && it.id !in live }.map { it.id }.toSet() +
            // No longer listed at all (withdrawn): not on either.
            (open - listed.mapTo(HashSet()) { it.id })

        if (newlyLive.isEmpty() && ended.isEmpty()) return

        // Held back by quiet hours counts as told, so it is not announced later, but it is not "open":
        // an end is only news for a Stream that was announced as live.
        val held = quiet.isQuiet(launchId, clock.instant())
        ledger.save(
            launchId,
            told + newlyLive.map { it.id },
            (open - ended) + if (held) emptySet() else newlyLive.map { it.id }.toSet(),
        )
        if (held) return

        // One notification per Launch and channel, so of several Streams that went live together only the
        // best ranked (the API lists them ranked) is shown. A Stream going live is news over one ending.
        val first = newlyLive.firstOrNull()
        if (first != null) {
            scheduler.post(
                StreamWentLive(
                    launchId, launchName, first.id, first.title ?: first.publisher,
                    matchedByUs = first.provenance.type == ProvenanceClass.DERIVED,
                ),
            )
            return
        }
        val endedId = ended.firstOrNull() ?: return
        val endedStream = listed.firstOrNull { it.id == endedId }
        scheduler.post(StreamEnded(launchId, launchName, endedId, endedStream?.title ?: endedStream?.publisher))
    }
}

/** Reads a Launch's Streams from the read API's detail route, for the alerts above. */
class DetailStreamsOfLaunch(
    private val source: LaunchDetailSource,
    private val clock: Clock = Clock.systemUTC(),
) : StreamsOfLaunch {
    override fun streamsOf(launchId: String): List<ApiStream>? {
        val fetched = source.fetch(launchId, null) as? FetchResult.Fresh ?: return null
        return try {
            LaunchDetailJson.parse(fetched.body, clock.instant()).detail.streams
        } catch (e: JSONException) {
            null
        }
    }
}
