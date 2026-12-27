// The rocket normalizer (#60, ADR-0008): a Launch's rocket configuration, its boosters' reuse and
// their landings, from a `detailed` response, kept with Asserted Provenance. Only a detailed response
// carries them, so only one is read, and a part it does not give is kept as it was (ADR-0004). A scrubbed
// try is left as it is: LL2's record now describes the next try.

import { liveLaunchesForSources, rocketDetailsFor, scrubbedAmong, setRocketDetail, type AssertedInput } from "../domain";
import type { Normalizer } from "./normalizers";
import { rocketDetailOf } from "./rocket";
import { ll2Assertion } from "./shape";

export const rocketDetail: Normalizer = {
  name: "rocket-detail",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const detailed = launches.filter((l) => l.raw.response_mode === "detailed");
    if (detailed.length === 0) return;
    const held = await liveLaunchesForSources(db, detailed.map((l) => l.id));
    const scrubbed = await scrubbedAmong(db, [...held.values()].map((l) => l.id));
    const stored = await rocketDetailsFor(db, [...held.values()].map((l) => l.id));

    for (const l of detailed) {
      const launch = held.get(l.id);
      if (!launch || scrubbed.has(launch.id) || launch.status === "Scrubbed") continue;
      const seen = rocketDetailOf(l.raw);
      if (!seen) continue;
      const before = stored.get(launch.id);
      const next = {
        vehicle: seen.vehicle ? JSON.stringify(seen.vehicle) : (before?.vehicle ?? null),
        boosters: seen.boosters ? JSON.stringify(seen.boosters) : (before?.boosters ?? null),
        spacecraft: seen.spacecraft ? JSON.stringify(seen.spacecraft) : (before?.spacecraft ?? null),
      };
      if (next.vehicle === (before?.vehicle ?? null) && next.boosters === (before?.boosters ?? null) && next.spacecraft === (before?.spacecraft ?? null)) continue;
      if (next.vehicle === null && next.boosters === null && next.spacecraft === null) continue;
      const prov: AssertedInput = { ...ll2Assertion(ctx, l.url), method: "rocket-detail" };
      await setRocketDetail(db, launch.id, next, prov);
    }
  },
};
