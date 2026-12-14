import { env, exports } from "cloudflare:workers";
import { expect, it } from "vitest";
import apiDoc from "../../docs/api.md?raw";
import { attach, liveLaunchForSource, recordAssertion, recordDerivation, type DerivedInput } from "../src/domain";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// Keeps the read API contract (docs/api.md) honest: every example in it, marked
// `<!-- example: GET <path> -->` before a json block, must equal what the Worker returns for that
// path once the LL2 fixtures below are polled. This file has its own database, so ids are stable.

const db = env.DB;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

/** Three fixture Launches: dated (1), Time TBD (2) and Date TBD (8), with a Stream and a Reference on 1. */
async function seed() {
  const page = { ...upcoming, count: 3, results: upcoming.results.filter((r) => [U(1), U(2), U(8)].includes(r.id)) };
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
  const ll2 = {
    class: "Asserted", source: "Launch Library 2", method: "info_urls", retrievedAt: "2026-12-10T12:00:00.000Z",
    sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
  } as const;
  const ref = await recordAssertion(db, { type: "reference", url: "https://www.spacex.com/launches/", title: "SpaceX launches" }, ll2);
  await attach(db, subject, { type: "reference", id: ref.id }, ll2);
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
