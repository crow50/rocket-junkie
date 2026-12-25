// HTTP access to Launch Library 2. Every call is checked against the call budget and recorded in
// the call log before it is made, so the budget counts failures too. The API key is never logged.

import { ACTIVITY, noMetrics, type Metrics } from "../metrics";
import type { CallBudget, CallKind } from "./schedule";
import { requestHeaders, type Settings } from "./settings";
import { recordCall } from "./state";

/** LL2 throttled us or failed (429, 5xx, network error or an unreadable body): back off. */
export class Ll2UnavailableError extends Error {
  override name = "Ll2UnavailableError";
  constructor(
    readonly status: number | null,
    readonly retryAfterMs: number | null,
    message: string,
  ) {
    super(message);
  }
}
/** Any other non-success answer, such as a 400 for a bad filter. */
export class Ll2RequestError extends Error {
  override name = "Ll2RequestError";
  constructor(
    readonly status: number,
    message = `LL2 answered ${status}`,
  ) {
    super(message);
  }
}
/** The budget has no room for this call; nothing was sent. */
export class BudgetExhaustedError extends Error {
  override name = "BudgetExhaustedError";
}

export function parseRetryAfter(value: string | null, now: number): number | null {
  if (!value) return null;
  const trimmed = value.trim();
  if (/^\d+$/.test(trimmed)) return Number(trimmed) * 1000;
  const at = Date.parse(trimmed);
  return Number.isNaN(at) ? null : Math.max(0, at - now);
}

export interface Ll2ClientDeps {
  db: D1Database;
  settings: Settings;
  fetch: typeof fetch;
  now: () => number;
  budget: CallBudget;
  /** Counts each call made (src/metrics.ts). Without one, nothing is counted. */
  metrics?: Metrics;
}

export class Ll2Client {
  constructor(private readonly deps: Ll2ClientDeps) {}

  #root(): string {
    return `${this.deps.settings.baseUrl}/${this.deps.settings.apiVersion}`;
  }

  #upcoming(windowEnd: string, extra: Record<string, string> = {}): string {
    const u = new URL(`${this.#root()}/launches/upcoming/`);
    u.searchParams.set("mode", this.deps.settings.detailLevel);
    u.searchParams.set("limit", "100");
    u.searchParams.set("ordering", "net");
    u.searchParams.set("net__lte", windowEnd);
    for (const [k, v] of Object.entries(extra)) u.searchParams.set(k, v);
    return u.toString();
  }

  /** Launches changed since the cursor, restricted to the window, at the configured detail level. */
  incrementalUrl(cursor: string, windowEnd: string): string {
    return this.#upcoming(windowEnd, { last_updated__gte: cursor });
  }
  /** The whole window, first page. */
  sweepUrl(windowEnd: string): string {
    return this.#upcoming(windowEnd);
  }
  /** One Launch by id; the detail level can be raised per request (for example streams, #7). */
  lookupUrl(ll2Id: string, detailLevel: string = this.deps.settings.detailLevel): string {
    const u = new URL(`${this.#root()}/launches/${encodeURIComponent(ll2Id)}/`);
    u.searchParams.set("mode", detailLevel);
    return u.toString();
  }

  /** The Events feed (#28): `upcoming` (ahead, to the window's end) or `previous` (most recent first), at a detail level. */
  eventsUrl(which: "upcoming" | "previous", detailLevel: string, windowEnd: string): string {
    const u = new URL(`${this.#root()}/events/${which}/`);
    u.searchParams.set("mode", detailLevel);
    u.searchParams.set("limit", which === "upcoming" ? "100" : "40");
    if (which === "upcoming") {
      u.searchParams.set("ordering", "date");
      u.searchParams.set("date__lte", windowEnd);
    } else {
      u.searchParams.set("ordering", "-date");
    }
    return u.toString();
  }

  /** Only follow pagination links on the configured host and API version. */
  isTrustedUrl(url: string): boolean {
    try {
      const u = new URL(url);
      return u.origin === this.deps.settings.baseUrl && u.pathname.startsWith(`/${this.deps.settings.apiVersion}/`);
    } catch {
      return false;
    }
  }

  /** GET a URL. Returns status and parsed body for 2xx and 404; throws otherwise. */
  async get(url: string, kind: CallKind): Promise<{ status: number; body: unknown; receivedAt: number }> {
    const { db, budget, now } = this.deps;
    const at = now();
    if (!budget.canSpend(kind, at)) throw new BudgetExhaustedError(`No budget for a ${kind} call`);
    budget.record(kind, at);
    let response: Response;
    try {
      response = await this.deps.fetch(url, { headers: requestHeaders(this.deps.settings) });
    } catch (e) {
      await recordCall(db, kind, at, null);
      (this.deps.metrics ?? noMetrics).record({ activity: ACTIVITY.ll2Call, used: kind, outcome: "network" });
      throw new Ll2UnavailableError(null, null, `LL2 request failed: ${(e as Error).message}`);
    }
    await recordCall(db, kind, at, response.status);
    (this.deps.metrics ?? noMetrics).record({ activity: ACTIVITY.ll2Call, used: kind, outcome: String(response.status) });
    const receivedAt = now();
    if (response.status === 429 || response.status >= 500) {
      throw new Ll2UnavailableError(
        response.status,
        parseRetryAfter(response.headers.get("Retry-After"), receivedAt),
        `LL2 answered ${response.status}`,
      );
    }
    if (!response.ok && response.status !== 404) throw new Ll2RequestError(response.status);
    let body: unknown;
    try {
      body = await response.json();
    } catch {
      if (response.status === 404) return { status: 404, body: null, receivedAt };
      throw new Ll2UnavailableError(response.status, null, "LL2 answered with a body that is not JSON");
    }
    return { status: response.status, body, receivedAt };
  }
}
