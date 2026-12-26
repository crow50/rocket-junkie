// NASA's image and video library (images-api.nasa.gov). No key is used, and nothing but metadata is kept: the pictures are
// loaded by the phone straight from NASA's storage. A search is one GET, and the library's rate limit is not documented, so the
// caller keeps to a daily cap (refresh.ts).

import type { ImageLink, NasaItem } from "./match";

export class NasaError extends Error {
  override name = "NasaError";
}

export const SEARCH_URL = "https://images-api.nasa.gov/search";

/** The search for pictures of [query] whose date falls in [fromYear, toYear], as one request. */
export function searchUrl(query: string, fromYear: number, toYear: number): string {
  const params = new URLSearchParams({ q: query, media_type: "image", page_size: "100", year_start: String(fromYear), year_end: String(toYear) });
  return `${SEARCH_URL}?${params.toString()}`;
}

const text = (v: unknown): string | null => (typeof v === "string" && v.trim() !== "" ? v : null);
const whole = (v: unknown): number | null => (typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.round(v) : null);

/** One item of a search response, read defensively: anything that is not usable is null and left out. */
export function readItem(raw: unknown): NasaItem | null {
  const data = (raw as { data?: unknown[] } | null)?.data?.[0] as Record<string, unknown> | undefined;
  if (!data || typeof data !== "object") return null;
  const nasaId = text(data.nasa_id);
  const title = text(data.title);
  const date = text(data.date_created);
  const mediaType = text(data.media_type);
  if (nasaId === null || title === null || date === null || mediaType === null || !Number.isFinite(Date.parse(date))) return null;
  const links = ((raw as { links?: unknown[] }).links ?? []).flatMap((l): ImageLink[] => {
    const link = l as Record<string, unknown> | null;
    const href = text(link?.href);
    return href === null ? [] : [{ href, rel: text(link?.rel), width: whole(link?.width), height: whole(link?.height) }];
  });
  return {
    nasaId,
    title,
    date: new Date(date).toISOString(),
    mediaType,
    photographer: text(data.photographer),
    center: text(data.center),
    keywords: Array.isArray(data.keywords) ? data.keywords.filter((k): k is string => typeof k === "string") : [],
    links,
  };
}

export interface Search {
  url: string;
  items: NasaItem[];
}

/** One search. A failure throws, and so leaves what is stored alone: any answer but a 200 with a collection is one. */
export async function search(deps: { fetch: typeof fetch; userAgent: string }, query: string, fromYear: number, toYear: number): Promise<Search> {
  const url = searchUrl(query, fromYear, toYear);
  const response = await deps.fetch(url, { headers: { "User-Agent": deps.userAgent, Accept: "application/json" } });
  if (!response.ok) throw new NasaError(`images-api.nasa.gov answered ${response.status}`);
  let body: unknown;
  try {
    body = await response.json();
  } catch {
    throw new NasaError("images-api.nasa.gov answered with something that is not JSON");
  }
  const items = (body as { collection?: { items?: unknown } } | null)?.collection?.items;
  if (!Array.isArray(items)) throw new NasaError("images-api.nasa.gov answered with no collection");
  return { url, items: items.flatMap((i) => readItem(i) ?? []) };
}

/** The library's own page for an item. */
export const libraryUrl = (nasaId: string): string => `https://images.nasa.gov/details/${encodeURIComponent(nasaId)}`;
