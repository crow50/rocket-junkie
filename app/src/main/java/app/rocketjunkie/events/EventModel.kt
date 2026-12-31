package app.rocketjunkie.events

import app.rocketjunkie.alerts.SubjectKey
import app.rocketjunkie.launchlist.LaunchGroup
import app.rocketjunkie.launchlist.RowTiming
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.json.JSONException
import org.json.JSONObject

/**
 * The key an Event is followed under (#116): the same text as its page key, `event:<id>`. A Launch is followed under its
 * Launch Library 2 id, a UUID, so the two can never meet and the Follows already kept need no change.
 */
fun eventFollowKey(eventId: String) = SubjectKey.Event(eventId).wireKey

fun isEventFollowKey(key: String) = SubjectKey.parse(key) is SubjectKey.Event

/** The ids of the followed Events in [followed], a mix of Launch ids and follow keys. */
fun followedEventIds(followed: Set<String>): Set<String> =
    followed.mapNotNullTo(HashSet()) { (SubjectKey.parse(it) as? SubjectKey.Event)?.id }

/** Which of the list's views an Event belongs in, as the Worker serves it (docs/api.md). Anything new is [WITH_STREAM]. */
enum class EventGroup {
    /** Listed whatever else is known: spacewalks, dockings and the like. */
    ALWAYS,

    /** Listed only when it has a Stream that is not hidden. */
    WITH_STREAM,

    /** A Press Event: never in the default view. */
    PRESS,
    ;

    companion object {
        fun fromWire(name: String?): EventGroup = when (name) {
            "always" -> ALWAYS
            "press" -> PRESS
            else -> WITH_STREAM
        }
    }
}

/** One Stream of an Event: only what the list needs to offer it. */
data class ApiEventStream(
    /** Our id for the Stream, which the Event page selects it by. */
    val id: String,
    val url: String,
    val hidden: Boolean,
    val live: Boolean,
    val publisher: String?,
    val playbackKind: String?,
)

/** An Event (spacewalk, docking, landing...) as the read API returns it, with only what the list uses. */
data class ApiEvent(
    val id: String,
    val name: String,
    /** LL2's type name as given, for example "Docking" or "EVA". */
    val typeName: String?,
    val group: EventGroup,
    val date: Instant?,
    val datePrecision: String?,
    val dateTbd: Boolean,
    val timeTbd: Boolean,
    val duration: Duration?,
    val location: String?,
    val webcastLive: Boolean,
    /** The ids of the Launches it is about, as far as the Worker holds them. */
    val launchIds: List<String>,
    val streams: List<ApiEventStream>,
) {
    /** The Streams a person may be offered: not hidden. */
    val visibleStreams: List<ApiEventStream> get() = streams.filterNot { it.hidden }

    /** When it is over, if known: its date plus its duration. */
    val end: Instant? get() = date?.plus(duration ?: Duration.ZERO)
}

/** Reads the body of `GET /events` (docs/api.md). Unknown fields are ignored; one unreadable Event never hides the rest. */
object EventsJson {
    fun parse(body: String): List<ApiEvent> {
        val array = JSONObject(body).getJSONArray("events")
        return buildList {
            for (i in 0 until array.length()) event(array.optJSONObject(i) ?: continue)?.let(::add)
        }
    }

    private fun text(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key, "").trim().ifEmpty { null }

    private fun instant(o: JSONObject, key: String): Instant? =
        text(o, key)?.let { try { Instant.parse(it) } catch (e: DateTimeException) { null } }

    internal fun event(o: JSONObject): ApiEvent? {
        val id = text(o, "id") ?: return null
        val name = text(o, "name") ?: return null
        val streams = o.optJSONArray("streams")
        val launches = o.optJSONArray("launchIds")
        return ApiEvent(
            id = id,
            name = name,
            typeName = o.optJSONObject("type")?.let { text(it, "name") },
            group = EventGroup.fromWire(text(o, "group")),
            date = instant(o, "date"),
            datePrecision = text(o, "datePrecision"),
            // A response that lacks the flags (an older Worker) is read as a dated Event only when it has a date.
            dateTbd = if (o.has("dateTbd")) o.optBoolean("dateTbd") else instant(o, "date") == null,
            timeTbd = o.optBoolean("timeTbd"),
            duration = if (o.isNull("durationSeconds")) null else o.optLong("durationSeconds", -1).takeIf { it >= 0 }?.let(Duration::ofSeconds),
            location = text(o, "location"),
            webcastLive = o.optBoolean("webcastLive"),
            launchIds = List(launches?.length() ?: 0) { launches!!.optString(it) }.filter { it.isNotEmpty() },
            streams = List(streams?.length() ?: 0) { i ->
                val s = streams!!.optJSONObject(i)
                if (s == null) null else text(s, "url")?.let {
                    ApiEventStream(text(s, "id") ?: it, it, s.optBoolean("hidden"), s.optBoolean("live"), text(s, "publisher"), text(s, "playbackKind"))
                }
            }.filterNotNull(),
        )
    }

