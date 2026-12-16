import { exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { db, fakeLl2, launch, MIN, resetDb, T0 } from "./support/fake-ll2";
import real from "./fixtures/ll2/captured/lookup-detailed-rocket-falcon9.json";

// Issue #60: a rocket's configuration, boosters and landings arrive with the detailed lookups (ADR-0006,
// ADR-0008), are kept with their Provenance, and are served by the read API. The rocket is the real
// capture of Falcon 9 Block 5 | USSF-491; a Launch's later states are SYNTHETIC edits of it.

beforeEach(resetDb);

let client = 0;
async function read(path: string) {
  client++;
  const res = await exports.default.fetch(`https://example.com${path}`, { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}` } });
  return (await res.json()) as any;
}
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<{ version: number }>())!.version;
const rocket = () => structuredClone(real.rocket) as any;

/** A Launch two and a half hours out, which gets its first detailed lookup within the first minutes. */
function world(withRocket: Record<string, unknown> = rocket()) {
  const ll2 = fakeLl2({ LL2_CALLS_PER_HOUR: "60" });
  ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: withRocket }));
  return ll2;
}
async function runFor(ll2: ReturnType<typeof fakeLl2>, minutes: number) {
  await ll2.runTo(ll2.now + minutes * MIN);
}
const onlyLaunch = async () => (await read("/launches")).launches[0];
const page = async () => (await read(`/launches/${(await onlyLaunch()).id}`)).launch;

describe("rocket detail from a detailed lookup", () => {
  it("is served with the vehicle, the booster, its landing and where it came from", async () => {
    const ll2 = world();
    await runFor(ll2, 15);

    const { rocketDetail } = await page();
    expect(rocketDetail.vehicle).toMatchObject({ fullName: "Falcon 9 Block 5", lengthM: 70, thrustKn: 7607, reusable: true });
    expect(rocketDetail.boosters).toHaveLength(1);
    expect(rocketDetail.boosters[0]).toMatchObject({ serialNumber: "B1093", flightNumber: 19, turnaroundSeconds: 4_054_586 });
    expect(rocketDetail.boosters[0].landing).toMatchObject({ attempt: true, success: null, location: { name: "Of Course I Still Love You", abbrev: "OCISLY" } });
    expect(rocketDetail.provenance).toMatchObject({
      class: "Asserted",
      agent: { kind: "source", name: "Launch Library 2", version: null },
      method: "rocket-detail",
    });
    expect(rocketDetail.provenance.retrievedAt).toMatch(/^2026-12-10T/);
    expect(rocketDetail.provenance.sourceUrl).toContain("/launches/");
  });

  it("is on the list too, and null for a Launch that has had no detailed lookup", async () => {
    const ll2 = world();
    // Before any lookup: only the normal poll has run.
    await ll2.tickAt(T0 + MIN);
    expect((await onlyLaunch()).rocketDetail).toBeNull();
    await runFor(ll2, 15);
    expect((await onlyLaunch()).rocketDetail?.boosters?.[0].serialNumber).toBe("B1093");
  });

  it("is null for a Launch whose lookup shows no rocket", async () => {
    const ll2 = fakeLl2({ LL2_CALLS_PER_HOUR: "60" });
    const bare = launch(T0 + 150 * MIN, { n: 1 });
    delete bare.rocket;
    ll2.show(bare);
    await runFor(ll2, 15);
    expect((await page()).rocketDetail).toBeNull();
  });

  it("writes nothing when a later lookup shows the same, so the read API's version stands still", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const before = await version();
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: rocket() }));
    // The one-hour milestone lookup is made a long way on; the data is the same.
    await ll2.runTo(T0 + 100 * MIN);
    expect(ll2.lookups.filter((l) => l.mode === "detailed").length).toBeGreaterThan(1);
    expect(await version()).toBe(before);
  });

  it("is kept, not retracted, by a later response that says nothing of the rocket", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    // A normal-level response has only the configuration's name and no stages.
    const lighter = rocket();
    delete lighter.launcher_stage;
    lighter.configuration = { id: 164, name: "Falcon 9", full_name: "Falcon 9 Block 5", variant: "Block 5", response_mode: "normal" };
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: lighter }));
    await ll2.runTo(ll2.now + 30 * MIN);
    expect((await page()).rocketDetail.boosters).toHaveLength(1);
    expect((await page()).rocketDetail.vehicle.lengthM).toBe(70);
  });

  it("follows the landing outcome when a lookup after liftoff gives it", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const landed = rocket();
    landed.launcher_stage[0].landing.success = true;
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: landed, status: "success" }));
    await ll2.runTo(T0 + 160 * MIN);
    expect((await page()).rocketDetail.boosters[0].landing.success).toBe(true);
  });
});
