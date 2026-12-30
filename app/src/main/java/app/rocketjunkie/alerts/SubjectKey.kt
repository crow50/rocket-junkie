package app.rocketjunkie.alerts

/**
 * Identifies either a Launch or an Event across follows, alerts, notifications, and page routing.
 *
 * A Launch's wire key is its Launch Library 2 id; an Event's is `event:<id>`, so the two namespaces
 * never collide in SharedPreferences, PendingIntents, or the page stack (#116).
 */
sealed interface SubjectKey {
    /** The underlying Launch or Event id (without any prefix). */
    val id: String

    /** The persisted/intent/stack key shared across follows, alerts, and routes. */
    val wireKey: String

    data class Launch(override val id: String) : SubjectKey {
        override val wireKey: String get() = id
    }

    data class Event(override val id: String) : SubjectKey {
        override val wireKey: String get() = "$EVENT_PREFIX$id"
    }

    companion object {
        const val EVENT_PREFIX = "event:"

        fun parse(wireKey: String): SubjectKey =
            if (wireKey.startsWith(EVENT_PREFIX)) Event(wireKey.removePrefix(EVENT_PREFIX)) else Launch(wireKey)
    }
}
