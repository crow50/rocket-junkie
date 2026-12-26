package app.rocketjunkie.events

/**
 * The key an Event is followed under (#116): the same text as its page key, `event:<id>`. A Launch is followed under its
 * Launch Library 2 id, a UUID, so the two can never meet and the Follows already kept need no change.
 */
fun eventFollowKey(eventId: String) = eventPageKey(eventId)

fun isEventFollowKey(key: String) = isEventPageKey(key)

/** The ids of the followed Events in [followed], a mix of Launch ids and follow keys. */
fun followedEventIds(followed: Set<String>): Set<String> =
    followed.filter(::isEventFollowKey).mapTo(HashSet()) { it.removePrefix("event:") }
