// Whether and how the Worker pushes (issue #17), from its environment: the FCM_SERVICE_ACCOUNT secret
// and the PUSH_TOPIC_PREFIX var. Without the secret there is no push and nothing to configure.

import { FcmClient, PushConfigError } from "./fcm";
import { isTopicSafe } from "./message";
import { fcmEventPublisher, fcmPublisher, type Publisher } from "./publisher";

type Env = Record<string, unknown>;

/**
 * The publisher the poller sends its changes through, or undefined when push is off. Push is off
 * without the secret; an unusable secret or prefix also turns it off, logged once per call by name and
 * reason only (never the key), so a mistake there can never stop polling.
 */
export function pushPublisher(
  env: Env,
  fetchFn: typeof fetch,
  now: () => number,
  log: (event: string, data: Record<string, unknown>) => void = (event, data) => console.log(JSON.stringify({ event, ...data })),
): Publisher | undefined {
  const secret = typeof env.FCM_SERVICE_ACCOUNT === "string" ? env.FCM_SERVICE_ACCOUNT.trim() : "";
  if (!secret) return undefined;
  try {
    const prefix = typeof env.PUSH_TOPIC_PREFIX === "string" ? env.PUSH_TOPIC_PREFIX.trim() : "";
    // A topic name allows letters, digits and - _ . ~ %
    if (!isTopicSafe(prefix)) throw new PushConfigError("PUSH_TOPIC_PREFIX has characters a topic name cannot");
    // One client for both, so one access token serves the Launch and the Event messages of a tick.
    const client = new FcmClient({ serviceAccount: secret, fetch: fetchFn, now });
    return Object.assign(fcmPublisher(client, prefix), { events: fcmEventPublisher(client, prefix) });
  } catch (e) {
    if (!(e instanceof PushConfigError)) throw e;
    log("push-disabled", { reason: e.message });
    return undefined;
  }
}
