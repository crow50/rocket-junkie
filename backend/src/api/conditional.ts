// Conditional GET for read API responses (#5): every JSON body carries a strong ETag computed from
// its bytes, and a request whose If-None-Match names it gets 304 with no body. `no-cache` lets
// clients store a response but makes them revalidate it each time, which then costs one 304.

async function etagFor(body: string): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(body)));
  const hex = Array.from(digest.subarray(0, 16), (b) => b.toString(16).padStart(2, "0")).join("");
  return `"${hex}"`;
}

/** Whether If-None-Match matches `etag`, by the weak comparison RFC 9110 uses for it. */
function matches(ifNoneMatch: string | null, etag: string): boolean {
  if (ifNoneMatch === null) return false;
  if (ifNoneMatch.trim() === "*") return true;
  return ifNoneMatch.split(",").some((tag) => tag.trim().replace(/^W\//, "") === etag);
}

export async function conditionalJson(request: Request, value: unknown): Promise<Response> {
  const body = JSON.stringify(value);
  const etag = await etagFor(body);
  const headers = { ETag: etag, "Cache-Control": "no-cache" };
  if (matches(request.headers.get("If-None-Match"), etag)) {
    return new Response(null, { status: 304, headers });
  }
  return new Response(body, { headers: { ...headers, "Content-Type": "application/json" } });
}
