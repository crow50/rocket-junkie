package app.rocketjunkie.events

/** An Event whose Stream is live now, for the Live now strip (#29): one tap watches [streamId] on the Event's page. */
data class LiveEvent(val event: ApiEvent, val streamId: String)

object LiveEvents {
    /**
     * The Events to show in the strip: the Event's webcast is on and it has a Stream that is live, not hidden and plays in the app.
     * By date. Next up stays launches only, and an Event never takes the spotlight.
     */
    fun of(events: List<ApiEvent>): List<LiveEvent> = events
        .filter { it.webcastLive }
        .mapNotNull { e -> e.streams.firstOrNull { it.live && !it.hidden && it.playbackKind == "youtube" }?.let { LiveEvent(e, it.id) } }
        .sortedWith(compareBy<LiveEvent, java.time.Instant?>(nullsLast()) { it.event.date }.thenBy { it.event.name }.thenBy { it.event.id })
}
