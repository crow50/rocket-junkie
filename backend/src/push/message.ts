// Topics and the message a phone receives (issue #17, docs/push.md). The phone parses this in
// LaunchUpdate.fromDataMessage (Android); both are tested against test/fixtures/push/launch-update.json.

import type { ChangeKind, EventChangeKind } from "./changes";

/** A Launch that changed: the values the phone needs, and where the Launch is. */
export interface PushChange {
  launch: {
    /** Our own Launch id (ADR-0003): what the read API calls `id`. */
    id: number;
    name: string;
    status: string | null;
    targetTime: string | null;
    targetTimePrecision: string | null;
    /** LL2's id for the agency, for the per-agency topic. */
    agencySourceId: string | null;
  };
  /** LL2's id for the Pad, for the per-Pad topic. */
  padSourceId: string | null;
  kinds: ChangeKind[];
}

/** FCM allows letters, digits and - _ . ~ % in a topic name. Anything else becomes _. */
const topicPart = (v: string) => v.replace(/[^a-zA-Z0-9\-_.~%]/g, "_");

/** Whether [v] needs no change to be part of a topic name (an empty one does not need any). */
export const isTopicSafe = (v: string) => topicPart(v) === v;

/**
 * The topics a Launch is published to: `all`, `pad-<LL2 Pad id>` and `agency-<LL2 agency id>`. A phone
 * subscribes to `all` for now; the others are for choosing a Pad or an agency later. [prefix] keeps a
 * test deploy's topics apart from the real ones.
 */
export function topicsFor(change: PushChange, prefix = ""): string[] {
  const topics = ["all"];
  if (change.padSourceId) topics.push(`pad-${topicPart(change.padSourceId)}`);
  if (change.launch.agencySourceId) topics.push(`agency-${topicPart(change.launch.agencySourceId)}`);
  return topics.map((t) => prefix + t);
}

/**
 * The FCM HTTP v1 request body for [change]. Data only, so the app decides what to show. One message
 * to a condition naming every topic, so a phone subscribed to several still gets it once. It carries the
 * Launch's current values, not the old ones: the phone remembers what it last saw and tells the two
 * apart. A message about a Launch replaces an earlier one still waiting for an offline phone.
 */
export function launchUpdateMessage(change: PushChange, prefix = ""): unknown {
  const { launch } = change;
  return {
    message: {
      condition: topicsFor(change, prefix)
        .map((t) => `'${t}' in topics`)
        .join(" || "),
      data: {
        type: "launch-update",
        launchId: String(launch.id),
        name: launch.name,
        status: launch.status ?? "",
        targetTime: launch.targetTime ?? "",
        targetTimePrecision: launch.targetTimePrecision ?? "",
        change: change.kinds.join(","),
      },
      android: {
        priority: "high",
        ttl: "3600s",
        collapse_key: `launch-${launch.id}`,
      },
    },
  };
}

/** The one topic Event messages go to (#116): every phone subscribes, and the phone decides from its Follows. */
export const EVENTS_TOPIC = "events";

/** An Event that changed: the values the phone needs. */
export interface EventPushChange {
  event: {
    /** Our own Event id: what the read API calls `id`. */
    id: number;
    name: string;
    /** LL2's type name, as given, for the phone's wording ("Spacewalk starts in 10 minutes"). */
    typeName: string | null;
    date: string | null;
    datePrecision: string | null;
  };
  kinds: EventChangeKind[];
}

/**
 * The FCM HTTP v1 request body for [change]: data only, the Event's current values, one topic (`events`, with [prefix]).
 * A message about an Event replaces an earlier one still waiting for an offline phone.
 */
export function eventUpdateMessage(change: EventPushChange, prefix = ""): unknown {
  const { event } = change;
  return {
    message: {
      condition: `'${prefix}${EVENTS_TOPIC}' in topics`,
      data: {
        type: "event-update",
        eventId: String(event.id),
        name: event.name,
        eventType: event.typeName ?? "",
        date: event.date ?? "",
        datePrecision: event.datePrecision ?? "",
        change: change.kinds.join(","),
      },
      android: {
        priority: "high",
        ttl: "3600s",
        collapse_key: `event-${event.id}`,
      },
    },
  };
}
