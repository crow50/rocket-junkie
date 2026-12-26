import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import apiDoc from "../../docs/api.md?raw";
import { eventById, listedEvents } from "../src/api/events";
import { validateEvent } from "../src/events/shape";
import { parseSettings } from "../src/ll2/settings";
import { storeEvents } from "../src/events/store";
import { runTick } from "../src/ll2/poller";
import { DEFAULT_RANKING } from "../src/streams";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";
import realEvents from "./fixtures/ll2/captured/events/events-upcoming-detailed.json";

// The Event example in docs/api.md, kept honest: marked `<!-- events-example: GET <path> -->`, it must equal what
// the read API builds for the real 21 December capture of Event 1582, with its Launch link pointed at Launch 1 of
// the synthetic fixture so the link shows. This file has its own database, so ids are stable. The clock is fixed.

const db = env.DB;
const RULES = (() => {
  const s = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });
  return { linkTypes: s.referenceLinkTypes, socialHosts: s.socialHosts };
})();
const T0 = Date.parse("2026-12-10T12:00:00Z");
const NOW = Date.parse("2026-12-21T12:00:00Z");
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

function examples(markdown: string): { path: string; body: unknown }[] {
  const pattern = /<!-- events-example: GET (\S+) -->\s*```json\n([\s\S]*?)\n```/g;
  return [...markdown.matchAll(pattern)].map((m) => ({ path: m[1]!, body: JSON.parse(m[2]!) }));
}

async function seed() {
  const settings = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });
  const page = { ...upcoming, count: 1, results: upcoming.results.filter((r) => r.id === U(1)) };
  await runTick({ db, settings, fetch: (async () => Response.json(page)) as unknown as typeof fetch, now: () => T0, log: () => {} });
  const relocation = validateEvent(realEvents.results.find((e) => e.id === 1582))!;
  relocation.launchIds = [U(1)];
  await storeEvents({
    db, events: [relocation], now: NOW, sourceUrl: "https://ll.thespacedevs.com/2.3.0/events/upcoming/", detailed: true, windowDays: 90, recentDays: 3, pageRules: RULES,
  });
}

it("the Event example in docs/api.md is what the read API builds for the real capture", async () => {
  await seed();
  const found = examples(apiDoc);
  expect(found.map((e) => e.path)).toEqual(["/events/1"]);
  const one = await eventById(db, 1, DEFAULT_RANKING);
  expect(JSON.parse(JSON.stringify(one))).toEqual(found[0]!.body);
  // And the list holds the same Event, without the `images` only its own page carries (#31).
  const list = await listedEvents(db, DEFAULT_RANKING, NOW, 24);
  const { images, ...withoutImages } = found[0]!.body as Record<string, unknown>;
  expect(images).toEqual([]);
  expect(JSON.parse(JSON.stringify(list))).toEqual([withoutImages]);
});
