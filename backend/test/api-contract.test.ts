import { env, exports } from "cloudflare:workers";
import { expect, it } from "vitest";
import apiDoc from "../../docs/api.md?raw";
import { attach, liveLaunchForSource, recordDerivation, type DerivedInput } from "../src/domain";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// Keeps the read API contract (docs/api.md) honest: every example in it, marked
// `<!-- example: GET <path> -->` before a json block, must equal what the Worker returns for that
// path once the LL2 fixtures below are polled. This file has its own database, so ids are stable.

const db = env.DB;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

/**
 * Three fixture Launches: dated (1), Time TBD (2) and Date TBD (8). Launch 1's pad is given a
 * Wikipedia page and a map, which the poller ingests as References (#10), and a Stream is attached.
 */
async function seed() {
  const results = structuredClone(upcoming.results.filter((r) => [U(1), U(2), U(8)].includes(r.id)));
  Object.assign(results[0].pad!, {
    wiki_url: "https://en.wikipedia.org/wiki/Cape_Canaveral_Space_Launch_Complex_40",
    map_url: "https://www.google.com/maps?q=28.56194122,-80.57735736",
  });
  const page = { ...upcoming, count: 3, results };
  const fetchFake = (async () => Response.json(page)) as unknown as typeof fetch;
  const settings = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });
  await runTick({ db, settings, fetch: fetchFake, now: () => T0, log: () => {} });

  const launch = (await liveLaunchForSource(db, U(1)))!;
  const subject = { type: "launch", id: launch.item.id } as const;
  const matched: DerivedInput = {
    class: "Derived", rule: "stream-match", ruleVersion: "1", derivedFrom: [launch.entityId],
    method: "channel+window+mission", retrievedAt: "2026-12-11T02:30:00.000Z",
  };
  const stream = await recordDerivation(db, { type: "stream", url: "https://www.youtube.com/watch?v=exampleVid1", title: "Starlink Mission" }, matched);
  await attach(db, subject, { type: "stream", id: stream.id }, matched);
}

function examples(markdown: string): { path: string; body: unknown }[] {
  const pattern = /<!-- example: GET (\S+) -->\s*```json\n([\s\S]*?)\n```/g;
  return [...markdown.matchAll(pattern)].map((m) => ({ path: m[1], body: JSON.parse(m[2]) }));
}

it("every example in docs/api.md is what the Worker returns for the LL2 fixtures", async () => {
  await seed();
  const found = examples(apiDoc);
  expect(found.map((e) => e.path)).toEqual(["/launches", "/launches/1"]);
  for (const { path, body } of found) {
    const res = await exports.default.fetch(`https://example.com${path}`, { headers: { "CF-Connecting-IP": "203.0.113.200" } });
    expect(res.status, path).toBe(200);
    expect(await res.json(), path).toEqual(body);
  }
});
