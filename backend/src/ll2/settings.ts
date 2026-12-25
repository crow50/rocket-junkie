// Settings for polling Launch Library 2 (issue #4, ADR-0005). Everything is read from the Worker's
// environment: vars in wrangler.jsonc and the LL2_API_KEY secret. Nothing here is hardcoded per
// deployment; the code only supplies defaults for tunables.

import { DEFAULT_RANKING, type StreamRanking } from "../streams";

export class SettingsError extends Error {
  override name = "SettingsError";
}

/** Hosts the poller may call. lldev serves stale data and is not for production (Space Devs FAQ). */
export const ALLOWED_HOSTS = ["ll.thespacedevs.com"] as const;
export const DETAIL_LEVELS = ["list", "normal", "detailed"] as const;
export type DetailLevel = (typeof DETAIL_LEVELS)[number];

/** A secret that never shows up when logged or serialized. */
export class Secret {
  readonly #value: string;
  constructor(value: string) {
    this.#value = value;
  }
  reveal(): string {
    return this.#value;
  }
  toString(): string {
    return "[redacted]";
  }
  toJSON(): string {
    return "[redacted]";
  }
}

export interface Settings {
  baseUrl: string;
  /** Pinned so an upstream default can never change our payloads. */
  apiVersion: string;
  /** Named explicitly in every poll request. */
  detailLevel: DetailLevel;
  windowDays: number;
  /** Sliding 60-minute budget of our own calls. An API key does not raise it; the owner does. */
  callsPerHour: number;
  hotIntervalMinutes: number;
  idleIntervalMinutes: number;
  sweepIntervalMinutes: number;
  /** How long before an hour-or-better target time polling turns hot. */
  hotLeadMinutes: number;
  /** Subtracted from the last successful incremental poll's start to form the cursor. */
  cursorOverlapMinutes: number;
  /** Scrub inference (#6), L: a try is under way from this long before its target time. */
  scrubLeadMinutes: number;
  /** Scrub inference (#6), M: a move is a scrub only if it lands this far beyond the window end. */
  scrubMarginMinutes: number;
  /** #47: a Launch that has flown or been scrubbed stays in the list this long after its Target time. */
  recentHorizonHours: number;
  /** Events (#28): fetched from LL2 about this often when idle, and this often while one is under way or near. */
  eventsPolling: boolean;
  eventsIdleIntervalMinutes: number;
  eventsHotIntervalMinutes: number;
  /** An Event with an hour-or-better date is hot from this long before it until this long after. */
  eventsHotLeadMinutes: number;
  /** How long after it ends an Event stays in the list (the read API's own copy of this setting). */
  eventsRecentHours: number;
  /** Streams (#7): how long before liftoff each of the two milestone lookups is made. */
  streamEarlyLookupMinutes: number;
  streamLateLookupMinutes: number;
  /** The LL2 types of a Launch's `info_urls` entries that become References (#10). */
  referenceLinkTypes: string[];
  /** Social media and video hosts, never made References; subdomains included. */
  socialHosts: string[];
  appName: string;
  appVersion: string;
  contactUrl: string;
  apiKey: Secret | null;
}

type Env = Record<string, unknown>;

function text(env: Env, key: string, fallback?: string): string {
  const raw = env[key];
  const value = typeof raw === "string" ? raw.trim() : "";
  if (value) return value;
  if (fallback !== undefined) return fallback;
  throw new SettingsError(`${key} must be set`);
}

/** A comma-separated setting. */
function list(env: Env, key: string, fallback: string): string[] {
  return text(env, key, fallback)
    .split(",")
    .map((v) => v.trim())
    .filter(Boolean);
}

/** Video hosts are here too: a video is a Stream (#7), not a Reference. */
const DEFAULT_SOCIAL_HOSTS =
  "x.com,twitter.com,facebook.com,instagram.com,threads.net,tiktok.com,linkedin.com,reddit.com,bsky.app,mastodon.social,t.me,youtube.com,youtu.be";

function positive(env: Env, key: string, fallback: number): number {
  const raw = env[key];
  if (raw === undefined || raw === "") return fallback;
  const n = Number(raw);
  if (!Number.isFinite(n) || n <= 0) throw new SettingsError(`${key} must be a positive number, got ${String(raw)}`);
  return n;
}

function wholeNumber(env: Env, key: string, fallback: number): number {
  const n = positive(env, key, fallback);
  if (!Number.isInteger(n)) throw new SettingsError(`${key} must be a whole number of at least 1`);
  return n;
}

function baseUrl(env: Env): string {
  const value = text(env, "LL2_BASE_URL", "https://ll.thespacedevs.com");
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    throw new SettingsError(`LL2_BASE_URL is not a URL: ${value}`);
  }
  if (url.hostname.startsWith("lldev.")) {
    throw new SettingsError("LL2_BASE_URL must not use lldev: it serves stale data and is not for production");
  }
  if (url.protocol !== "https:" || !(ALLOWED_HOSTS as readonly string[]).includes(url.hostname)) {
    throw new SettingsError(`LL2_BASE_URL must be https on one of ${ALLOWED_HOSTS.join(", ")}`);
  }
  return url.origin;
}