    /** Whether [body] parses at all, so a bad copy in the cache is dropped rather than shown. */
    fun isReadable(body: String): Boolean = try {
        parse(body)
        true
    } catch (e: JSONException) {
        false
    }
}

/** The list's three chips and what each shows (issue #28). */
data class EventFilter(
    val launches: Boolean = false,
    val events: Boolean = false,
    /** The kinds of Event shown (#200), from the sheet the person chose them in: all of them until they untick some. */
    val kinds: Set<EventKind> = EventKind.DEFAULT,
    val followedOnly: Boolean = false,
) {
    /** Neither chip on shows both; Launches on, only launches; Events on, only events; both on, both. */
    val showLaunches: Boolean get() = launches || !events

    /** The Followed chip keeps only the followed Events (#116); the chips decide the rest as for Launches. */
    val showEvents: Boolean get() = events || !launches
}

/** One Event's row: its group (the list's three), its timing, and nothing the Launch rows have. */
data class EventRow(val event: ApiEvent, val group: LaunchGroup, val timing: RowTiming)

object EventListing {
    /**
     * The Events the list shows under [filter], at [now], each with its group and timing, in group and time order.
     * [followed] is the follow keys ([eventFollowKey]); with the Followed chip on, only those Events show, press or not.
     */
    fun rows(events: List<ApiEvent>, filter: EventFilter, now: Instant, recentFor: Duration, followed: Set<String> = emptySet()): List<EventRow> {
        if (!filter.showEvents) return emptyList()
        val rows = events.filter { if (filter.followedOnly) eventFollowKey(it.id) in followed else shown(it, filter) }.mapNotNull { e -> group(e, now, recentFor)?.let { EventRow(e, it, timing(e, now)) } }
        val byTime = compareBy<EventRow, Instant?>(nullsLast()) { it.event.date }.thenBy { it.event.name }.thenBy { it.event.id }
        return rows.sortedWith(compareBy<EventRow> { it.group }.then { a, b -> if (a.group == LaunchGroup.RECENT) byTime.compare(b, a) else byTime.compare(a, b) })
    }

    /** The Events a view shows: of a kind that is ticked, and with a Stream to watch where the Worker says so. */
    fun shown(e: ApiEvent, filter: EventFilter): Boolean = EventKind.of(e) in filter.kinds && when (e.group) {
        EventGroup.ALWAYS, EventGroup.PRESS -> true
        EventGroup.WITH_STREAM -> e.visibleStreams.isNotEmpty()
    }

    fun group(e: ApiEvent, now: Instant, recentFor: Duration): LaunchGroup? {
        val date = e.date
        if (e.dateTbd || date == null) return LaunchGroup.DATE_TBD
        val end = if (e.timeTbd) dayEnd(date) else e.end!!
        if (!end.isAfter(now)) return if (end.isBefore(now.minus(recentFor))) null else LaunchGroup.RECENT
        return LaunchGroup.NEXT_UP
    }

    fun timing(e: ApiEvent, now: Instant): RowTiming {
        val date = e.date
        if (e.dateTbd || date == null) return RowTiming.DateTbd(e.datePrecision, date)
        if (e.timeTbd) return if (!now.isBefore(dayEnd(date))) RowTiming.StatusOnly else RowTiming.TimeTbd(dayStart(date))
        return when {
            !e.end!!.isAfter(now) -> RowTiming.StatusOnly
            !date.isAfter(now) -> RowTiming.Underway
            else -> RowTiming.Countdown(Duration.between(now, date), date)
        }
    }

    private fun dayStart(t: Instant): Instant = t.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant()

