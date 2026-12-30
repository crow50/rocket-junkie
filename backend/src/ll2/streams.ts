// The Streams normalizer (#7): the videos LL2 lists for a Launch, attached to the live Launch with
// Asserted Provenance. It also notes what each response shows of a Launch, so the poller knows which
// detailed lookups are due. A scrubbed try is left as it is (ADR-0004).

import { syncAssertedStreams, type AssertedInput } from "../domain";
import { resolveActiveLaunches, type Normalizer } from "./normalizers";
import { ll2Assertion, streamList } from "./shape";
import { isPushWorthy } from "../push/changes";
import { saveStreamObservation, streamLookupStates } from "./state";
import { observeLaunch, type StreamLookupState } from "./stream-lookups";

export const streams: Normalizer = {
  name: "streams",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const held = await resolveActiveLaunches(launches, ctx);
    if (held.size === 0) return;

    const states = await streamLookupStates(db, [...held.values()].map((l) => l.id));
    const observed = new Map<number, StreamLookupState>();
    for (const launch of held.values()) {
      const before = states.get(launch.id);
      const after = observeLaunch(before, launch, ctx.retrievedAt);
      if (after !== before) await saveStreamObservation(db, launch.id, after);
      observed.set(launch.id, after);
    }
    for (const l of launches) {
      // Only a `detailed` response carries the whole stream list.
      if (l.raw.response_mode !== "detailed") continue;
      const launch = held.get(l.id);
      const list = streamList(l.raw);
      if (!launch || !list) continue;
      const prov: AssertedInput = { ...ll2Assertion(ctx, l.url), method: "vid_urls" };
      await syncAssertedStreams(
        db,
        launch.id,
        list.map(({ live, ...rest }) => ({ ...rest, live: live === null ? null : Number(live) })),
        prov,
      );

      // The "stream live" push (#19) goes out once the Streams are stored, and only if one of them is
      // live: until then a phone that reads the Launch has nothing to announce. If none is yet, it stays
      // owed for the next detailed lookup, and a webcast that ends first drops it.
      const state = observed.get(launch.id);
      if (!state?.livePushOwed || !list.some((s) => s.live === true)) continue;
      await saveStreamObservation(db, launch.id, { ...state, livePushOwed: false });
      const view = { targetTime: launch.targetTime, targetTimePrecision: launch.targetTimePrecision, status: launch.status, webcastLive: launch.webcastLive };
      if (!isPushWorthy(view, view)) continue;
      ctx.changes.push({
        launch: {
          id: launch.id,
          name: l.name || launch.name,
          status: launch.status,
          targetTime: launch.targetTime,
          targetTimePrecision: launch.targetTimePrecision,
          agencySourceId: l.agency?.id ?? launch.agencySourceId,
        },
        padSourceId: l.pad?.id ?? null,
        kinds: ["stream-live"],
      });
    }
  },
};
