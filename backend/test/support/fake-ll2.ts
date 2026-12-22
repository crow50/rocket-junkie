// A fake Launch Library 2 for the Stream tests (#7): it serves whatever launch objects a test says
// LL2 currently holds, records every request and makes no live calls. Everything built here is
// SYNTHETIC, from the synthetic `upcoming-normal.json` Launch 1. No LL2 response was captured.
import { env, exports } from "cloudflare:workers";
import { runTick } from "../../src/ll2/poller";
import type { Publish } from "../../src/push/publisher";
import { parseSettings } from "../../src/ll2/settings";
import upcoming from "../fixtures/ll2/synthetic/upcoming-normal.json";

export const db = env.DB;
export const MIN = 60_000;
export const HOUR = 60 * MIN;
export const T0 = Date.parse("2026-12-10T12:00:00Z");
export const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;
export const iso = (ms: number) => new Date(ms).toISOString().replace(".000Z", "Z");

export interface LaunchOptions {
  /** The LL2 launch number, U(n). */
  n?: number;
  precision?: string;
  webcastLive?: boolean;
  /** An LL2 status id and name; "Go for Launch" unless given. */
  status?: keyof typeof STATUSES;
  /** The LL2 `rocket` object this launch has, as a `detailed` lookup returns it. */
  rocket?: Record<string, unknown>;
  /** Its `vid_urls`, which only a `detailed` lookup returns. */
  streams?: FakeStream[];
}

/** One `vid_urls` entry. `live` is LL2's per-stream flag. */
export interface FakeStream {
  url: string;
  live: boolean;
  title?: string;
}

const STATUSES = {
  go: { id: 1, name: "Go for Launch", abbrev: "Go", description: "Go for Launch." },
  success: { id: 3, name: "Launch Successful", abbrev: "Success", description: "Launch Successful." },
};

/** A synthetic LL2 launch object with an instantaneous window at `net`. */
export function launch(net: number, opts: LaunchOptions = {}): Record<string, unknown> {
  const id = U(opts.n ?? 1);
  return {
    ...structuredClone(upcoming.results[0]),
    id,
    url: `https://ll.thespacedevs.com/2.3.0/launches/${id}/`,
    net: iso(net),
    window_start: iso(net),
    window_end: iso(net),
    net_precision: { id: 1, name: opts.precision ?? "Minute", abbrev: "", description: "" },
    webcast_live: opts.webcastLive ?? false,
    status: STATUSES[opts.status ?? "go"],
    ...(opts.rocket ? { rocket: structuredClone(opts.rocket) } : {}),
    ...(opts.streams
      ? { vid_urls: opts.streams.map((s) => ({ url: s.url, title: s.title ?? "Webcast", publisher: "Someone", priority: 1, type: { id: 1, name: "Official Webcast" }, live: s.live })) }
      : {}),
  };
}

export interface Call {
  at: number;
  kind: "incremental" | "sweep" | "lookup";
}

export interface Lookup {
  at: number;
  /** The LL2 launch number looked up. */
  n: number;
  mode: string | null;
}

/**
 * The fake's upcoming feed and lookups by id serve `launches`, which a test replaces as LL2's
 * records change. `tickAt` runs one poller tick; `runTo` runs one a minute, as the cron does.
 */
export function fakeLl2(settingsEnv: Record<string, string> = {}) {
  let clock = T0;
  let launches: Record<string, unknown>[] = [];
  let byIdOnly: Record<string, unknown>[] = [];
  const lookups: Lookup[] = [];
  const calls: Call[] = [];
  let answer: ((n: number) => Response | undefined) | undefined;
  let publish: Publish | undefined;
  const page = (results: unknown[]) => Response.json({ count: results.length, next: null, previous: null, results });
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname === "/2.3.0/launches/upcoming/") {
      calls.push({ at: clock, kind: url.searchParams.has("last_updated__gte") ? "incremental" : "sweep" });
      return page(launches);
    }
    calls.push({ at: clock, kind: "lookup" });
    const id = url.pathname.match(/^\/2\.3\.0\/launches\/([^/]+)\/$/)?.[1];
    const n = Number(id?.slice(-12));
    lookups.push({ at: clock, n, mode: url.searchParams.get("mode") });
    const answered = answer?.(n);
    if (answered) return answered;
    const found = [...byIdOnly, ...launches].find((l) => l.id === id);
    // LL2 says which level of detail it answered with.
    return found
      ? Response.json({ ...found, response_mode: url.searchParams.get("mode") })
      : Response.json({ detail: "Not found" }, { status: 404 });
  }) as typeof fetch;
  const settings = parseSettings({
    APP_NAME: "RocketJunkie",
    VERSION: "test",
    CONTACT_URL: "https://example.org/contact",
    LL2_API_KEY: "test-key",
    ...settingsEnv,
  });
  const tickAt = async (at: number) => {
    clock = at;
    return runTick({ db, settings, fetch: fetchFake, now: () => clock, log: () => {}, publish });
  };
  return {
    lookups,
    calls,
    show(...shown: Record<string, unknown>[]) {
      launches = shown;
    },
    /** Records LL2 still serves by id but no longer lists in its upcoming feed. */
    showById(...shown: Record<string, unknown>[]) {
      byIdOnly = shown;
    },
    /** What a tick sends its push changes to; without one, nothing is sent. */
    publishTo(to: Publish | undefined) {
      publish = to;
    },
    /** Answer lookups by id with these instead; return undefined to serve the record. */
    answerLookups(with_?: (n: number) => Response | undefined) {
      answer = with_;
    },
    get now() {
      return clock;
    },
    tickAt,
    /** Tick every minute after the last tick, up to and including `until`. */
    async runTo(until: number) {
      while (clock < until) await tickAt(clock + MIN);
    },
  };
}

/** Empty every table, children first, and restart ids. Storage is shared by the tests in a file. */
export async function resetDb() {
  const { results } = await db
    .prepare("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE '\\_cf\\_%' ESCAPE '\\' AND name NOT IN ('d1_migrations', 'schema_info', 'read_state')")
    .all<{ name: string }>();
  // Deferred foreign keys, so the order of the deletes does not matter.
  await db.batch([
    db.prepare("PRAGMA defer_foreign_keys = true"),
    ...results.map((r) => db.prepare(`DELETE FROM ${r.name}`)),
    db.prepare("DELETE FROM sqlite_sequence"),
    // The one row stays (the read API needs it); what it says about the data goes with the data.
    db.prepare("UPDATE read_state SET data_as_of = NULL WHERE id = 1"),
  ]);
}

// Each request gets its own client IP (RFC 5737 range) so the per-client rate limit never trips.
let client = 0;
/** The body of a read API response, through the Worker's fetch handler. */
export async function read<T = Record<string, any>>(path: string): Promise<T> {
  client++;
  const res = await exports.default.fetch(`https://example.com${path}`, {
    headers: { "CF-Connecting-IP": `198.51.100.${client % 250}` },
  });
  if (res.status !== 200) throw new Error(`${path} answered ${res.status}`);
  return (await res.json()) as T;
}
