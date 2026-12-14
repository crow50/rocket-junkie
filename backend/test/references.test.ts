// References asserted by LL2 (#10), observed only through the poller and the read API. Fixtures are
// SYNTHETIC (see test/fixtures/ll2/README.md): a SpaceX Launch in the `detailed` shape, which carries
// every field References come from, and a Rocket Lab Launch in the `normal` shape we poll at.
import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import other from "./fixtures/ll2/synthetic/references-other-normal.json";
import spacex from "./fixtures/ll2/synthetic/references-spacex-detailed.json";

const db = env.DB;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const settings = parseSettings({
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  LL2_CALLS_PER_HOUR: "10000",
  LL2_HOT_INTERVAL_MINUTES: "1",
  LL2_IDLE_INTERVAL_MINUTES: "1",
});

/** One poller tick at `now` against a fake LL2 whose upcoming feed serves `page`. */
async function poll(page: unknown, now = T0) {
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname === "/2.3.0/launches/upcoming/") return Response.json(page);
    return Response.json({ detail: "Not found" }, { status: 404 });
  }) as typeof fetch;
  const report = await runTick({ db, settings, fetch: fetchFake, now: () => now, log: () => {} });
  expect(report.error, report.error).toBeUndefined();
  return report;
}

let client = 0;
type Ref = { kind: string; url: string; title: string | null; provenance: Record<string, unknown> };
/** The References the read API lists for the only Launch named `name`. */
async function referencesOf(name: string): Promise<Ref[]> {
  client++;
  const res = await exports.default.fetch("https://example.com/launches", {
    headers: { "CF-Connecting-IP": `203.0.113.${client % 250}` },
  });
  const { launches } = (await res.json()) as { launches: { name: string; references: Ref[] }[] };
  const matching = launches.filter((l) => l.name === name);
  expect(matching).toHaveLength(1);
  return matching[0].references;
}

const SPACEX = "Falcon 9 Block 5 | Starlink Group 12-7";
const OTHER = "Electron | Synthetic Payload";

