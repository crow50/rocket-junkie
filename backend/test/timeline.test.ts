import { exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import apiDoc from "../../docs/api.md?raw";
import { liveLaunchForSource, recordInferredFact } from "../src/domain";
import { signedDurationSeconds, timelineOf } from "../src/ll2/timeline";
import { db, fakeLl2, iso, launch, MIN, resetDb, T0, U } from "./support/fake-ll2";
import falcon from "./fixtures/ll2/captured/lookup-detailed-0825dab9-0f0f-4855-818e-3e88038d5799.json";
import ariane from "./fixtures/ll2/captured/lookup-detailed-22e117bf-041c-49d5-9d09-7b180036e143.json";
import starship from "./fixtures/ll2/captured/lookup-detailed-82873f6f-dc68-46bd-a3cb-456a3871ed27.json";

// Issue #107: a Launch's planned timeline arrives with the detailed lookups (ADR-0006), is kept with its Provenance and served on the
// Launch's own page. The steps are the real captures of 2026-12-19 (Falcon 9 USSF-494, Ariane 62 Metop-SG B1, Starship Flight 16);
// the cases that none of them shows (no field, an empty list, an unreadable duration, an unseen name) are SYNTHETIC edits of them.

beforeEach(resetDb);

let client = 0;
async function fetchPath(path: string, headers: Record<string, string> = {}) {
  client++;
  return exports.default.fetch(`https://example.com${path}`, { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}`, ...headers } });
}
const read = async (path: string) => (await fetchPath(path)).json<any>();
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<{ version: number }>())!.version;
const steps = (capture: { timeline: unknown }) => structuredClone(capture.timeline) as any[];

/** A Launch whose detailed lookup shows [timeline]; null for a lookup with no timeline field at all. */
function world(timeline: unknown[] | null = steps(falcon)) {
  const ll2 = fakeLl2({ LL2_CALLS_PER_HOUR: "60" });
  ll2.show(withTimeline(timeline));
  return ll2;
}
function withTimeline(timeline: unknown[] | null) {
  const l = launch(T0 + 150 * MIN, { n: 1 });
  // The template launch carries a real timeline already: say what this one has.
  if (timeline === null) delete l.timeline;
  else l.timeline = timeline;
  return l;
}
const runFor = (ll2: ReturnType<typeof fakeLl2>, minutes: number) => ll2.runTo(ll2.now + minutes * MIN);
const onlyLaunch = async () => (await read("/launches")).launches[0];
const page = async () => (await read(`/launches/${(await onlyLaunch()).id}`)).launch;
const stored = () => db.prepare("SELECT steps, dropped FROM launch_timeline").all<{ steps: string; dropped: number }>().then((r) => r.results);

describe("reading a timeline", () => {
  it("reads an ISO 8601 duration from liftoff, negative before it", () => {
    expect(signedDurationSeconds("-PT38M")).toBe(-2280);
    expect(signedDurationSeconds("PT1M13S")).toBe(73);
    expect(signedDurationSeconds("P0D")).toBe(0);
    expect(Object.is(signedDurationSeconds("-P0D"), -0)).toBe(false);
    expect(signedDurationSeconds("PT22H32M9S")).toBe(81_129);
    for (const bad of ["", "-", "P", "PT", "38 minutes", "--PT1S", null, 5]) expect(signedDurationSeconds(bad), String(bad)).toBeNull();
  });

  it("keeps each real capture's steps in LL2's order, with their names and descriptions", () => {
    const f = timelineOf(falcon as any)!;
    expect(f.steps).toHaveLength(19);
    expect(f.dropped).toBe(0);
    expect(f.steps[0]).toEqual({ offsetSeconds: -2280, name: "GO for Prop Load", description: "Launch director verifies go for propellant load" });
    expect(f.steps.at(-1)).toEqual({ offsetSeconds: 503, name: "Stage 1 Landing", description: "Landing of the first stage" });
    const a = timelineOf(ariane as any)!;
    expect(a.steps).toHaveLength(13);
    expect(a.steps.at(-1)).toMatchObject({ offsetSeconds: 7_158, name: "SECO-3" });
    expect(a.steps.every((s) => s.offsetSeconds >= -7)).toBe(true);
    const s = timelineOf(starship as any)!;
    expect(s.steps).toHaveLength(38);
    expect(s.steps[0].offsetSeconds).toBe(-3_000);
    expect(s.steps.at(-1)).toMatchObject({ offsetSeconds: 81_129, name: "Starship Catch" });
  });

  it("keeps a repeated step as given and passes an unseen name through", () => {
    const t = timelineOf({
      timeline: [
        { type: { abbrev: "Fairing Separation", description: "d" }, relative_time: "PT3M30S" },
        { type: { abbrev: "Fairing Separation", description: "d" }, relative_time: "PT3M33S" },
        { type: { abbrev: "Brand New Step", description: null }, relative_time: "PT9M" },
      ],
    })!;
    expect(t.steps.map((s) => [s.name, s.offsetSeconds])).toEqual([["Fairing Separation", 210], ["Fairing Separation", 213], ["Brand New Step", 540]]);
    expect(t.steps[2].description).toBeNull();
  });

  it("drops a step whose time or name cannot be read and counts it", () => {
    const t = timelineOf({
      timeline: [
        { type: { abbrev: "Fine", description: "x" }, relative_time: "PT1M" },
        { type: { abbrev: "Bad time", description: "x" }, relative_time: "soon" },
        { type: { description: "no name" }, relative_time: "PT2M" },
        "not an object",
      ],
    })!;
    expect(t.steps.map((s) => s.name)).toEqual(["Fine"]);
    expect(t.dropped).toBe(3);
  });

  it("says nothing when there is no timeline list, and an empty one when LL2 lists none", () => {
    expect(timelineOf({})).toBeNull();
    expect(timelineOf({ timeline: null })).toBeNull();
    expect(timelineOf({ timeline: [] })).toEqual({ steps: [], dropped: 0 });
  });
});

describe("a timeline from a detailed lookup", () => {
  it("is served on the Launch's own page with the retrieval it came from", async () => {
    await runFor(world(), 15);

    const { timeline } = await page();
    expect(timeline.steps).toHaveLength(19);
    expect(timeline.steps[0]).toEqual({ offsetSeconds: -2280, name: "GO for Prop Load", description: "Launch director verifies go for propellant load" });
    expect(timeline.provenance).toMatchObject({ class: "Asserted", agent: { kind: "source", name: "Launch Library 2", version: null }, method: "timeline" });
    expect(timeline.provenance.retrievedAt).toMatch(/^2026-12-10T/);
    expect(timeline.provenance.sourceUrl).toContain("/launches/");
  });

  it("is null until the first detailed lookup, and is not in the list", async () => {
    const ll2 = world();
    await ll2.tickAt(T0 + MIN);
    expect((await page()).timeline).toBeNull();
    await runFor(ll2, 15);
    expect((await read("/launches")).launches.every((l: any) => !("timeline" in l))).toBe(true);
    expect((await page()).timeline.steps).toHaveLength(19);
  });

  it("is the Starship's 38 steps, and the Ariane's 13 with none before liftoff", async () => {
    await runFor(world(steps(starship)), 15);
    expect((await page()).timeline.steps).toHaveLength(38);
    await resetDb();
    await runFor(world(steps(ariane)), 15);
    const ariane13 = (await page()).timeline.steps;
    expect(ariane13).toHaveLength(13);
    expect(ariane13[0].offsetSeconds).toBe(-7);
  });

  it("is an empty list when LL2 lists none (Electron's lookup)", async () => {
    await runFor(world([]), 15);
    expect((await page()).timeline.steps).toEqual([]);
  });

  it("is null when LL2 never gave a timeline field", async () => {
    await runFor(world(null), 15);
    expect((await page()).timeline).toBeNull();
    expect(await stored()).toEqual([]);
  });

  it("writes nothing when a later lookup shows the same, so the read version stands still", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const before = await version();
    ll2.show(withTimeline(steps(falcon)));
    await ll2.runTo(T0 + 100 * MIN);
    expect(ll2.lookups.filter((l) => l.mode === "detailed").length).toBeGreaterThan(1);
    expect(await version()).toBe(before);
  });

  it("changes the read version, so a client with the old copy is sent the new one, when a step changes", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const before = await version();
    const etag = (await fetchPath(`/launches/${(await onlyLaunch()).id}`)).headers.get("etag")!;
    const moved = steps(falcon);
    moved[3].relative_time = "-PT1M";
    ll2.show(withTimeline(moved));
    await ll2.runTo(T0 + 100 * MIN);
    expect(await version()).toBeGreaterThan(before);
    expect((await fetchPath(`/launches/${(await onlyLaunch()).id}`, { "If-None-Match": etag })).status).toBe(200);
    expect((await page()).timeline.steps[3].offsetSeconds).toBe(-60);
  });

  it("is not touched by a normal response, or by a detailed one with no timeline field", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    ll2.show(withTimeline(null));
    await ll2.runTo(T0 + 100 * MIN);
    expect(ll2.lookups.filter((l) => l.mode === "detailed").length).toBeGreaterThan(1);
    expect((await page()).timeline.steps).toHaveLength(19);
    // A normal response's `timeline` (it has none in real life) is never read.
    const normal = withTimeline([]);
    (normal as any).response_mode = "normal";
    ll2.show(normal);
    await ll2.runTo(ll2.now + 30 * MIN);
    expect((await page()).timeline.steps).toHaveLength(19);
  });

  it("is replaced by an empty list when a later lookup says LL2 lists none", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    ll2.show(withTimeline([]));
    await ll2.runTo(T0 + 100 * MIN);
    expect((await page()).timeline.steps).toEqual([]);
  });

  it("counts a step it cannot read and serves the rest", async () => {
    const odd = steps(falcon);
    odd[2].relative_time = "garbage";
    await runFor(world(odd), 15);
    expect((await page()).timeline.steps).toHaveLength(18);
    expect((await stored())[0].dropped).toBe(1);
  });

  it("leaves a Scrubbed try as it was, though a later lookup shows another timeline", async () => {
    const ll2 = world();
    await runFor(ll2, 15);
    const held = (await liveLaunchForSource(db, U(1)))!;
    await recordInferredFact(
      db,
      { type: "launch", id: held.item.id },
      { key: "status", value: "Scrubbed", evidence: "test" },
      { class: "Derived", rule: "scrub-inference", ruleVersion: "1", method: "test", retrievedAt: iso(T0), derivedFrom: [held.entityId] },
    );
    ll2.show(withTimeline(steps(starship)));
    await ll2.runTo(T0 + 100 * MIN);
    const kept = await db.prepare("SELECT steps FROM launch_timeline WHERE launch_id = ?").bind(held.item.id).first<{ steps: string }>();
    expect(JSON.parse(kept!.steps)).toHaveLength(19);
  });
});

describe("docs/api.md", () => {
  it("shows a first step that is exactly what the Worker serves", async () => {
    await runFor(world(), 15);
    const example = /<!-- timeline-example -->\s*```json\n([\s\S]*?)\n```/.exec(apiDoc);
    expect(example).not.toBeNull();
    expect((await page()).timeline.steps[0]).toEqual(JSON.parse(example![1]));
  });
});
