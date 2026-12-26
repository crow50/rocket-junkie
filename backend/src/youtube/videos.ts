// The check (#9): the YouTube Data API's videos.list, part snippet and liveStreamingDetails, up to 50 ids a call at 1 unit a call.
// No search.list. The key goes in the query string, as the API requires, and so no URL and no error message of this module is ever
// logged or thrown with it: every failure is one of the classes below, with a fixed message.

import type { Secret } from "../ll2/settings";

export type FailureKind = "quota" | "forbidden" | "rate-limited" | "server" | "rejected" | "network" | "unreadable";

/** A failed call. Whatever the kind, the checks of the run stop and what is stored is left alone. */
export class YoutubeError extends Error {
  override name = "YoutubeError";
  constructor(readonly kind: FailureKind) {
    super(`YouTube Data API call failed: ${kind}`);
  }
}

export interface Video {
  id: string;
  channelId: string;
  title: string | null;
  description: string | null;
  /** `upcoming`, `live` or `none`, as the API says. */
  liveState: string | null;
  scheduledStart: string | null;
  actualStart: string | null;
  actualEnd: string | null;
}

export const MAX_IDS_PER_CALL = 50;
const iso = (v: unknown): string | null => (typeof v === "string" && Number.isFinite(Date.parse(v)) ? new Date(v).toISOString() : null);
const text = (v: unknown): string | null => (typeof v === "string" ? v : null);

/** The videos in a response body; one that is not a video with an id and a channel is left out. */
export function readVideos(body: unknown): Video[] {
  const items = (body as { items?: unknown } | null)?.items;
  if (!Array.isArray(items)) throw new YoutubeError("unreadable");
  return items.flatMap((item): Video[] => {
    const o = item as { id?: unknown; snippet?: Record<string, unknown>; liveStreamingDetails?: Record<string, unknown> } | null;
    const id = text(o?.id);
    const channelId = text(o?.snippet?.channelId);
    if (id === null || channelId === null) return [];
    return [
      {
        id,
        channelId,
        title: text(o?.snippet?.title),
        description: text(o?.snippet?.description),
        liveState: text(o?.snippet?.liveBroadcastContent),
        scheduledStart: iso(o?.liveStreamingDetails?.scheduledStartTime),
        actualStart: iso(o?.liveStreamingDetails?.actualStartTime),
        actualEnd: iso(o?.liveStreamingDetails?.actualEndTime),
      },
    ];
  });
}

/** What kind of failure a non-200 answer is, from its status and the API's own reason (quotaExceeded and the like). */
export function failureOf(status: number, reason: string | null): FailureKind {
  if (reason === "quotaExceeded" || reason === "dailyLimitExceeded") return "quota";
  if (reason === "rateLimitExceeded" || reason === "userRateLimitExceeded" || status === 429) return "rate-limited";
  if (status === 403) return "forbidden";
  if (status >= 500) return "server";
  return "rejected";
}

export async function listVideos(deps: { fetch: typeof fetch; userAgent: string; key: Secret }, ids: string[]): Promise<Video[]> {
  if (ids.length === 0) return [];
  if (ids.length > MAX_IDS_PER_CALL) throw new YoutubeError("rejected");
  const params = new URLSearchParams({ part: "snippet,liveStreamingDetails", id: ids.join(","), maxResults: String(MAX_IDS_PER_CALL), key: deps.key.reveal() });
  let response: Response;
  try {
    response = await deps.fetch(`https://www.googleapis.com/youtube/v3/videos?${params.toString()}`, { headers: { "User-Agent": deps.userAgent, Accept: "application/json" } });
  } catch {
    // The original error is dropped: it can carry the address, and so the key.
    throw new YoutubeError("network");
  }
  let body: unknown;
  try {
    body = await response.json();
  } catch {
    if (!response.ok) throw new YoutubeError(failureOf(response.status, null));
    throw new YoutubeError("unreadable");
  }
  if (!response.ok) {
    const reason = (body as { error?: { errors?: Array<{ reason?: unknown }> } } | null)?.error?.errors?.[0]?.reason;
    throw new YoutubeError(failureOf(response.status, typeof reason === "string" ? reason : null));
  }
  return readVideos(body);
}
