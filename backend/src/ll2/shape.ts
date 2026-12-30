// The parts of a Launch Library 2 launch object (2.3.0, `normal` level) that normalizers rely on.
// A launch object that fails this check is skipped and counted; the rest of the poll proceeds.

import type { AssertedInput } from "../domain";

/** The source name LL2 assertions are recorded under. */
export const SOURCE_NAME = "Launch Library 2";

/** The Provenance of something a response states. */
export function ll2Assertion(
  response: { origin: string; retrievedAt: string; requestUrl: string },
  /** The record's own URL; the request's stands in when it has none. */
  sourceUrl: string | null,
): AssertedInput {
  return {
    class: "Asserted",
    source: SOURCE_NAME,
    method: `ll2-${response.origin}`,
    retrievedAt: response.retrievedAt,
    sourceUrl: sourceUrl ?? response.requestUrl,
  };
}

export interface Ll2Named {
  id: string;
  name: string;
  abbrev: string | null;
}
export interface Ll2Pad {
  id: string;
  url: string | null;
  name: string;
  latitude: number | null;
  longitude: number | null;
}
export interface Ll2Launch {
  id: string;
  url: string | null;
  name: string;
  net: string | null;
  netPrecision: string | null;
  windowStart: string | null;
  windowEnd: string | null;
  status: Ll2Named;
  /** Whether LL2 says the launch's webcast is on; null if the response does not say. */
  webcastLive: boolean | null;
  rocketName: string | null;
  agency: { id: string; name: string } | null;
  mission: { name: string; description: string | null } | null;
  pad: Ll2Pad | null;
  /** The whole object as received, for normalizers of other concerns (Streams, References, images). */
  raw: Record<string, unknown>;
}

type Obj = Record<string, unknown>;
export const isObj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);
export const str = (v: unknown): string | null => (typeof v === "string" && v.trim() !== "" ? v : null);
export const id = (v: unknown): string | null =>
  typeof v === "number" && Number.isFinite(v) ? String(v) : str(v);
export const time = (v: unknown): string | null | undefined => {
  if (v === null || v === undefined) return null;
  return typeof v === "string" && !Number.isNaN(Date.parse(v)) ? v : undefined; // undefined = malformed
};

const ISO_DURATION = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?)?$/;

/** Whole seconds of an ISO 8601 duration in days and smaller (`P46DT22H16M26S`, `PT1H23M15S`); null for any other (#223). */
export function isoDurationSeconds(v: unknown): number | null {
  if (typeof v !== "string" || v === "P" || v.endsWith("T")) return null;
  const m = ISO_DURATION.exec(v);
  if (!m) return null;
  const [, d, h, min, s] = m;
  return Math.floor(Number(d ?? 0) * 86_400 + Number(h ?? 0) * 3_600 + Number(min ?? 0) * 60 + Number(s ?? 0));
}
const coord = (v: unknown): number | null | undefined => {
  if (v === null || v === undefined || v === "") return null;
  const n = typeof v === "number" ? v : typeof v === "string" ? Number(v) : NaN;
  return Number.isFinite(n) ? n : undefined;
};

function pad(v: unknown): Ll2Pad | null | undefined {
  if (v === null || v === undefined) return null;
  if (!isObj(v)) return undefined;
  const padId = id(v.id);
  const name = str(v.name);
  const latitude = coord(v.latitude);
  const longitude = coord(v.longitude);
  if (!padId || !name || latitude === undefined || longitude === undefined) return undefined;
  return { id: padId, url: str(v.url), name, latitude, longitude };
}

/** The launch object, or null if its shape is not one we can trust. */
export function validateLaunch(v: unknown): Ll2Launch | null {
  if (!isObj(v)) return null;
  const launchId = str(v.id);
  const name = str(v.name);
  if (!launchId || !name) return null;

  if (!isObj(v.status)) return null;
  const statusId = id(v.status.id);
  const statusName = str(v.status.name);
  if (!statusId || !statusName) return null;

  const net = time(v.net);
  const windowStart = time(v.window_start);
  const windowEnd = time(v.window_end);
  if (net === undefined || windowStart === undefined || windowEnd === undefined) return null;

  let netPrecision: string | null = null;
  if (v.net_precision !== null && v.net_precision !== undefined) {
    if (!isObj(v.net_precision)) return null;
    netPrecision = str(v.net_precision.name);
  }

  const launchPad = pad(v.pad);
  if (launchPad === undefined) return null;

  let rocketName: string | null = null;
  if (isObj(v.rocket) && isObj(v.rocket.configuration)) {
    rocketName = str(v.rocket.configuration.full_name) ?? str(v.rocket.configuration.name);
  }

  let agency: Ll2Launch["agency"] = null;
  const lsp = v.launch_service_provider;
  if (isObj(lsp) && id(lsp.id) && str(lsp.name)) agency = { id: id(lsp.id)!, name: str(lsp.name)! };

  let mission: Ll2Launch["mission"] = null;
  if (isObj(v.mission) && str(v.mission.name)) {
    mission = { name: str(v.mission.name)!, description: str(v.mission.description) };
  }

  return {
    id: launchId,
    url: str(v.url),
    name,
    net,
    netPrecision,
    windowStart,
    windowEnd,
    status: { id: statusId, name: statusName, abbrev: str(v.status.abbrev) },
    webcastLive: typeof v.webcast_live === "boolean" ? v.webcast_live : null,
    rocketName,
    agency,
    mission,
    pad: launchPad,
    raw: v,
  };
}

/** One entry of a `detailed` launch object's `vid_urls`. Its images are deliberately not read. */
export interface Ll2Stream {
  url: string;
  title: string | null;
  publisher: string | null;
  typeId: string | null;
  typeName: string | null;
  priority: number | null;
  language: string | null;
  live: boolean | null;
  startTime: string | null;
  endTime: string | null;
}

/** A URL a client may safely open: http or https only. */
export function webUrl(v: unknown): string | null {
  const url = str(v);
  if (!url || !URL.canParse(url)) return null;
  return ["http:", "https:"].includes(new URL(url).protocol) ? url : null;
}

/**
 * The stream list of a launch object, or null if it carries none. Only the URL is required of an
 * entry; anything else missing or malformed is stored as not stated. A list with entries of which
 * none can be read counts as no list: the shape has changed under us, and nothing should be withdrawn.
 */
export function streamList(raw: Record<string, unknown>): Ll2Stream[] | null {
  if (!Array.isArray(raw.vid_urls)) return null;
  const out: Ll2Stream[] = [];
  for (const v of raw.vid_urls) {
    if (!isObj(v)) continue;
    const url = webUrl(v.url);
    if (!url) continue;
    const type = isObj(v.type) ? v.type : {};
    out.push({
      url,
      title: str(v.title),
      publisher: str(v.publisher),
      typeId: id(type.id),
      typeName: str(type.name),
      priority: typeof v.priority === "number" && Number.isInteger(v.priority) ? v.priority : null,
      language: isObj(v.language) ? str(v.language.name) : null,
      live: typeof v.live === "boolean" ? v.live : null,
      startTime: time(v.start_time) ?? null,
      endTime: time(v.end_time) ?? null,
    });
  }
  return out.length || !raw.vid_urls.length ? out : null;
}
