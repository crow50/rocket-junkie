// When the poller fetches a Launch's Streams (#7, ADR-0006), observed through runTick: the lookups
// by id it sends to a fake LL2 under an injected clock. All data is synthetic (see support/fake-ll2).
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fakeLl2, HOUR, launch, MIN, resetDb, T0 } from "./support/fake-ll2";

// Each test steps the cron minute by minute over hours of simulated time.
vi.setConfig({ testTimeout: 30_000 });
beforeEach(resetDb);

const TWO_DAYS = T0 + 48 * HOUR;

describe("the first lookup", () => {
  it("is one detailed lookup by id when a Launch's target time is first known to the hour", async () => {
    const ll2 = fakeLl2();
    ll2.show(launch(TWO_DAYS, { precision: "Day" }));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 2 * HOUR);
    expect(ll2.lookups).toEqual([]);

    ll2.show(launch(TWO_DAYS, { precision: "Hour" }));
    await ll2.runTo(T0 + 4 * HOUR);
    expect(ll2.lookups.map((l) => [l.n, l.mode])).toEqual([[1, "detailed"]]);
  });
});
