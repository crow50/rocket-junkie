import { describe, expect, it } from "vitest";
import { eventNames, judge, matchAll, missionNames, normalize, pickSizes, type Name } from "../src/imagery/match";
import { readItem } from "../src/imagery/nasa";
import { isDue, nextPoint, searchPoints } from "../src/imagery/refresh";
import real from "./fixtures/nasa/real-items.json";

// The rule that attaches a picture from NASA's library to a Launch or Event (#31). The items are REAL captures of 2026-12-26
// (test/fixtures/nasa/README.md); the names and times they are tried against are SYNTHETIC and labelled.

const items = real.collection.items.map((i) => readItem(i)!);
const byId = (id: string) => items.find((i) => i.nasaId === id)!;
const FLAG = byId("KSC-20260929-PH-JLS01_0211");
const FRR = byId("KSC-20260925-PH-KLS01_0022");
const SPACEX = byId("KSC-20261129-PH-SPX01_0001");
const NORTHROP = byId("KSC-20261129-PH-NRG01_0001");
const NO_CREDIT = byId("KSC-20250724-PH-CSH02-0028");
const VIDEO = items.find((i) => i.mediaType === "video")!;
const WINDOW = { beforeDays: 60, afterDays: 14 };
// SYNTHETIC: Crew-13's Target time, a day and a bit after the flag raising.
const LIFTOFF = Date.parse("2026-10-01T15:10:00Z");
const name = (text: string, form: Name["form"] = "mission-name"): Name[] => [{ text, form }];

describe("reading the library's items", () => {
  it("reads the real items, with the credit, keywords, date and sizes the rule needs", () => {
    expect(items).toHaveLength(6);
    expect(FLAG).toMatchObject({ mediaType: "image", photographer: "NASA/Jonathan Shaban", keywords: ["Crew-13"], date: "2026-09-29T00:00:00.000Z", center: "KSC" });
    expect(FLAG.links.some((l) => l.width === 1920 && l.height === 1280)).toBe(true);
    expect(NO_CREDIT.photographer).toBeNull();
  });

  it("leaves out an item that cannot be read, and reads nothing it is not given", () => {
    expect(readItem(null)).toBeNull();
    expect(readItem({ data: [{ nasa_id: "x", title: "t", media_type: "image", date_created: "not a date" }] })).toBeNull();
    expect(readItem({ data: [] })).toBeNull();
  });
});

describe("normalising", () => {
  it("drops case, spaces, hyphens and punctuation", () => {
    expect(normalize("Metop-SG B1")).toBe(normalize("Metop-SGB1"));
    expect(normalize("Crew-13")).toBe("crew13");
    expect(normalize("  CREW 13. ")).toBe("crew13");
  });
});

describe("the names a Launch or Event is looked up by", () => {
  it("tries a mission name in full, with a trailing parenthesis removed, and as the text inside it", () => {
    expect(missionNames("Amazon Leo (LF-04)").map((n) => [n.text, n.form])).toEqual([
      ["Amazon Leo (LF-04)", "mission-name"],
      ["Amazon Leo", "mission-name-without-parenthesis"],
      ["LF-04", "mission-name-parenthesis-text"],
    ]);
    expect(missionNames("Starlink Group 31-3 (Starship Flight 16)").map((n) => n.text)).toEqual([
      "Starlink Group 31-3 (Starship Flight 16)",
      "Starlink Group 31-3",
      "Starship Flight 16",
    ]);
    expect(missionNames("Crew-13").map((n) => n.text)).toEqual(["Crew-13"]);
  });

  it("has no name for no mission, and drops names too short to stand for one thing", () => {
    expect(missionNames(null)).toEqual([]);
    expect(missionNames("  ")).toEqual([]);
    expect(missionNames("Test (A1)").map((n) => n.text)).toEqual(["Test (A1)", "Test"]);
  });

  it("gives an Event its own name, then the missions of the Launches it is about", () => {
    expect(eventNames("Crew-13 Docking", ["Crew-13", "Cygnus NG-25 (CRS-25)"]).map((n) => [n.text, n.form])).toEqual([
      ["Crew-13 Docking", "event-name"],
      ["Crew-13", "related-mission-name"],
      ["Cygnus NG-25 (CRS-25)", "related-mission-name"],
      ["Cygnus NG-25", "related-mission-name-without-parenthesis"],
      ["CRS-25", "related-mission-name-parenthesis-text"],
    ]);
  });
});

