// Discovery (#9): a channel's public RSS feed, which lists its 15 newest videos with no key and no quota. Only the video id, the channel
// and the time the entry was last updated are kept from it: the title and description come from the API check, which is the one the
// storage rules cover. The feed is not documented, so a change in it makes it return nothing and never a wrong match.

export class FeedError extends Error {
  override name = "FeedError";
}

export interface FeedEntry {
  videoId: string;
  channelId: string;
  /** The entry's own `updated` time, to tell a changed entry from one already seen. */
  updated: string;
}

const VIDEO_ID = /^[A-Za-z0-9_-]{11}$/;
const CHANNEL_ID = /^UC[A-Za-z0-9_-]{22}$/;

/** The entries of a feed. One that is not a video of the channel the feed is for is left out. */
export function parseFeed(xml: string, channelId: string): FeedEntry[] {
  const out: FeedEntry[] = [];
  for (const m of xml.matchAll(/<entry>([\s\S]*?)<\/entry>/g)) {
    const entry = m[1];
    const videoId = /<yt:videoId>([^<]*)<\/yt:videoId>/.exec(entry)?.[1]?.trim() ?? "";
    const entryChannel = /<yt:channelId>([^<]*)<\/yt:channelId>/.exec(entry)?.[1]?.trim() ?? "";
    const updated = /<updated>([^<]*)<\/updated>/.exec(entry)?.[1]?.trim() ?? "";
    if (VIDEO_ID.test(videoId) && CHANNEL_ID.test(entryChannel) && entryChannel === channelId && Number.isFinite(Date.parse(updated))) {
      out.push({ videoId, channelId, updated: new Date(updated).toISOString() });
    }
  }
  return out;
}

export function feedUrl(channelId: string): string {
  return `https://www.youtube.com/feeds/videos.xml?channel_id=${encodeURIComponent(channelId)}`;
}

export async function fetchFeed(deps: { fetch: typeof fetch; userAgent: string }, channelId: string): Promise<FeedEntry[]> {
  const response = await deps.fetch(feedUrl(channelId), { headers: { "User-Agent": deps.userAgent, Accept: "application/atom+xml, application/xml" } });
  if (!response.ok) throw new FeedError(`the feed answered ${response.status}`);
  return parseFeed(await response.text(), channelId);
}
