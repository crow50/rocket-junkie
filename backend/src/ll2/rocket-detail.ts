// The rocket normalizer (#60, ADR-0008): a Launch's rocket configuration, its boosters' reuse and
// their landings, from a `detailed` response, kept with Asserted Provenance. Only a detailed response
// carries them, so only one is read, and a part it does not give is kept as it was (ADR-0004). A scrubbed
// try is left as it is: LL2's record now describes the next try.

import { rocketDetailsFor, syncRocketDetail, type AssertedInput } from "../domain";
import { resolveActiveLaunches, type Normalizer } from "./normalizers";
import { rocketDetailOf } from "./rocket";
import { ll2Assertion } from "./shape";

export const rocketDetail: Normalizer = {
  name: "rocket-detail",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const detailed = launches.filter((l) => l.raw.response_mode === "detailed");
    if (detailed.length === 0) return;
    const held = await resolveActiveLaunches(detailed, ctx);
    const ids = [...new Set(detailed.map((l) => held.get(l.id)?.id).filter((id): id is number => id !== undefined))];
    if (ids.length === 0) return;
    const stored = await rocketDetailsFor(db, ids);

    for (const l of detailed) {
      const launch = held.get(l.id);
      if (!launch) continue;
      const seen = rocketDetailOf(l.raw);
      if (!seen) continue;
      const prov: AssertedInput = { ...ll2Assertion(ctx, l.url), method: "rocket-detail" };
      await syncRocketDetail(db, launch.id, seen, stored.get(launch.id), prov);
    }
  },
};