describe("the matching rule, on real items", () => {
  it("attaches a NASA-credited image whose keyword equals the mission name, in the window", () => {
    const verdict = judge(FLAG, name("Crew-13"), LIFTOFF, WINDOW);
    expect(verdict).toMatchObject({
      match: { keyword: "Crew-13", name: "Crew-13", nameForm: "mission-name", credit: "NASA/Jonathan Shaban", windowStart: "2026-08-02T15:10:00.000Z", windowEnd: "2026-10-15T15:10:00.000Z", anchor: "2026-10-01T15:10:00.000Z" },
    });
  });

  it("matches by the normalised name: the library says Crew-13, the Launch says Crew 13 or CREW13", () => {
    for (const text of ["Crew 13", "CREW13", "crew-13"]) expect("match" in judge(FLAG, name(text), LIFTOFF, WINDOW), text).toBe(true);
  });

  it("matches the name inside a parenthesis, and the name with one removed", () => {
    // SYNTHETIC mission names around the real keyword.
    for (const mission of ["Dragon Mission (Crew-13)", "Crew-13 (Dragon Endeavour)"]) {
      expect(matchAll([FLAG], missionNames(mission), LIFTOFF, WINDOW, 12), mission).toHaveLength(1);
    }
    expect(matchAll([FLAG], missionNames("Dragon Mission (Crew-13)"), LIFTOFF, WINDOW, 12)[0].nameForm).toBe("mission-name-parenthesis-text");
    expect(matchAll([FLAG], missionNames("Crew-13 (Dragon Endeavour)"), LIFTOFF, WINDOW, 12)[0].nameForm).toBe("mission-name-without-parenthesis");
  });

  it("matches an Event by its own name, and by the mission name of a Launch it is about", () => {
    // SYNTHETIC Event names.
    expect(matchAll([FLAG], eventNames("Crew-13", []), LIFTOFF, WINDOW, 12)[0].nameForm).toBe("event-name");
    expect(matchAll([FLAG], eventNames("Crew-13 Arrival at the Station", ["Crew-13"]), LIFTOFF, WINDOW, 12)[0].nameForm).toBe("related-mission-name");
  });

  it("leaves out an image credited to others (SpaceX, Northrop Grumman)", () => {
    expect(judge(SPACEX, name("NG-25"), Date.parse("2026-11-29T12:00:00Z"), WINDOW)).toEqual({ excluded: "credit" });
    expect(judge(NORTHROP, name("CRS-25"), Date.parse("2026-11-29T12:00:00Z"), WINDOW)).toEqual({ excluded: "credit" });
  });

  it("leaves out an image with no photographer: it cannot be credited", () => {
    expect(judge(NO_CREDIT, name("Artemis II"), Date.parse("2025-07-30T12:00:00Z"), WINDOW)).toEqual({ excluded: "credit" });
  });

  it("leaves out a video, though its credit and keyword match", () => {
    expect(VIDEO.photographer).toBe("NASA/Cory S Huston");
    expect(judge(VIDEO, name("Crew-13"), LIFTOFF, WINDOW)).toEqual({ excluded: "media-type" });
  });

  it("leaves out an image outside the window, and one whose keyword is not the name", () => {
    // SYNTHETIC: a Launch five months later than the picture, and one with a different name.
    expect(judge(FLAG, name("Crew-13"), Date.parse("2027-03-01T00:00:00Z"), WINDOW)).toEqual({ excluded: "date" });
    expect(judge(FLAG, name("Crew-14"), LIFTOFF, WINDOW)).toEqual({ excluded: "keyword" });
    // A name that only contains the keyword does not equal it.
    expect(judge(FLAG, name("Crew-13 Dragon"), LIFTOFF, WINDOW)).toEqual({ excluded: "keyword" });
  });

  it("keeps the window's two ends: 60 days before and 14 days after, to the millisecond", () => {
    const picture = Date.parse(FLAG.date);
    const day = 86_400_000;
    expect("match" in judge(FLAG, name("Crew-13"), picture + 60 * day, WINDOW)).toBe(true);
    expect("match" in judge(FLAG, name("Crew-13"), picture + 60 * day + 1, WINDOW)).toBe(false);
    expect("match" in judge(FLAG, name("Crew-13"), picture - 14 * day, WINDOW)).toBe(true);
    expect("match" in judge(FLAG, name("Crew-13"), picture - 14 * day - 1, WINDOW)).toBe(false);
  });

  it("is the same whenever it is run, newest first, each picture once, and at most the cap", () => {
    const all = matchAll([FRR, FLAG, FLAG, SPACEX, VIDEO, NO_CREDIT], name("Crew-13"), LIFTOFF, WINDOW, 12);
    expect(all.map((m) => m.item.nasaId)).toEqual([FLAG.nasaId, FRR.nasaId]);
    expect(matchAll([FRR, FLAG], name("Crew-13"), LIFTOFF, WINDOW, 1).map((m) => m.item.nasaId)).toEqual([FLAG.nasaId]);
  });
});

