// Settings for matching third-party YouTube streams to Launches (#9). From the Worker's environment: vars in wrangler.jsonc and the
// YOUTUBE_API_KEY secret. The key lives in a Secret, which never serialises, so it cannot reach a log by accident.

import { Secret } from "../ll2/settings";

export interface Channel {
  /** The channel's id (UC...), which the feed address and the check both use. */
  id: string;
  /** The name shown as the Stream's publisher. */
  name: string;
}

export interface YoutubeSettings {
  enabled: boolean;
  apiKey: Secret | null;
  /** The allowlist: only these channels' broadcasts are looked at. Config, not code. */
  channels: Channel[];
  /** Feeds are read while a Launch with an hour-or-better Target time is within this many hours. */
  leadHours: number;
  feedIntervalMinutes: number;
  /** A candidate matched to a Launch within `liveLeadHours` of liftoff is checked this often, until its stream ends. */
  checkIntervalMinutes: number;
  liveLeadHours: number;
  /** The window around the Target time that a video's start must fall in. */
  windowBeforeHours: number;
  windowAfterHours: number;
  /** A liftoff time stated in a description counts if it is within this many minutes of the Target time. */
  liftoffToleranceMinutes: number;
  /** YouTube API units a day (a `videos.list` call costs 1). Well under the 10,000 default quota. */
  dailyUnits: number;
  /** What was fetched from YouTube is refreshed or deleted within this many days (the API terms allow at most 30). */
  retentionDays: number;
  /** Whether `GET /launches` (the list) carries these Streams. Off until the owner decides; the Launch page always does. */
  inList: boolean;
  userAgent: string;
}

const CHANNEL_ID = /^UC[A-Za-z0-9_-]{22}$/;
export const DEFAULT_CHANNELS = "UCoLdERT4-TJ82PJOHSrsZLQ:Spaceflight Now,UCSUu1lih2RifWkKtDOJdsBA:NASASpaceflight";

/** "id:Name,id:Name". An entry that is not a channel id and a name is left out. */
export function parseChannels(text: string): Channel[] {
  return text.split(",").flatMap((entry) => {
    const at = entry.indexOf(":");
    const id = entry.slice(0, at).trim();
    const name = entry.slice(at + 1).trim();
    return at > 0 && CHANNEL_ID.test(id) && name !== "" ? [{ id, name }] : [];
  });
}

export function youtubeSettings(env: Record<string, unknown>): YoutubeSettings {
  const text = (k: string) => (typeof env[k] === "string" ? (env[k] as string).trim() : "");
  const number = (k: string, fallback: number) => {
    const n = Number(text(k));
    return text(k) !== "" && Number.isFinite(n) && n > 0 ? n : fallback;
  };
  const key = text("YOUTUBE_API_KEY");
  return {
    enabled: text("YOUTUBE_STREAMS").toLowerCase() !== "off",
    apiKey: key ? new Secret(key) : null,
    channels: parseChannels(text("YOUTUBE_CHANNELS") || DEFAULT_CHANNELS),
    leadHours: number("YOUTUBE_LEAD_HOURS", 48),
    feedIntervalMinutes: number("YOUTUBE_FEED_INTERVAL_MINUTES", 15),
    checkIntervalMinutes: number("YOUTUBE_CHECK_INTERVAL_MINUTES", 5),
    liveLeadHours: number("YOUTUBE_LIVE_LEAD_HOURS", 2),
    windowBeforeHours: number("YOUTUBE_WINDOW_BEFORE_HOURS", 8),
    windowAfterHours: number("YOUTUBE_WINDOW_AFTER_HOURS", 1),
    liftoffToleranceMinutes: number("YOUTUBE_LIFTOFF_TOLERANCE_MINUTES", 10),
    dailyUnits: Math.floor(number("YOUTUBE_DAILY_UNITS", 2000)),
    retentionDays: Math.min(30, number("YOUTUBE_RETENTION_DAYS", 30)),
    inList: text("YOUTUBE_STREAMS_IN_LIST").toLowerCase() === "on",
    userAgent: `${text("APP_NAME") || "RocketJunkie"}/${text("VERSION") || "dev"} (${text("CONTACT_URL")})`,
  };
}