/** How long after it ends an Event stays in the list (#28), in hours. Default 24 (a day). */
export function parseEventRecentHours(env: Env): number {
  return wholeNumber(env, "EVENTS_RECENT_HOURS", 24);
}

/** How long after its Target time a flown or scrubbed Launch stays in the list (#47), in hours. Default 48. */
export function parseRecentHorizonHours(env: Env): number {
  return wholeNumber(env, "LL2_RECENT_HORIZON_HOURS", 48);
}

export function parseSettings(env: Env): Settings {
  const detailLevel = text(env, "LL2_DETAIL_LEVEL", "normal");
  if (!(DETAIL_LEVELS as readonly string[]).includes(detailLevel)) {
    throw new SettingsError(`LL2_DETAIL_LEVEL must be one of ${DETAIL_LEVELS.join(", ")}`);
  }
  const apiVersion = text(env, "LL2_API_VERSION", "2.3.0");
  if (!/^\d+\.\d+\.\d+$/.test(apiVersion)) throw new SettingsError(`LL2_API_VERSION must look like 2.3.0`);
  const key = typeof env.LL2_API_KEY === "string" ? env.LL2_API_KEY.trim() : "";
  return {
    baseUrl: baseUrl(env),
    recentHorizonHours: parseRecentHorizonHours(env),
    // Off unless a deploy turns it on (wrangler.jsonc does): the Launch poller's own tests count every LL2 call.
    eventsPolling: text(env, "EVENTS_POLLING", "off").toLowerCase() === "on",
    eventsIdleIntervalMinutes: positive(env, "EVENTS_IDLE_INTERVAL_MINUTES", 60),
    eventsHotIntervalMinutes: positive(env, "EVENTS_HOT_INTERVAL_MINUTES", 5),
    eventsHotLeadMinutes: positive(env, "EVENTS_HOT_LEAD_MINUTES", 120),
    eventsRecentHours: parseEventRecentHours(env),
    apiVersion,
    detailLevel: detailLevel as DetailLevel,
    windowDays: positive(env, "LL2_WINDOW_DAYS", 90),
    callsPerHour: wholeNumber(env, "LL2_CALLS_PER_HOUR", 15),
    hotIntervalMinutes: positive(env, "LL2_HOT_INTERVAL_MINUTES", 5),
    idleIntervalMinutes: positive(env, "LL2_IDLE_INTERVAL_MINUTES", 60),
    sweepIntervalMinutes: positive(env, "LL2_SWEEP_INTERVAL_MINUTES", 360),
    hotLeadMinutes: positive(env, "LL2_HOT_LEAD_MINUTES", 120),
    cursorOverlapMinutes: positive(env, "LL2_CURSOR_OVERLAP_MINUTES", 5),
    scrubLeadMinutes: positive(env, "LL2_SCRUB_LEAD_MINUTES", 360),
    scrubMarginMinutes: positive(env, "LL2_SCRUB_MARGIN_MINUTES", 360),
    streamEarlyLookupMinutes: positive(env, "LL2_STREAM_EARLY_LOOKUP_MINUTES", 1440),
    streamLateLookupMinutes: positive(env, "LL2_STREAM_LATE_LOOKUP_MINUTES", 60),
    referenceLinkTypes: list(env, "LL2_REFERENCE_LINK_TYPES", "Official Page"),
    socialHosts: list(env, "REFERENCE_SOCIAL_HOSTS", DEFAULT_SOCIAL_HOSTS).map((h) => h.toLowerCase()),
    appName: text(env, "APP_NAME"),
    appVersion: text(env, "VERSION", "dev"),
    contactUrl: text(env, "CONTACT_URL"),
    apiKey: key ? new Secret(key) : null,
  };
}

/** Headers for every LL2 request: a User-Agent built from settings, and the API key if set. */
export function requestHeaders(s: Settings): Record<string, string> {
  const headers: Record<string, string> = {
    "User-Agent": `${s.appName}/${s.appVersion} (${s.contactUrl})`,
    Accept: "application/json",
  };
  if (s.apiKey) headers.Authorization = `Token ${s.apiKey.reveal()}`;
  return headers;
}

const PRIORITY_DIRECTIONS = ["higher-first", "lower-first"];

/**
 * How Streams are ranked (#7). Read by the read API, so kept apart from `parseSettings`: listing
 * Launches must not depend on what only the poller needs.
 */
export function parseStreamRanking(env: Env): StreamRanking {
  const priority = text(env, "LL2_STREAM_PRIORITY", "higher-first");
  if (!PRIORITY_DIRECTIONS.includes(priority)) {
    throw new SettingsError(`LL2_STREAM_PRIORITY must be one of ${PRIORITY_DIRECTIONS.join(", ")}`);
  }
  return {
    typeOrder: list(env, "LL2_STREAM_TYPE_ORDER", DEFAULT_RANKING.typeOrder.join(",")),
    lastTypes: list(env, "LL2_STREAM_LAST_TYPES", DEFAULT_RANKING.lastTypes.join(",")),
    lastPublishers: list(env, "LL2_STREAM_LAST_PUBLISHERS", DEFAULT_RANKING.lastPublishers.join(",")),
    higherPriorityFirst: priority === "higher-first",
  };
}