beforeEach(async () => {
  const tables = ["launch_poll_state", "launch_history", "launch_previous", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("References asserted by LL2", () => {
  it("a SpaceX Launch lists its official page, Wikipedia pages for its rocket, agency, pad and program, and its pad map", async () => {
    await poll(spacex);
    const refs = (await referencesOf(SPACEX)).map(({ kind, url }) => ({ kind, url }));
    expect(refs).toEqual(
      expect.arrayContaining([
        { kind: "official", url: "https://www.spacex.com/launches/sl-12-7" },
        { kind: "wikipedia", url: "https://en.wikipedia.org/wiki/Falcon_9" },
        { kind: "official", url: "https://www.spacex.com/vehicles/falcon-9/" },
        { kind: "wikipedia", url: "https://en.wikipedia.org/wiki/Cape_Canaveral_Space_Launch_Complex_40" },
        { kind: "map", url: "https://www.google.com/maps?q=28.56194122,-80.57735736" },
        { kind: "official", url: "https://www.spacex.com/" },
        { kind: "wikipedia", url: "https://en.wikipedia.org/wiki/SpaceX" },
        { kind: "official", url: "https://www.starlink.com/" },
        { kind: "wikipedia", url: "https://en.wikipedia.org/wiki/Starlink" },
      ]),
    );
  });

  it("collapses a page asserted twice, even when the two copies differ by a trailing slash", async () => {
    await poll(spacex);
    const urls = (await referencesOf(SPACEX)).map((r) => r.url);
    // The Falcon 9 article is in `info_urls` and is the rocket's `wiki_url` (with a trailing slash);
    // the mission page is in `info_urls` twice.
    expect(urls.filter((u) => u.includes("wiki/Falcon_9"))).toEqual(["https://en.wikipedia.org/wiki/Falcon_9"]);
    expect(urls.filter((u) => u.includes("launches/sl-12-7"))).toEqual(["https://www.spacex.com/launches/sl-12-7"]);
  });

  it("does not ingest social media links", async () => {
    await poll(spacex);
    // An X post in `info_urls`, and the agency's `social_media_links`.
    const hosts = (await referencesOf(SPACEX)).map((r) => new URL(r.url).hostname);
    expect(hosts).not.toContain("x.com");
    expect(hosts).not.toContain("twitter.com");
  });

  it("skips a link that is not a web address, and keeps the rest", async () => {
    const launch = structuredClone(spacex.results[0]) as Record<string, any>;
    launch.pad.map_url = "not a url";
    launch.launch_service_provider.info_url = "javascript:alert(1)";
    await poll({ ...spacex, results: [launch] });
    const urls = (await referencesOf(SPACEX)).map((r) => r.url);
    expect(urls).not.toContain("not a url");
    expect(urls).not.toContain("javascript:alert(1)");
    expect(urls).toContain("https://en.wikipedia.org/wiki/SpaceX");
  });

  it("records in each Reference's Asserted Provenance the LL2 field it came from (the first, for a collapsed duplicate)", async () => {
    await poll(spacex);
    const refs = await referencesOf(SPACEX);
    expect(refs.map((r) => ({ url: r.url, field: r.provenance.field }))).toEqual([
      { url: "https://www.spacex.com/launches/sl-12-7", field: "info_urls" },
      { url: "https://en.wikipedia.org/wiki/Falcon_9", field: "info_urls" },
      { url: "https://www.spacex.com/vehicles/falcon-9/", field: "rocket.configuration.info_url" },
      { url: "https://en.wikipedia.org/wiki/Cape_Canaveral_Space_Launch_Complex_40", field: "pad.wiki_url" },
      { url: "https://www.google.com/maps?q=28.56194122,-80.57735736", field: "pad.map_url" },
      { url: "https://www.spacex.com/", field: "launch_service_provider.info_url" },
      { url: "https://en.wikipedia.org/wiki/SpaceX", field: "launch_service_provider.wiki_url" },
      { url: "https://www.starlink.com/", field: "program.info_url" },
      { url: "https://en.wikipedia.org/wiki/Starlink", field: "program.wiki_url" },
    ]);
    for (const r of refs) {
      expect(r.provenance).toMatchObject({
        class: "Asserted",
        agent: { kind: "source", name: "Launch Library 2" },
        sourceUrl: "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000040/",
      });
    }
  });

  it("a non-SpaceX Launch at the `normal` level lists the links its pad carries, and nothing for its rocket or agency", async () => {
    await poll(other);
    const refs = (await referencesOf(OTHER)).map(({ kind, url, title, provenance }) => ({ kind, url, title, field: provenance.field }));
    expect(refs).toEqual([
      {
        kind: "wikipedia",
        url: "https://en.wikipedia.org/wiki/Rocket_Lab_Launch_Complex_1",
        title: "Rocket Lab Launch Complex 1A",
        field: "pad.wiki_url",
      },
      {
        kind: "map",
        url: "https://www.google.com/maps?q=-39.262833,177.864469",
        title: "Rocket Lab Launch Complex 1A",
        field: "pad.map_url",
      },
    ]);
  });

  it("attaches each page once across polls, adds a page LL2 asserts later, and keeps one it stops listing", async () => {
    const MIN = 60_000;
    await poll(spacex);
    const first = await referencesOf(SPACEX);
    await poll(spacex, T0 + MIN);
    expect(await referencesOf(SPACEX)).toEqual(first);

    const later = structuredClone(spacex.results[0]) as Record<string, any>;
    later.info_urls = [
      { title: "Press kit", url: "https://www.spacex.com/press-kit-sl-12-7.pdf", type: { id: 4, name: "Press Kit" } },
    ];
    await poll({ ...spacex, results: [later] }, T0 + 2 * MIN);
    const urls = (await referencesOf(SPACEX)).map((r) => r.url);
    expect(urls).toEqual([...first.map((r) => r.url), "https://www.spacex.com/press-kit-sl-12-7.pdf"]);
  });
});
