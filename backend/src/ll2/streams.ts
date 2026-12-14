// The Streams normalizer (#7): the videos LL2 lists for a Launch, attached to the live Launch with
// Asserted Provenance. It also notes what each response shows of a Launch, so the poller knows which
// detailed lookups are due. A scrubbed try is left as it is (ADR-0004).

import {
  attach,
  liveLaunchesForSources,
  recordAssertion,
  reinstateAttachment,
  scrubbedAmong,
  streamsAssertedBy,
  updateStream,
  withdrawAttachment,
  type AssertedInput,
} from "../domain";
import type { NormalizeContext, Normalizer } from "./normalizers";
import { ll2Assertion, SOURCE_NAME, streamList, type Ll2Stream } from "./shape";
import { saveStreamObservation, streamLookupStates } from "./state";
import { observeLaunch } from "./stream-lookups";

/**
 * Store a Launch's whole stream list (ADR-0006): one Stream per distinct URL, holding what LL2 now
 * says. One it asserted before and no longer lists is withdrawn.
 */
async function storeStreams(ctx: NormalizeContext, launchId: number, list: Ll2Stream[], sourceUrl: string | null) {
  const { db } = ctx;
  const prov: AssertedInput = { ...ll2Assertion(ctx, sourceUrl), method: "vid_urls" };
  const held = await streamsAssertedBy(db, launchId, SOURCE_NAME);
  // A URL listed twice is one Stream; the first entry stands.
  const byUrl = new Map<string, Ll2Stream>();
  for (const s of list) if (!byUrl.has(s.url)) byUrl.set(s.url, s);

  for (const { url, live, ...rest } of byUrl.values()) {
    const fields = { ...rest, live: live === null ? null : Number(live) };
    const old = held.get(url);
    if (!old) {
      const { id } = await recordAssertion(db, { type: "stream", url, ...fields }, prov);
      await attach(db, { type: "launch", id: launchId }, { type: "stream", id }, prov);
      continue;
    }
    await updateStream(db, old.stream, fields, prov);
    if (old.withdrawn) await reinstateAttachment(db, old.attachmentId);
  }
  for (const [url, { attachmentId, withdrawn }] of held) {
    if (!withdrawn && !byUrl.has(url)) await withdrawAttachment(db, attachmentId, prov);
  }
}

export const streams: Normalizer = {
  name: "streams",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const held = await liveLaunchesForSources(db, launches.map((l) => l.id));
    // LL2's record of a Scrubbed try now describes the next one: nothing in it is about this try.
    const scrubbed = await scrubbedAmong(db, [...held.values()].map((l) => l.id));
    for (const [sourceId, launch] of held) {
      if (scrubbed.has(launch.id) || launch.status === "Scrubbed") held.delete(sourceId);
    }
    const states = await streamLookupStates(db, [...held.values()].map((l) => l.id));
    for (const launch of held.values()) {
      const before = states.get(launch.id);
      const after = observeLaunch(before, launch, ctx.retrievedAt);
      if (after !== before) await saveStreamObservation(db, launch.id, after);
    }
    for (const l of launches) {
      // Only a `detailed` response carries the whole stream list.
      if (l.raw.response_mode !== "detailed") continue;
      const launch = held.get(l.id);
      const list = streamList(l.raw);
      if (launch && list) await storeStreams(ctx, launch.id, list, l.url);
    }
  },
};
