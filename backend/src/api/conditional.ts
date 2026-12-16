// Conditional GET for read API responses (#5): every JSON body carries a strong ETag, and a request
// whose If-None-Match names it gets 304 with no body. `no-cache` lets clients store a response but
// makes them revalidate it each time, which then costs one 304.

/** A strong ETag for `text`: the same text always gives the same tag, another text another. */
export async function etagFor(text: string): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
  const hex = Array.from(digest.subarray(0, 16), (b) => b.toString(16).padStart(2, "0")).join("");
  return `"${hex}"`;
}

/** Whether If-None-Match matches `etag`, by the weak comparison RFC 9110 uses for it. */
export function matches(ifNoneMatch: string | null, etag: string): boolean {
  if (ifNoneMatch === null) return false;
  if (ifNoneMatch.trim() === "*") return true;
  return ifNoneMatch.split(",").some((tag) => tag.trim().replace(/^W\//, "") === etag);
}

export const cacheHeaders = (etag: string) => ({ ETag: etag, "Cache-Control": "no-cache" });

export function notModified(etag: string): Response {
  return new Response(null, { status: 304, headers: cacheHeaders(etag) });
}

export function jsonResponse(body: string, etag: string): Response {
  return new Response(body, { headers: { ...cacheHeaders(etag), "Content-Type": "application/json" } });
}
