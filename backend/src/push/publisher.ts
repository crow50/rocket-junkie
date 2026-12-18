// Publishing the changes a poll found (issue #17). Best effort: a message that cannot be sent is
// counted and logged, never retried by the poller and never allowed to fail a tick. The phone also
// catches up when it next reads the list (docs/push.md).

import { FcmClient } from "./fcm";
import { launchUpdateMessage, type PushChange } from "./message";
import type { ChangeKind } from "./changes";

export interface PublishReport {
  sent: number;
  failed: number;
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
    byLaunch.set(change.launch.id, { ...change, kinds: ORDER.filter((k) => kinds.has(k)) });
  }
  return [...byLaunch.values()];
}
const ORDER: ChangeKind[] = ["target-time", "status", "scrub", "stream-live"];

/** A publisher that sends each change as one FCM message to its topics. */
export function fcmPublisher(client: FcmClient, topicPrefix = ""): Publish {
  return async (changes) => {
    let sent = 0;
    let failed = 0;
    for (const change of changes) {
      const result = await client.send(launchUpdateMessage(change, topicPrefix));
      if (result.ok) sent++;
      else failed++;
    }
    return { sent, failed };
  };
}
