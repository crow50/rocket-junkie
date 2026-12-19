// Counts of what the Worker did, written to Workers Analytics Engine (docs/metrics.md): Launch Library 2
// calls, push messages and errors. It follows the repository's provenance standard, W3C PROV-DM, in the
// way the standard allows for a metric: a data point is one counted occurrence of an Activity, and the
// stored records (D1's call log and prov_* tables) stay the source of truth. Nothing here is a second
// store of facts, and no PROV document is built or serialised.
//
//   index1   prov:type of the Activity (the sampling key, so one kind is never sampled out by another)
//   blob1    the Agent it wasAssociatedWith: `rocket-junkie-backend@<deploy version>`
//   blob2    what the Activity `used`: a kind from a fixed list, never a path, id, topic or URL
//   blob3    the outcome: an HTTP status, `network`, a push result, or an error's class name
//   double1  how many times it happened (the sum is the count)
//
// Same policy as the logs (docs/security.md): never an IP, user agent, query string, path, body or
// message, and nothing a client sent. Recording never throws and never waits: a counter must not be able
// to fail a request or a poll.

/** The Activity kinds, as `prov:type` values in the `rj:` namespace. A new kind is added here and in docs/metrics.md. */
export const ACTIVITY = {
  /** One request to Launch Library 2. `used` is the call kind (incremental, sweep, lookup); outcome is the status. */
  ll2Call: "rj:Ll2Call",
  /** Push messages to phones. `used` is `launch-change`; outcome is `sent` or `failed`; the count is how many. */
  pushSend: "rj:PushSend",
  /** An error the Worker did not expect. `used` is the route pattern, or `scheduled`; outcome is the error's class. */
  error: "rj:Error",
} as const;
export type ActivityType = (typeof ACTIVITY)[keyof typeof ACTIVITY];

export interface MetricPoint {
  activity: ActivityType;
  used: string;
  outcome: string;
  /** Occurrences this point stands for. Defaults to 1; a count of 0 or less records nothing. */
  count?: number;
}

/** Where the Worker counts what it did. */
export interface Metrics {
  record(point: MetricPoint): void;
}

/** Counts nothing. For tests, and for a Worker deployed without the binding. */
export const noMetrics: Metrics = { record() {} };

/** Analytics Engine caps an index at 96 bytes and the SQL API reads blobs as text; keep every label short. */
const MAX_LABEL = 64;
const label = (value: string) => value.slice(0, MAX_LABEL);

/**
 * The Agent for this deploy. `VERSION` is the commit the Worker was deployed from (`dev` locally), so a
 * count can be traced to the code that made it.
 */
export function agentFor(env: { VERSION?: string }): string {
  return `rocket-junkie-backend@${env.VERSION || "dev"}`;
}

/**
 * Metrics written to the `METRICS` Analytics Engine binding. Without the binding (a deploy that has not
 * added it, or a test env that lacks it) nothing is counted and nothing fails.
 */
export function metricsFor(env: { METRICS?: AnalyticsEngineDataset; VERSION?: string }): Metrics {
  let dataset: AnalyticsEngineDataset | undefined;
  let agent: string;
  try {
    dataset = env.METRICS;
    agent = agentFor(env);
  } catch {
    // An env that cannot be read turns counting off, as it does for error reports (src/telemetry.ts).
    return noMetrics;
  }
  if (!dataset || typeof dataset.writeDataPoint !== "function") return noMetrics;
  return {
    record({ activity, used, outcome, count = 1 }) {
      if (!(count > 0)) return;
      try {
        // Not awaited: writeDataPoint returns at once and Cloudflare writes it after the response.
        dataset.writeDataPoint({ indexes: [activity], blobs: [agent, label(used), label(outcome)], doubles: [count] });
      } catch {
        // Counting is best effort.
      }
    },
  };
}

/** The class name of whatever was thrown, which is all the logs and error reports keep of it too. */
export function errorClass(error: unknown): string {
  return error instanceof Error && error.name ? error.name : "unknown";
}