    private fun dayEnd(t: Instant): Instant = dayStart(t).plus(1, ChronoUnit.DAYS)
}

/** A row of the list: a Launch or an Event, merged by time within a group. */
sealed interface ListEntry {
    val key: String
    val time: Instant?
    val group: LaunchGroup
    val timing: RowTiming

    data class OfLaunch(val row: app.rocketjunkie.launchlist.LaunchRow) : ListEntry {
        override val key get() = row.launch.id
        override val time get() = row.launch.targetTime
        override val group get() = row.group
        override val timing get() = row.timing
    }

    data class OfEvent(val row: EventRow) : ListEntry {
        // Apart from every Launch's key, so the two lists' ids can never collide.
        override val key get() = "event-" + row.event.id
        override val time get() = row.event.date
        override val group get() = row.group
        override val timing get() = row.timing
    }
}

object ListEntries {
    /** Launch rows and Event rows of one group as one list, by time, name and id; [reverse] puts the latest first (Recent). */
    fun merge(launches: List<app.rocketjunkie.launchlist.LaunchRow>, events: List<EventRow>, reverse: Boolean): List<ListEntry> {
        val all = launches.map { ListEntry.OfLaunch(it) } + events.map { ListEntry.OfEvent(it) }
        val byTime = compareBy<ListEntry, Instant?>(nullsLast()) { it.time }.thenBy { it.key }
        return all.sortedWith(if (reverse) byTime.reversed() else byTime)
    }

    /**
     * The one item for the large card at the top of the list (#156): the next thing in Next up, from [launches] and [events] as they
     * are shown, so a filter that narrows them narrows the spotlight too, and none shown means no spotlight. In this order:
     *  1. a Launch in flight (the rule Launches always had);
     *  2. an Event that is Underway, so what is happening now comes before what is coming;
     *  3. the soonest with a countdown, a Launch or an Event, a Launch winning a tie, so an Overdue Launch or a day-only Event does not
     *     take the place of one still to watch;
     *  4. the first in Next up, by time.
     * Between 1 and 2, with a [now]: a Launch past its time, not yet confirmed in flight, inside the tracker's window (#55).
     * Both lists are in their own time order already ([LaunchTiming.rows], [EventListing.rows]).
     */
    fun spotlight(launches: List<app.rocketjunkie.launchlist.LaunchRow>, events: List<EventRow>, now: java.time.Instant? = null): ListEntry? {
        val nextLaunches = launches.filter { it.group == LaunchGroup.NEXT_UP }
        val nextEvents = events.filter { it.group == LaunchGroup.NEXT_UP }
        nextLaunches.firstOrNull { it.launch.state == app.rocketjunkie.launchlist.LaunchState.IN_FLIGHT }?.let { return ListEntry.OfLaunch(it) }
        // A Launch past its time with liftoff not yet confirmed, still inside the tracker's window (#55), keeps the card: it is the one to watch,
        // not an overdue one to look past. Without a clock there is no window to know.
        if (now != null) {
            nextLaunches.firstOrNull { it.timing is RowTiming.AwaitingUpdate && app.rocketjunkie.launchlist.FlightTracker.inWindow(it.launch, now) }
                ?.let { return ListEntry.OfLaunch(it) }
        }
        nextEvents.firstOrNull { it.timing is RowTiming.Underway }?.let { return ListEntry.OfEvent(it) }
        val countingLaunch = nextLaunches.firstOrNull { it.timing is RowTiming.Countdown }?.let { ListEntry.OfLaunch(it) }
        val countingEvent = nextEvents.firstOrNull { it.timing is RowTiming.Countdown }?.let { ListEntry.OfEvent(it) }
        earlier(countingLaunch, countingEvent)?.let { return it }
        return earlier(nextLaunches.firstOrNull()?.let { ListEntry.OfLaunch(it) }, nextEvents.firstOrNull()?.let { ListEntry.OfEvent(it) })
    }

    /** Whichever of the two is first in time; the Launch on a tie, and the one that is there when the other is not. */
    private fun earlier(launch: ListEntry?, event: ListEntry?): ListEntry? = when {
        launch == null -> event
        event == null -> launch
        else -> {
            val l = launch.time
            val e = event.time
            if (e != null && (l == null || e.isBefore(l))) event else launch
        }
    }
}