describe("the sizes that are kept", () => {
  it("keeps the preview as the thumbnail and the large size, never the original", () => {
    const sizes = pickSizes(FLAG.links)!;
    expect(sizes.thumbnail.href).toMatch(/~thumb\.jpg$/);
    expect(sizes.image).toMatchObject({ width: 1920, height: 1280 });
    expect(sizes.image.href).toMatch(/~large\.jpg$/);
    expect(FLAG.links.some((l) => l.width === 8192)).toBe(true);
  });

  it("keeps only https pictures on NASA's own hosts", () => {
    const link = (href: string) => ({ href, rel: "preview", width: 640, height: 426 });
    expect(pickSizes([link("http://images-assets.nasa.gov/a.jpg")])).toBeNull();
    expect(pickSizes([link("https://example.org/a.jpg")])).toBeNull();
    expect(pickSizes([link("https://images-assets.nasa.gov/a/a~thumb.jpg")])).not.toBeNull();
  });
});

describe("when a Launch or Event is searched", () => {
  const s = { horizonDays: 14, leadHours: 24, afterDays: 7 };
  const DAY = 86_400_000;
  const T = LIFTOFF;

  it("has a point when the time comes within 14 days, one 24 hours before, and one a day for 7 days after", () => {
    expect(searchPoints(T, s)).toEqual([T - 14 * DAY, T - DAY, ...[1, 2, 3, 4, 5, 6, 7].map((d) => T + d * DAY)]);
  });

  it("is due once at each point, and not before the first", () => {
    expect(isDue(T, null, T - 15 * DAY, s)).toBe(false);
    expect(isDue(T, null, T - 13 * DAY, s)).toBe(true);
    // Searched on entering the horizon: nothing more until 24 hours before.
    expect(isDue(T, T - 13 * DAY, T - 2 * DAY, s)).toBe(false);
    expect(isDue(T, T - 13 * DAY, T - DAY + 1, s)).toBe(true);
    expect(isDue(T, T - DAY + 1, T, s)).toBe(false);
    expect(isDue(T, T - DAY + 1, T + DAY, s)).toBe(true);
    // Last point a week after, and then no more.
    expect(isDue(T, T + 7 * DAY, T + 20 * DAY, s)).toBe(false);
  });

  it("finds the next point", () => {
    expect(nextPoint(T, T - 20 * DAY, s)).toBe(T - 14 * DAY);
    expect(nextPoint(T, T + 3 * DAY + 5, s)).toBe(T + 4 * DAY);
    expect(nextPoint(T, T + 8 * DAY, s)).toBeNull();
  });
});
