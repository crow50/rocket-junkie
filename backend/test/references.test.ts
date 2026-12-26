// References asserted by LL2 (#10), observed through the poller and the read API. Fixtures are
// SYNTHETIC (see test/fixtures/ll2/README.md): a SpaceX Launch in the `detailed` shape, which carries
// every field References come from, and a Rocket Lab Launch in the `normal` shape we poll at. The last
// describe block uses a REAL capture (captured/lookup-detailed-9b9db235-...json) instead.
import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import {
  attach,
  listAttachments,
  liveLaunchForSource,
  recordDerivation,
  recordUnverified,
  type DerivedInput,
  type UnverifiedInput,
} from "../src/domain";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import real from "./fixtures/ll2/captured/lookup-detailed-9b9db235-8ffb-4569-b09b-0e852ad231a0.json";
import other from "./fixtures/ll2/synthetic/references-other-normal.json";
import spacex from "./fixtures/ll2/synthetic/references-spacex-detailed.json";

const db = env.DB;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const MIN = 60_000;
const BASE_ENV = {
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  LL2_CALLS_PER_HOUR: "10000",
  LL2_HOT_INTERVAL_MINUTES: "1",
  LL2_IDLE_INTERVAL_MINUTES: "1",
};

/** One poller tick at `now` against a fake LL2 whose upcoming feed serves `page`. */
async function poll(page: unknown, now = T0, vars: Record<string, string> = {}) {
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname === "/2.3.0/launches/upcoming/") return Response.json(page);
    return Response.json({ detail: "Not found" }, { status: 404 });
  }) as typeof fetch;
  const settings = parseSettings({ ...BASE_ENV, ...vars });
  const report = await runTick({ db, settings, fetch: fetchFake, now: () => now, log: () => {} });
  expect(report.error, report.error).toBeUndefined();
  return report;
}

type Launch = Record<string, any>;
/** A copy of the SpaceX Launch, changed by `change`, as a page. */
function page(change: (l: Launch) => void = () => {}) {
  const launch = structuredClone(spacex.results[0]) as Launch;
  change(launch);
  return { ...spacex, results: [launch] };
}
/** An `info_urls` entry of the given LL2 type. */
const info = (url: string, type = "Official Page", title = "A page") => ({ url, title, type: { id: 1, name: type } });

let client = 0;
type Ref = {
  id: string;
  url: string;
  title: string | null;
  kind: string | null;
  about: string | null;
  aboutName: string | null;
  provenance: { fields: string[] } & Record<string, unknown>;
};
async function get(path: string) {
  client++;
  const res = await exports.default.fetch(`https://example.com${path}`, {
    headers: { "CF-Connecting-IP": `203.0.113.${client % 250}` },
  });
  return res.json() as Promise<any>;
}
/** The References the read API lists for the only Launch named `name`. */
async function referencesOf(name: string): Promise<Ref[]> {
  const { launches } = (await get("/launches")) as { launches: { name: string; references: Ref[] }[] };
  const matching = launches.filter((l) => l.name === name);
  expect(matching).toHaveLength(1);
  return matching[0].references;
}
const urlsOf = async (name = SPACEX) => (await referencesOf(name)).map((r) => r.url);

const SPACEX = "Falcon 9 Block 5 | Starlink Group 12-7";
const OTHER = "Electron | Synthetic Payload";
const SPACEX_ID = "00000000-0000-4000-8000-000000000040";

const MISSION = "https://www.spacex.com/launches/sl-12-7";
const STARLINK = "https://www.starlink.com";
const VEHICLE = "https://www.spacex.com/vehicles/falcon-9/";
const FALCON_WIKI = "https://en.wikipedia.org/wiki/Falcon_9";
const PAD_WIKI = "https://en.wikipedia.org/wiki/Cape_Canaveral_Space_Launch_Complex_40";
const PAD_MAP = "https://www.google.com/maps?q=28.56194122,-80.57735736";
const AGENCY = "https://www.spacex.com/";
const AGENCY_WIKI = "https://en.wikipedia.org/wiki/SpaceX";
const STARLINK_WIKI = "https://en.wikipedia.org/wiki/Starlink";
const ALL = [MISSION, STARLINK, VEHICLE, FALCON_WIKI, PAD_WIKI, PAD_MAP, AGENCY, AGENCY_WIKI, STARLINK_WIKI];
const without = (...urls: string[]) => ALL.filter((u) => !urls.includes(u));

