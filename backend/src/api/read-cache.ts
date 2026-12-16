// The read API's stored copies (issue #59). A body is a pure function of the stored data, the
// poller's freshness time and the deploy's settings, so it is built once per change and kept in
// `read_cache`. `read_state` (kept by triggers, see migration 0007) says which version of the data
// is current, so:
//
//   - a request that holds the current copy gets 304 after reading one row, `read_state`;
//   - any other request reads that row and the stored copy, two rows, however many Launches there are;
//   - only the first request after a change pays for a rebuild.
//
// The ETag is made from what the body is made from, not from the body, so a 304 needs no body.

import { etagFor, jsonResponse, matches, notModified } from "./conditional";

export interface CachedRead {
  /** The route this body answers, with the Launch id for a Launch's page. */
  route: string;
  /** What the body depends on besides the data: the deploy and the Stream ranking settings. */
  config: string;
  /** The JSON of the part that depends on the data alone; null when there is nothing to answer with. */
  build: () => Promise<string | null>;
  /** The whole body, from the freshness time and the built part. */
  wrap: (dataAsOf: string | null, payload: string) => string;
}

export async function cachedJson(request: Request, db: D1Database, read: CachedRead): Promise<Response> {
  const state = await db.prepare("SELECT version, data_as_of FROM read_state WHERE id = 1").first<{ version: number; data_as_of: string | null }>();
  if (!state) throw new Error("read_state has no row");
  const { version, data_as_of: dataAsOf } = state;

  const etag = await etagFor([read.route, version, read.config, dataAsOf ?? ""].join("\n"));
  // `*` means "any copy exists", which only the body's existence can answer; it is not a 304 here.
  const held = request.headers.get("If-None-Match");
  if (held?.trim() !== "*" && matches(held, etag)) return notModified(etag);

  let payload = await db
    .prepare("SELECT payload FROM read_cache WHERE route = ? AND version = ? AND config = ?")
    .bind(read.route, version, read.config)
    .first<string>("payload");
  if (payload === null) {
    // Built from the version read above: a poll that writes while this runs bumps the version, so
    // what is stored here can never be taken for the newer data.
    payload = await read.build();
    if (payload === null) return new Response("Not found", { status: 404 });
    await db
      .prepare(
        `INSERT INTO read_cache (route, version, config, payload) VALUES (?, ?, ?, ?)
         ON CONFLICT (route) DO UPDATE SET version = excluded.version, config = excluded.config, payload = excluded.payload
         WHERE excluded.version >= read_cache.version`,
      )
      .bind(read.route, version, read.config, payload)
      .run();
  }
  return jsonResponse(read.wrap(dataAsOf, payload), etag);
}
