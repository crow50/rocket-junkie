import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { recordAssertion, type AssertedInput } from "../src/domain";
import { d1Chunks, recentLaunchScope } from "../src/launch-queries";
import { setLaunchPollState, upcomingLaunches } from "../src/ll2/state";
import { resetDb } from "./support/fake-ll2";

const db = env.DB;

const asserted = (): AssertedInput => ({
  class: "Asserted",
  source: "Launch Library 2",
  method: "poll",
  retrievedAt: "2026-12-10T12:00:00Z",
});

beforeEach(resetDb);

describe("canonical Launch SQL predicates (#221)", () => {
  it("recentLaunchScope excludes Launches whose only Scrubbed fact is Unverified", async () => {
    const { id } = await recordAssertion(
      db,
      {
        type: "launch",
        name: "Falcon 9",
        sourceId: crypto.randomUUID(),
        status: "Go for Launch",
        statusSourceId: "1",
        targetTime: "2026-12-10T15:00:00Z",
        targetTimePrecision: "Minute",
      },
      asserted(),
    );
    // Insert an Unverified Scrubbed fact directly (ADR-0004: Unverified must never surface on default reads).
    await db.prepare("INSERT OR IGNORE INTO prov_agent (kind, name, version) VALUES ('source', 'rumour', '')").run();
    const agent = (await db.prepare("SELECT id FROM prov_agent WHERE kind = 'source' AND name = 'rumour'").first<{ id: number }>())!;
    const activity = (await db
      .prepare("INSERT INTO prov_activity (agent_id, method, retrieved_at) VALUES (?, 'guess', '2026-12-10T12:00:00Z') RETURNING id")
      .bind(agent.id)
      .first<{ id: number }>())!;
    const entity = (await db
      .prepare("INSERT INTO prov_entity (kind, class, activity_id) VALUES ('fact', 'Unverified', ?) RETURNING id")
      .bind(activity.id)
      .first<{ id: number }>())!;
    await db
      .prepare("INSERT INTO fact (entity_id, subject_type, subject_id, key, value) VALUES (?, 'launch', ?, 'status', 'Scrubbed')")
      .bind(entity.id, id)
      .run();

    const scope = recentLaunchScope("2026-12-09T00:00:00Z");
    const { results } = await db.prepare(scope.sql).bind(...scope.binds).all<{ id: number }>();
    expect(results.map((r) => r.id)).not.toContain(id);
  });

  it("upcomingLaunches excludes Launches with asserted status Scrubbed", async () => {
    const scrubbed = await recordAssertion(
      db,
      {
        type: "launch",
        name: "Scrubbed by source",
        sourceId: crypto.randomUUID(),
        status: "Scrubbed",
        statusSourceId: "2",
        targetTime: "2026-12-10T12:30:00Z",
        targetTimePrecision: "Minute",
      },
      asserted(),
    );
    const active = await recordAssertion(
      db,
      {
        type: "launch",
        name: "Still Go",
        sourceId: crypto.randomUUID(),
        status: "Go for Launch",
        statusSourceId: "1",
        targetTime: "2026-12-10T13:30:00Z",
        targetTimePrecision: "Minute",
      },
      asserted(),
    );
    await setLaunchPollState(db, scrubbed.id, { inWindow: true, upcoming: true, lookupPending: false });
    await setLaunchPollState(db, active.id, { inWindow: true, upcoming: true, lookupPending: false });

    const upcoming = await upcomingLaunches(db);
    expect(upcoming.map((l) => l.targetTime)).toEqual(["2026-12-10T13:30:00Z"]);
  });

  it("d1Chunks slices lists into at most 90 bound parameters per query", () => {
    const items = Array.from({ length: 185 }, (_, i) => i);
    expect(d1Chunks(items).map((c) => c.length)).toEqual([90, 90, 5]);
    expect(d1Chunks([])).toEqual([]);
  });
});
