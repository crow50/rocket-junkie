package app.rocketjunkie.events

import app.rocketjunkie.alerts.SubjectKey

/**
 * The key an Event is followed under (#116): the same text as its page key, `event:<id>`. A Launch is followed under its
 * Launch Library 2 id, a UUID, so the two can never meet and the Follows already kept need no change.
 */
fun eventFollowKey(eventId: String) = SubjectKey.Event(eventId).wireKey

fun isEventFollowKey(key: String) = SubjectKey.parse(key) is SubjectKey.Event

/** The ids of the followed Events in [followed], a mix of Launch ids and follow keys. */
fun followedEventIds(followed: Set<String>): Set<String> =
    followed.mapNotNullTo(HashSet()) { (SubjectKey.parse(it) as? SubjectKey.Event)?.id }
