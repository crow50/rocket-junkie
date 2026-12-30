import { exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { liveLaunchForSource, recordInferredFact } from "../src/domain";
import { db, fakeLl2, iso, launch, MIN, resetDb, T0, U } from "./support/fake-ll2";
import real from "./fixtures/ll2/captured/lookup-detailed-rocket-falcon9.json";
import starship from "./fixtures/ll2/captured/rockets/lookup-detailed-rocket-starship-flight16.json";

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

  it("keeps what an earlier lookup said of a part a later detailed lookup does not give", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    // Detailed, but with no stage list and a configuration that has lost its name.
    const partial = rocket();
    delete partial.launcher_stage;
    partial.configuration = { id: 164, response_mode: "detailed" };
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: partial }));
    await ll2.runTo(T0 + 100 * MIN);
    expect(ll2.lookups.filter((l) => l.mode === "detailed").length).toBeGreaterThan(1);

    const { rocketDetail } = await page();
    expect(rocketDetail.boosters[0].serialNumber).toBe("B1093");
    expect(rocketDetail.vehicle.fullName).toBe("Falcon 9 Block 5");
  });

  it("replaces the boosters when LL2 says, in a detailed lookup, that it lists none", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const unassigned = rocket();
    unassigned.launcher_stage = [];
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: unassigned }));
    await ll2.runTo(T0 + 100 * MIN);
    expect((await page()).rocketDetail.boosters).toEqual([]);
  });

  it("leaves a Scrubbed try as it was, though a later lookup shows another rocket", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const held = (await liveLaunchForSource(db, U(1)))!;
    await recordInferredFact(
      db,
      { type: "launch", id: held.item.id },
      { key: "status", value: "Scrubbed", evidence: "test" },
      { class: "Derived", rule: "scrub-inference", ruleVersion: "1", method: "test", retrievedAt: iso(T0), derivedFrom: [held.entityId] },
    );
    const other = rocket();
    other.launcher_stage[0].launcher.serial_number = "B9999";
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: other }));
    await ll2.runTo(T0 + 100 * MIN);
    // The scrubbed try keeps its own rocket; the next try, a new Launch, has the one LL2 now shows.
    const kept = await db.prepare("SELECT boosters FROM launch_rocket_detail WHERE launch_id = ?").bind(held.item.id).first<{ boosters: string }>();
    expect(JSON.parse(kept!.boosters)[0].serialNumber).toBe("B1093");
    expect((await page()).rocketDetail.boosters[0].serialNumber).toBe("B9999");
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

  // Issue #177: Starship Flight 16's ship lands about 22 hours after liftoff, while the Launch is still listed.
  it("serves the ship's planned landing and then its outcome, and a Falcon 9 has none", async () => {
    const planned = structuredClone(starship.rocket) as any;
    planned.spacecraft_stage[0].landing.success = null;
    const ll2 = world(planned);
    await runFor(ll2, 15);
    expect((await page()).rocketDetail.spacecraft).toEqual([
      expect.objectContaining({ name: "Ship 43", serialNumber: "S43", landing: expect.objectContaining({ attempt: true, success: null }) }),
    ]);

    const landed = structuredClone(starship.rocket) as any;
    ll2.show(launch(T0 + 150 * MIN, { n: 1, rocket: landed, status: "success" }));
    await ll2.runTo(T0 + 160 * MIN);
    expect((await page()).rocketDetail.spacecraft[0].landing).toMatchObject({ attempt: true, success: true, description: expect.stringContaining("Ship 43 has returned") });
  });

  it("has no spacecraft landing for a rocket whose capture lists none", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    expect((await page()).rocketDetail.spacecraft).toBeNull();
  });
});