beforeEach(async () => {
  const tables = ["launch_timeline", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact",
    "launch", "pad", "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent",
    "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("References asserted by LL2", () => {
  it("lists a SpaceX Launch's pages, each with its type, what it is about and every field it came from", async () => {
    await poll(spacex);
    const refs = await referencesOf(SPACEX);
    expect(
      refs.map((r) => [r.url, r.kind, r.about, r.aboutName, r.title, r.provenance.fields]),
    ).toEqual([
      [MISSION, "official", "launch", SPACEX, "Starlink Mission", ["info_urls"]],
      // On the Launch's list and the program's page, up to a trailing slash: about the program.
      [STARLINK, "official", "program", "Starlink", "Starlink", ["info_urls", "program.info_url"]],
      [VEHICLE, "official", "rocket", "Falcon 9 Block 5", null, ["rocket.configuration.info_url"]],
      [FALCON_WIKI, "wikipedia", "rocket", "Falcon 9 Block 5", null, ["rocket.configuration.wiki_url"]],
      [PAD_WIKI, "wikipedia", "pad", "Space Launch Complex 40", null, ["pad.wiki_url"]],
      [PAD_MAP, "map", "pad", "Space Launch Complex 40", null, ["pad.map_url"]],
      [AGENCY, "official", "agency", "SpaceX", null, ["launch_service_provider.info_url"]],
      [AGENCY_WIKI, "wikipedia", "agency", "SpaceX", null, ["launch_service_provider.wiki_url"]],
      [STARLINK_WIKI, "wikipedia", "program", "Starlink", null, ["program.wiki_url"]],
    ]);
    for (const r of refs) {
      expect(r.id).toMatch(/^\d+$/);
      expect(r.provenance).toMatchObject({
        class: "Asserted",
        agent: { kind: "source", name: "Launch Library 2" },
        method: "ll2-sweep",
        sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${SPACEX_ID}/`,
      });
    }
    expect((await get(`/launches/${(await liveLaunchForSource(db, SPACEX_ID))!.item.id}`)).launch.references).toEqual(refs);
  });

  it("lists a non-SpaceX Launch's pages at the `normal` level, from whichever objects carry them", async () => {
    await poll(other);
    const summary = async () => (await referencesOf(OTHER)).map((r) => [r.kind, r.about, r.url]);
    const pad = [
      ["wikipedia", "pad", "https://en.wikipedia.org/wiki/Rocket_Lab_Launch_Complex_1"],
      ["map", "pad", "https://www.google.com/maps?q=-39.262833,177.864469"],
    ];
    expect(await summary()).toEqual(pad);

    const fuller = structuredClone(other.results[0]) as Launch;
    fuller.rocket.configuration.wiki_url = "https://en.wikipedia.org/wiki/Rocket_Lab_Electron";
    fuller.launch_service_provider.info_url = "https://www.rocketlabusa.com/";
    await poll({ ...other, results: [fuller] }, T0 + MIN);
    expect(await summary()).toEqual([
      ...pad,
      ["wikipedia", "rocket", "https://en.wikipedia.org/wiki/Rocket_Lab_Electron"],
      ["official", "agency", "https://www.rocketlabusa.com/"],
    ]);
  });

  it("keeps only allowed `info_urls` types, never social media or anything but https, and counts what it drops", async () => {
    expect((await poll(spacex)).counts).toMatchObject({ linksUnlistedType: 2, linksSocial: 0, linksNotHttps: 0 });
    await db.prepare("DELETE FROM attachment_field").run();
    await db.prepare("DELETE FROM attachment").run();

    const report = await poll(
      page((l) => {
        l.info_urls = [
          info("https://www.spacex.com/press-kit.pdf", "Press Kit"),
          info("https://x.com/SpaceX/status/1"),
          info("https://mobile.twitter.com/SpaceX"),
          { url: "https://example.org/untyped", title: "No type" },
        ];
        l.pad.map_url = "http://maps.example.org/pad";
        l.launch_service_provider.info_url = "javascript:alert(1)";
        l.launch_service_provider.wiki_url = "not a url";
        l.rocket.configuration.wiki_url = "";
      }),
      T0 + MIN,
    );
    expect(report.counts).toMatchObject({ linksUnlistedType: 2, linksSocial: 2, linksNotHttps: 3 });
    expect(await urlsOf()).toEqual([VEHICLE, PAD_WIKI, "https://www.starlink.com/", STARLINK_WIKI]);
  });

  it("takes the allowed `info_urls` types and the social hosts from settings", async () => {
    await poll(spacex, T0, {
      LL2_REFERENCE_LINK_TYPES: "Official Page, Wikipedia",
      REFERENCE_SOCIAL_HOSTS: "starlink.com",
    });
    const refs = await referencesOf(SPACEX);
    expect(refs.map((r) => r.url).sort()).toEqual(without(STARLINK).sort());
    expect(refs.find((r) => r.url === FALCON_WIKI)).toMatchObject({
      about: "rocket",
      kind: "wikipedia",
      provenance: { fields: ["info_urls", "rocket.configuration.wiki_url"] },
    });
  });

  it("types a page by the field it is in, keeps pages apart that differ by a fragment, and falls back to the rocket's short name", async () => {
    await poll(
      page((l) => {
        l.info_urls = [info("https://en.wikipedia.org/wiki/Starlink#a"), info("https://en.wikipedia.org/wiki/Starlink#b")];
        l.program = [];
        l.rocket.configuration.full_name = "";
      }),
    );
    const refs = await referencesOf(SPACEX);
    expect(refs.slice(0, 2).map((r) => [r.url.slice(-2), r.kind])).toEqual([["#a", "official"], ["#b", "official"]]);
    expect(refs.find((r) => r.url === VEHICLE)!.aboutName).toBe("Falcon 9");
  });

  it("changes nothing when a response is replayed", async () => {
    await poll(spacex);
    const first = await referencesOf(SPACEX);
    const rows = () => db.prepare("SELECT COUNT(*) AS n FROM prov_activity").first<{ n: number }>();
    const before = await rows();
    await poll(spacex, T0 + MIN);
    expect(await referencesOf(SPACEX)).toEqual(first);
    expect(await rows()).toEqual(before);
  });

  it("records a field a later response adds, without repeating the Reference or undoing it on a lighter one", async () => {
    const light = page((l) => {
      l.response_mode = "normal";
      delete l.info_urls;
    });
    await poll(light);
    const before = (await referencesOf(SPACEX)).find((r) => r.about === "program" && r.kind === "official")!;
    expect(before).toMatchObject({ title: null, provenance: { fields: ["program.info_url"] } });

    await poll(spacex, T0 + MIN);
    const after = (await referencesOf(SPACEX)).find((r) => r.id === before.id)!;
    expect(after).toMatchObject({
      about: "program",
      title: "Starlink",
      provenance: { fields: ["info_urls", "program.info_url"] },
    });

    await poll(light, T0 + 2 * MIN);
    expect((await referencesOf(SPACEX)).find((r) => r.id === before.id)).toEqual(after);
  });
});

describe("withdrawal", () => {
  const newMap = "https://www.google.com/maps?q=28.6,-80.6";

  it("withdraws, without deleting, a page a `detailed` response no longer lists, and lists it again if it returns", async () => {
    await poll(spacex);
    await poll(page((l) => (l.pad.map_url = newMap)), T0 + MIN);
    expect(await urlsOf()).toEqual([...without(PAD_MAP), newMap]);

    const launch = (await liveLaunchForSource(db, SPACEX_ID))!.item.id;
    const all = await listAttachments(db, { type: "launch", id: launch }, { includeWithdrawn: true });
    expect(all.filter((a) => a.withdrawn).map((a) => (a.item.item as { url: string }).url)).toEqual([PAD_MAP]);

    await poll(spacex, T0 + 2 * MIN);
    expect(await urlsOf()).toEqual([...without(PAD_MAP), PAD_MAP]);
  });

  it("withdraws a page of an emptied field or list, and one from two fields only once neither lists it", async () => {
    await poll(spacex);
    await poll(page((l) => (l.info_urls = [])), T0 + MIN);
    // The program still lists STARLINK.
    expect(await urlsOf()).toEqual(without(MISSION));

    await poll(
      page((l) => {
        l.info_urls = [];
        l.program = [];
        l.pad.wiki_url = null;
      }),
      T0 + 2 * MIN,
    );
    expect(await urlsOf()).toEqual(without(MISSION, STARLINK, STARLINK_WIKI, PAD_WIKI));
  });

  it("never withdraws on a `normal` response", async () => {
    await poll(spacex);
    await poll(
      page((l) => {
        l.response_mode = "normal";
        l.info_urls = [];
        l.program = [];
        l.pad.map_url = null;
      }),
      T0 + MIN,
    );
    expect(await urlsOf()).toEqual(ALL);
  });

  it("never withdraws what an absent object, list or field would have said", async () => {
    await poll(spacex);
    await poll(
      page((l) => {
        delete l.info_urls;
        delete l.program;
        l.pad = null;
        delete l.launch_service_provider.info_url;
        delete l.launch_service_provider.wiki_url;
        l.rocket = null;
      }),
      T0 + MIN,
    );
    expect(await urlsOf()).toEqual(ALL);
  });

  it("leaves alone what LL2 did not attach, and is not blocked by an Unverified attachment of the same page", async () => {
    await poll(page((l) => (l.pad.wiki_url = null)));
    const launch = (await liveLaunchForSource(db, SPACEX_ID))!;
    const subject = { type: "launch", id: launch.item.id } as const;
    const guess: UnverifiedInput = { class: "Unverified", source: "web search", method: "search", retrievedAt: "2026-12-10T12:00:00.000Z" };
    const found = await recordUnverified(db, { type: "reference", url: PAD_WIKI }, guess);
    await attach(db, subject, { type: "reference", id: found.id }, guess);
    const rule: DerivedInput = {
      class: "Derived", rule: "page-match", ruleVersion: "1", derivedFrom: [launch.entityId],
      method: "title", retrievedAt: "2026-12-10T12:00:00.000Z",
    };
    const matched = await recordDerivation(db, { type: "reference", url: "https://example.org/matched" }, rule);
    await attach(db, subject, { type: "reference", id: matched.id }, rule);

    await poll(spacex, T0 + MIN);
    const refs = await referencesOf(SPACEX);
    expect(refs.find((r) => r.url === PAD_WIKI)).toMatchObject({ provenance: { class: "Asserted" } });
    expect(refs.map((r) => r.url)).toContain("https://example.org/matched");
  });
});

describe("References and scrubs", () => {
  it("leaves a scrubbed try's References as they were, and gives the next try the current ones", async () => {
    await poll(spacex);
    const scrubbedId = (await liveLaunchForSource(db, SPACEX_ID))!.item.id;
    const newMap = "https://www.google.com/maps?q=28.6,-80.6";
    const moved = (net: string, precision: string) =>
      page((l) => {
        l.net = l.window_start = l.window_end = net;
        l.net_precision = { id: 1, name: precision };
        l.pad.map_url = newMap;
      });
    const scrubbedUrls = async () =>
      ((await get(`/launches/${scrubbedId}`)).launch.references as Ref[]).map((r) => r.url);

    // Under way, then moved to no target we keep: the next try waits, and nothing changes.
    const underWay = Date.parse("2026-12-12T02:00:00Z");
    await poll(moved("2027-12-31T00:00:00Z", "Year"), underWay);
    expect((await get(`/launches/${scrubbedId}`)).launch.scrub).not.toBeNull();
    expect(await scrubbedUrls()).toEqual(ALL);

    await poll(moved("2026-12-13T03:15:00Z", "Minute"), underWay + MIN);
    expect((await liveLaunchForSource(db, SPACEX_ID))!.item.id).not.toBe(scrubbedId);
    expect(await urlsOf()).toContain(newMap);
    expect(await urlsOf()).not.toContain(PAD_MAP);
    expect(await scrubbedUrls()).toEqual(ALL);
  });
});

// A REAL `detailed` capture of Falcon 9 Block 5 | Amazon Leo (LF-04), taken 2026-12-19 (#10). Fed to the
// poller as a one-Launch page, which is the shape a detailed lookup's Launch reaches the normalizer in.
describe("References from a real capture", () => {
  const REAL = "Falcon 9 Block 5 | Amazon Leo (LF-04)";
  it("lists the pages the real Launch carries, each by the field it came from", async () => {
    await poll({ count: 1, next: null, previous: null, results: [real] }, Date.parse("2026-12-19T18:00:00Z"));
    const refs = await referencesOf(REAL);
    expect(refs.map((r) => [r.url, r.kind, r.about, r.provenance.fields])).toEqual([
      ["https://www.spacex.com/launches/lf-04", "official", "launch", ["info_urls"]],
      ["https://www.spacex.com/vehicles/falcon-9/", "official", "rocket", ["rocket.configuration.info_url"]],
      ["https://en.wikipedia.org/wiki/Falcon_9", "wikipedia", "rocket", ["rocket.configuration.wiki_url"]],
      ["https://en.wikipedia.org/wiki/Cape_Canaveral_Air_Force_Station_Space_Launch_Complex_40", "wikipedia", "pad", ["pad.wiki_url"]],
      ["https://www.google.com/maps?q=28.56194122,-80.57735736", "map", "pad", ["pad.map_url"]],
      ["https://www.spacex.com/", "official", "agency", ["launch_service_provider.info_url"]],
      ["https://en.wikipedia.org/wiki/SpaceX", "wikipedia", "agency", ["launch_service_provider.wiki_url"]],
      // LL2 has this program's two fields the wrong way round: info_url holds the Wikipedia article and
      // wiki_url holds Amazon's page. The field decides the type (#10), so they are typed as the fields say.
      ["https://en.wikipedia.org/wiki/Kuiper_Systems", "official", "program", ["program.info_url"]],
      ["https://aboutamazon.com/what-we-do/devices-services/project-kuiper", "wikipedia", "program", ["program.wiki_url"]],
    ]);
  });
});
