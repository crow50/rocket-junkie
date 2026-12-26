// Publishing the changes a poll found (issue #17). Best effort: a message that cannot be sent is
// counted and logged, never retried by the poller and never allowed to fail a tick. The phone also
// catches up when it next reads the list (docs/push.md).

import { CHANGE_KINDS, EVENT_CHANGE_KINDS, type ChangeKind, type EventChangeKind } from "./changes";
import type { SendResult } from "./fcm";
import { eventUpdateMessage, launchUpdateMessage, type EventPushChange, type PushChange } from "./message";

export interface PublishReport {
  sent: number;
  failed: number;
  /** Whether each change, in the order given, was sent. Lets the poller count what kind each one was. */
  results?: boolean[];
}

/** What the poller calls with the changes of one tick, after its writes are done. */
export type Publish = (changes: PushChange[]) => Promise<PublishReport>;

/**
 * One change per Launch: when a tick finds several (the same Launch in an incremental poll and in a
 * lookup), they are one message with every kind and the latest values, so a phone is told once.
 */
export function mergeChanges(changes: PushChange[]): PushChange[] {
  const byLaunch = new Map<number, PushChange>();
  for (const change of changes) {
    const earlier = byLaunch.get(change.launch.id);
    if (!earlier) {
      byLaunch.set(change.launch.id, { ...change, kinds: [...change.kinds] });
      continue;
    }
    const kinds = new Set<ChangeKind>([...earlier.kinds, ...change.kinds]);
    byLaunch.set(change.launch.id, { ...change, kinds: CHANGE_KINDS.filter((k) => kinds.has(k)) });
  }
  return [...byLaunch.values()];
}

/**
 * Most messages sent in one tick. Each is a subrequest, and a Worker invocation has few on the Free
 * plan, which polling also needs. A burst past this (the first poll after a long gap) sends the first
 * ones and counts the rest as failed; those phones catch up from the list.
 */
export const MAX_MESSAGES_PER_TICK = 20;

/** What sends one FCM request body: the [FcmClient], or a fake. */
export interface MessageSender {
  send(body: unknown): Promise<SendResult>;
}

/** A publisher that sends each change as one FCM message to its topics. */
export function fcmPublisher(
  client: MessageSender,
  topicPrefix = "",
  log: (event: string, data: Record<string, unknown>) => void = (event, data) => console.log(JSON.stringify({ event, ...data })),
): Publish {
  return async (changes) => {
    let sent = 0;
    let failed = 0;
    const results: boolean[] = changes.map(() => false);
    for (const [i, change] of changes.slice(0, MAX_MESSAGES_PER_TICK).entries()) {
      const result = await client.send(launchUpdateMessage(change, topicPrefix));
      if (result.ok) {
        sent++;
        results[i] = true;
      } else {
        failed++;
        // The status only: it says why (403 permission, 404 project, 400 message) without any secret or topic.
        log("push-send-failed", { status: result.status });
      }
    }
    const dropped = Math.max(0, changes.length - MAX_MESSAGES_PER_TICK);
    if (dropped > 0) {
      failed += dropped;
      log("push-capped", { dropped });
    }
    return { sent, failed, results };
  };
}

/** What the poller calls with the Event changes of one tick (#116). */
export type PublishEvents = (changes: EventPushChange[]) => Promise<PublishReport>;

/** The publisher the poller reads the Event half from: `publish.events`. Push is off for both or neither. */
export type Publisher = Publish & { events?: PublishEvents };

/** One change per Event, with every kind and the latest values, as [mergeChanges] does for Launches. */
export function mergeEventChanges(changes: EventPushChange[]): EventPushChange[] {
  const byEvent = new Map<number, EventPushChange>();
  for (const change of changes) {
    const earlier = byEvent.get(change.event.id);
    if (!earlier) {
      byEvent.set(change.event.id, { ...change, kinds: [...change.kinds] });
      continue;
    }
    const kinds = new Set<EventChangeKind>([...earlier.kinds, ...change.kinds]);
    byEvent.set(change.event.id, { ...change, kinds: EVENT_CHANGE_KINDS.filter((k) => kinds.has(k)) });
  }
  return [...byEvent.values()];
}

/** Most Event messages in one tick, on top of the Launch ones: Events change rarely, and each message is a subrequest. */
export const MAX_EVENT_MESSAGES_PER_TICK = 10;

/** Sends each Event change as one FCM message to the `events` topic. Best effort, like the Launch publisher. */
export function fcmEventPublisher(
  client: MessageSender,
  topicPrefix = "",
  log: (event: string, data: Record<string, unknown>) => void = (event, data) => console.log(JSON.stringify({ event, ...data })),
): PublishEvents {
  return async (changes) => {
    let sent = 0;
    let failed = 0;
    const results: boolean[] = changes.map(() => false);
    for (const [i, change] of changes.slice(0, MAX_EVENT_MESSAGES_PER_TICK).entries()) {
      const result = await client.send(eventUpdateMessage(change, topicPrefix));
      if (result.ok) {
        sent++;
        results[i] = true;
      } else {
        failed++;
        log("push-send-failed", { status: result.status, kind: "event" });
      }
    }
    const dropped = Math.max(0, changes.length - MAX_EVENT_MESSAGES_PER_TICK);
    if (dropped > 0) {
      failed += dropped;
      log("push-capped", { dropped, kind: "event" });
    }
    return { sent, failed, results };
  };
}
