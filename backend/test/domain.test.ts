import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { D1Meter, meterD1 } from "../src/d1-meter";
import {
  activeLaunchesForSources,
  applyLaunchUpdate,
  attach,
  createLaunchRetry,
  getItem,
  getLaunchHistory,
  getPreviousChain,
  listAttachments,
  listFacts,
  liveLaunchForSource,
  padForSource,
  recordAssertion,
  recordDerivation,
  recordInferredFact,
  recordScrubFact,
  recordUnverified,
  setPreviousLaunch,
  syncAssertedStreams,
  updateLaunch,
  updatePad,
  upsertPad,
  type AssertedInput,
  type DerivedInput,
  type UnverifiedInput,
} from "../src/domain";

const db = env.DB;

const asserted = (over: Partial<AssertedInput> = {}): AssertedInput => ({
  class: "Asserted",
  source: "Launch Library 2",
  method: "poll",
  retrievedAt: "2026-12-01T10:00:00Z",
  sourceUrl: "https://ll.thespacedevs.com/2.3.0/launches/abc/",
  ...over,
});

const derived = (derivedFrom: number[], over: Partial<DerivedInput> = {}): DerivedInput => ({
  class: "Derived",
  rule: "stream-match",
  ruleVersion: "1",
  derivedFrom,
  method: "rule",
  retrievedAt: "2026-12-01T11:00:00Z",
  ...over,
});

const unverified = (over: Partial<UnverifiedInput> = {}): UnverifiedInput => ({
  class: "Unverified",
  source: "YouTube search",
  method: "search",
  retrievedAt: "2026-12-01T10:30:00Z",
  ...over,
});

async function newLaunch(over: Record<string, unknown> = {}, prov = asserted()) {
  return recordAssertion(
    db,
    {
      type: "launch",
      name: "Starship Flight 12",
      targetTime: "2026-12-20T14:00:00Z",
      targetTimePrecision: "Minute",
      status: "Go",
      sourceId: crypto.randomUUID(),
      ...over,
    },
    prov,
  );
}

describe("asserted items", () => {
  it("round-trip with their Provenance", async () => {
    const pad = await recordAssertion(
      db,
      { type: "pad", name: "Starbase OLM-A", latitude: 25.99, longitude: -97.15, sourceId: "pad-1" },
      asserted(),
    );
    const { id } = await newLaunch({ padId: pad.id, sourceId: "ll2-1" });

    const got = await getItem(db, "launch", id);
    expect(got?.item).toEqual({
      id,
      name: "Starship Flight 12",
      targetTime: "2026-12-20T14:00:00Z",
      targetTimePrecision: "Minute",
      status: "Go",
      padId: pad.id,
      sourceId: "ll2-1",
      statusSourceId: null,
      statusAbbrev: null,
      windowStart: null,
      windowEnd: null,
      rocketName: null,
      agencyName: null,
      agencySourceId: null,
      missionName: null,
      missionDescription: null,
      webcastLive: null,
    });
    expect(got?.provenance).toMatchObject({
      class: "Asserted",
      agent: { kind: "source", name: "Launch Library 2" },
      retrievedAt: "2026-12-01T10:00:00Z",
      method: "poll",
      sourceUrl: "https://ll.thespacedevs.com/2.3.0/launches/abc/",
      derivedFrom: [],
    });

    const gotPad = await getItem(db, "pad", pad.id);
    expect(gotPad?.item).toMatchObject({ name: "Starbase OLM-A", latitude: 25.99, longitude: -97.15 });
  });

  it("leaves fields that do not apply absent and stores precision as given", async () => {
    const { id } = await recordAssertion(
      db,
      { type: "launch", name: "Someday", targetTime: "2027-01-01T00:00:00Z", targetTimePrecision: "Quarter" },
      asserted(),
    );
    const got = await getItem(db, "launch", id);
    expect(got?.item).toMatchObject({
      targetTimePrecision: "Quarter",
      status: null,
      padId: null,
      sourceId: null,
    });
  });

  it("rejects a Launch whose Pad does not exist", async () => {
    await expect(newLaunch({ padId: 999999 })).rejects.toThrow(/pad/i);
  });
});

describe("derived items", () => {
  it("link back to the assertions they came from and name rule and version", async () => {
    const launch = await newLaunch();
    const stream = await recordDerivation(
      db,
      { type: "stream", url: "https://youtube.com/watch?v=1", title: "Live" },
      derived([launch.entityId], { ruleVersion: "3" }),
    );
    const got = await getItem(db, "stream", stream.id);
    expect(got?.provenance).toMatchObject({
      class: "Derived",
      agent: { kind: "rule", name: "stream-match", version: "3" },
      derivedFrom: [launch.entityId],
    });
  });

  it("rejects a derivation from an entity that does not exist", async () => {
    await expect(
      recordDerivation(db, { type: "stream", url: "https://x" }, derived([424242])),
    ).rejects.toThrow(/derived from/i);
  });

  it("rejects a derivation with no sources", async () => {
    await expect(
      recordDerivation(db, { type: "stream", url: "https://x" }, derived([])),
    ).rejects.toThrow(/at least one/i);
  });
});

describe("Unverified items", () => {
  it("can be recorded, are excluded from default reads, included on request", async () => {
    const s = await recordUnverified(db, { type: "stream", url: "https://youtube.com/watch?v=u" }, unverified());
    expect(await getItem(db, "stream", s.id)).toBeNull();
    const got = await getItem(db, "stream", s.id, { includeUnverified: true });
    expect(got?.provenance.class).toBe("Unverified");
  });

  it("a later Derived match adds a new record and leaves the first class unchanged", async () => {
    const launch = await newLaunch();
    const url = "https://youtube.com/watch?v=match";
    const first = await recordUnverified(db, { type: "stream", url }, unverified());
    await attach(db, { type: "launch", id: launch.id }, { type: "stream", id: first.id }, unverified());

    const second = await recordDerivation(db, { type: "stream", url }, derived([launch.entityId]));
    expect(second.id).not.toBe(first.id);
    await attach(
      db,
      { type: "launch", id: launch.id },
      { type: "stream", id: second.id },
      derived([launch.entityId]),
    );

    const firstAgain = await getItem(db, "stream", first.id, { includeUnverified: true });
    expect(firstAgain?.provenance.class).toBe("Unverified");

    const shown = await listAttachments(db, { type: "launch", id: launch.id });
    expect(shown).toHaveLength(1);
    expect(shown[0].item.id).toBe(second.id);
    expect(shown[0].provenance.class).toBe("Derived");

    const all = await listAttachments(db, { type: "launch", id: launch.id }, { includeUnverified: true });
    expect(all).toHaveLength(2);
  });
});

describe("attachments", () => {
  it("attach a Stream and a Reference to a Launch, each with its own Provenance", async () => {
    const launch = await newLaunch();
    const stream = await recordAssertion(db, { type: "stream", url: "https://youtube.com/watch?v=s" }, asserted());
    const ref = await recordAssertion(
      db,
      { type: "reference", url: "https://en.wikipedia.org/wiki/Starship", title: "Wikipedia" },
      asserted(),
    );
    const subject = { type: "launch", id: launch.id } as const;
    await attach(db, subject, { type: "stream", id: stream.id }, derived([launch.entityId], { method: "channel+window+mission" }));
    await attach(db, subject, { type: "reference", id: ref.id }, asserted({ method: "info_url" }));

    const list = await listAttachments(db, subject);
    expect(list).toHaveLength(2);
    const s = list.find((a) => a.item.type === "stream")!;
    expect(s.provenance).toMatchObject({
      class: "Derived",
      agent: { kind: "rule", name: "stream-match" },
      method: "channel+window+mission",
    });
    expect(s.item.item).toMatchObject({ url: "https://youtube.com/watch?v=s" });
    const r = list.find((a) => a.item.type === "reference")!;
    expect(r.provenance).toMatchObject({ class: "Asserted", method: "info_url" });
  });

  it("are rejected when the subject does not exist", async () => {
    const stream = await recordAssertion(db, { type: "stream", url: "https://x" }, asserted());
    await expect(
      attach(db, { type: "launch", id: 999999 }, { type: "stream", id: stream.id }, asserted()),
    ).rejects.toThrow(/subject/i);
  });

  it("are rejected when the attached item does not exist", async () => {
    const launch = await newLaunch();
    await expect(
      attach(db, { type: "launch", id: launch.id }, { type: "reference", id: 999999 }, asserted()),
    ).rejects.toThrow(/reference/i);
  });
});

describe("inferred facts", () => {
  it("are recorded as Derived, linked to source assertions, and read back with Provenance", async () => {
    const launch = await newLaunch();
    const fact = await recordInferredFact(
      db,
      { type: "launch", id: launch.id },
      { key: "status", value: "Scrubbed" },
      derived([launch.entityId], { rule: "scrub-inference", ruleVersion: "2" }),
    );
    expect(fact.id).toBeGreaterThan(0);
    const facts = await listFacts(db, { type: "launch", id: launch.id });
    expect(facts).toHaveLength(1);
    expect(facts[0].item).toMatchObject({ key: "status", value: "Scrubbed" });
    expect(facts[0].provenance).toMatchObject({
      class: "Derived",
      agent: { kind: "rule", name: "scrub-inference", version: "2" },
      derivedFrom: [launch.entityId],
    });
  });

  it("are rejected for a subject that does not exist", async () => {
    const launch = await newLaunch();
    await expect(
      recordInferredFact(db, { type: "launch", id: 999999 }, { key: "status", value: "Scrubbed" }, derived([launch.entityId])),
    ).rejects.toThrow(/subject/i);
  });
});

describe("previous Launch", () => {
  it("lets a Launch point to its previous Launch and reads the chain back to the first", async () => {
    const a = await newLaunch({ name: "Try 1", status: "Scrubbed" });
    const b = await newLaunch({ name: "Try 2", status: "Scrubbed" });
    const c = await newLaunch({ name: "Try 3" });
    await setPreviousLaunch(db, b.id, a.id, derived([a.entityId], { rule: "scrub-inference" }));
    await setPreviousLaunch(db, c.id, b.id, derived([b.entityId], { rule: "scrub-inference" }));

    const chain = await getPreviousChain(db, c.id);
    expect(chain.map((l) => l.item.name)).toEqual(["Try 3", "Try 2", "Try 1"]);
    expect((await getPreviousChain(db, b.id)).map((l) => l.item.name)).toEqual(["Try 2", "Try 1"]);
    expect((await getPreviousChain(db, a.id)).map((l) => l.item.name)).toEqual(["Try 1"]);
  });

  it("allows at most one previous Launch and rejects self-reference and unknown Launches", async () => {
    const a = await newLaunch();
    const b = await newLaunch();
    const c = await newLaunch();
    await setPreviousLaunch(db, b.id, a.id, asserted());
    await expect(setPreviousLaunch(db, b.id, c.id, asserted())).rejects.toThrow(/already/i);
    await expect(setPreviousLaunch(db, a.id, a.id, asserted())).rejects.toThrow(/its own/i);
    await expect(setPreviousLaunch(db, a.id, 999999, asserted())).rejects.toThrow(/launch/i);
  });
});

describe("history of target time and status", () => {
  it("keeps the earlier value when target time or status changes", async () => {
    const { id } = await newLaunch();
    await updateLaunch(
      db,
      id,
      { targetTime: "2026-12-21T14:00:00Z", status: "Hold" },
      asserted({ retrievedAt: "2026-12-02T10:00:00Z" }),
    );
    const now = await getItem(db, "launch", id);
    expect(now?.item).toMatchObject({ targetTime: "2026-12-21T14:00:00Z", status: "Hold" });
    expect(now?.provenance.retrievedAt).toBe("2026-12-02T10:00:00Z");

    const history = await getLaunchHistory(db, id);
    expect(history).toHaveLength(2);
    expect(history.find((h) => h.field === "target_time")).toMatchObject({
      value: "2026-12-20T14:00:00Z",
      precision: "Minute",
    });
    expect(history.find((h) => h.field === "status")).toMatchObject({ value: "Go" });
    expect(history[0].provenance.retrievedAt).toBe("2026-12-01T10:00:00Z");
  });

  it("adds nothing when an unchanged value is re-recorded", async () => {
    const { id } = await newLaunch();
    await updateLaunch(
      db,
      id,
      { targetTime: "2026-12-20T14:00:00Z", targetTimePrecision: "Minute", status: "Go" },
      asserted({ retrievedAt: "2026-12-03T10:00:00Z" }),
    );
    expect(await getLaunchHistory(db, id)).toHaveLength(0);
    expect((await getItem(db, "launch", id))?.provenance.retrievedAt).toBe("2026-12-01T10:00:00Z");
  });

  it("never erases a stored value when a field is missing from an update", async () => {
    const { id } = await newLaunch();
    await updateLaunch(db, id, { name: "Renamed", status: undefined, targetTime: null }, asserted());
    const got = await getItem(db, "launch", id);
    expect(got?.item).toMatchObject({
      name: "Renamed",
      status: "Go",
      targetTime: "2026-12-20T14:00:00Z",
      targetTimePrecision: "Minute",
    });
    expect(await getLaunchHistory(db, id)).toHaveLength(0);
  });

  it("records a precision change as a change of the target time", async () => {
    const { id } = await newLaunch();
    await updateLaunch(db, id, { targetTimePrecision: "Day" }, asserted());
    const h = await getLaunchHistory(db, id);
    expect(h).toHaveLength(1);
    expect(h[0]).toMatchObject({ field: "target_time", precision: "Minute" });
  });
});

describe("shared source identifier and Scrubbed Launches", () => {
  it("lets several Launches share a source identifier; the latest is live", async () => {
    const sourceId = "ll2-shared";
    await newLaunch({ name: "Try 1", sourceId, status: "Scrubbed" });
    const second = await newLaunch({ name: "Try 2", sourceId });
    const live = await liveLaunchForSource(db, sourceId);
    expect(live?.item.id).toBe(second.id);
    expect(live?.item.name).toBe("Try 2");
    expect(await liveLaunchForSource(db, "unknown")).toBeNull();
  });

  it("rejects changes to target time or status of a Scrubbed Launch", async () => {
    const { id } = await newLaunch({ status: "Scrubbed" });
    await expect(updateLaunch(db, id, { status: "Go" }, asserted())).rejects.toThrow(/scrubbed/i);
    await expect(
      updateLaunch(db, id, { targetTime: "2027-01-01T00:00:00Z" }, asserted()),
    ).rejects.toThrow(/scrubbed/i);
    expect((await getItem(db, "launch", id))?.item).toMatchObject({
      status: "Scrubbed",
      targetTime: "2026-12-20T14:00:00Z",
    });
  });

  it("freezes a Launch once an update marks it Scrubbed", async () => {
    const { id } = await newLaunch();
    await updateLaunch(db, id, { status: "Scrubbed" }, asserted());
    await expect(updateLaunch(db, id, { status: "Go" }, asserted())).rejects.toThrow(/scrubbed/i);
  });

  it("freezes a Launch inferred Scrubbed (#6): it keeps its last status and target time", async () => {
    const launch = await newLaunch({ status: "Go for Launch" });
    await recordInferredFact(
      db,
      { type: "launch", id: launch.id },
      { key: "status", value: "Scrubbed", evidence: "Scrub inferred: ..." },
      derived([launch.entityId], { rule: "scrub-inference", ruleVersion: "1" }),
    );
    await expect(updateLaunch(db, launch.id, { status: "Hold" }, asserted())).rejects.toThrow(/scrubbed/i);
    await expect(
      updateLaunch(db, launch.id, { targetTime: "2027-01-01T00:00:00Z" }, asserted()),
    ).rejects.toThrow(/scrubbed/i);
    expect((await getItem(db, "launch", launch.id))?.item).toMatchObject({
      status: "Go for Launch",
      targetTime: "2026-12-20T14:00:00Z",
    });
  });

  it("rejects updating a Launch that does not exist", async () => {
    await expect(updateLaunch(db, 999999, { name: "x" }, asserted())).rejects.toThrow(/launch/i);
  });
});

describe("Launch details from the poller (#4)", () => {
  const details = {
    statusSourceId: "1",
    statusAbbrev: "Go",
    windowStart: "2026-12-20T13:30:00Z",
    windowEnd: "2026-12-20T15:30:00Z",
    rocketName: "Falcon 9 Block 5",
    agencyName: "SpaceX",
    agencySourceId: "121",
    missionName: "Starlink Group 12-1",
    missionDescription: "A batch of Starlink satellites.",
  };

  it("stores window, rocket, agency, mission and status id and abbreviation", async () => {
    const { id } = await newLaunch(details);
    const got = await getItem(db, "launch", id);
    expect(got?.item).toMatchObject(details);
  });

  it("updates detail fields to their latest value without adding history", async () => {
    const { id } = await newLaunch(details);
    await updateLaunch(db, id, { missionName: "Starlink Group 12-2", windowEnd: "2026-12-20T16:00:00Z" }, asserted({ retrievedAt: "2026-12-02T10:00:00Z" }));
    const got = await getItem(db, "launch", id);
    expect(got?.item).toMatchObject({ missionName: "Starlink Group 12-2", windowEnd: "2026-12-20T16:00:00Z", rocketName: "Falcon 9 Block 5" });
    expect(got?.provenance.retrievedAt).toBe("2026-12-02T10:00:00Z");
    expect(await getLaunchHistory(db, id)).toEqual([]);
  });

  it("adds no activity when every detail field is unchanged", async () => {
    const { id } = await newLaunch(details);
    const before = await db.prepare("SELECT COUNT(*) AS n FROM prov_activity").first<{ n: number }>();
    await updateLaunch(db, id, { ...details }, asserted({ retrievedAt: "2026-12-03T10:00:00Z" }));
    const after = await db.prepare("SELECT COUNT(*) AS n FROM prov_activity").first<{ n: number }>();
    expect(after!.n).toBe(before!.n);
  });
});

describe("clearing detail fields", () => {
  it("clears a detail field the source explicitly emptied, but never target time, status or name", async () => {
    const { id } = await newLaunch({ missionName: "Old mission", missionDescription: "Entered by mistake", agencyName: "SpaceX" });
    await updateLaunch(db, id, {}, asserted({ retrievedAt: "2026-12-04T00:00:00Z" }), {
      clear: ["missionName", "missionDescription"],
    });
    const got = await getItem(db, "launch", id);
    expect(got?.item).toMatchObject({ missionName: null, missionDescription: null, agencyName: "SpaceX", status: "Go" });
    expect(got?.provenance.retrievedAt).toBe("2026-12-04T00:00:00Z");
  });

  it("writes nothing when a field to clear is already empty", async () => {
    const { id } = await newLaunch();
    const count = async () => (await db.prepare("SELECT COUNT(*) AS n FROM prov_activity").first<{ n: number }>())!.n;
    const before = await count();
    await updateLaunch(db, id, {}, asserted(), { clear: ["missionName"] });
    expect(await count()).toBe(before);
  });
});

describe("Pads by source identifier", () => {
  it("finds a Pad by its source identifier and updates it only when something changed", async () => {
    const sourceId = crypto.randomUUID();
    const pad = await recordAssertion(db, { type: "pad", name: "SLC-40", latitude: 28.56, longitude: -80.57, sourceId }, asserted());
    expect((await padForSource(db, sourceId))?.item.id).toBe(pad.id);
    expect(await padForSource(db, "no-such-pad")).toBeNull();

    const count = async () => (await db.prepare("SELECT COUNT(*) AS n FROM prov_activity").first<{ n: number }>())!.n;
    const before = await count();
    await updatePad(db, pad.id, { name: "SLC-40", latitude: 28.56, longitude: -80.57 }, asserted({ retrievedAt: "2026-12-05T00:00:00Z" }));
    expect(await count()).toBe(before);

    await updatePad(db, pad.id, { name: "Space Launch Complex 40" }, asserted({ retrievedAt: "2026-12-06T00:00:00Z" }));
    const got = await getItem(db, "pad", pad.id);
    expect(got?.item).toMatchObject({ name: "Space Launch Complex 40", latitude: 28.56, longitude: -80.57 });
    expect(got?.provenance.retrievedAt).toBe("2026-12-06T00:00:00Z");
  });
});

describe("domain-level write & active-Launch operations (#217)", () => {
  it("activeLaunchesForSources excludes asserted-Scrubbed and inferred-Scrubbed Launches in one query", async () => {
    const activeSrc = crypto.randomUUID();
    const assertedScrubSrc = crypto.randomUUID();
    const inferredScrubSrc = crypto.randomUUID();
    const active = await newLaunch({ sourceId: activeSrc, status: "Go for Launch" });
    await newLaunch({ sourceId: assertedScrubSrc, status: "Scrubbed" });
    const inferred = await newLaunch({ sourceId: inferredScrubSrc, status: "Go for Launch" });
    await recordScrubFact(db, inferred.id, "moved after target time", (entityId) => derived([entityId]));

    const meter = new D1Meter();
    const found = await activeLaunchesForSources(meterD1(db, meter), [activeSrc, assertedScrubSrc, inferredScrubSrc]);

    expect([...found.keys()]).toEqual([activeSrc]);
    expect(found.get(activeSrc)?.id).toBe(active.id);
    expect(meter.snapshot().queries).toBe(1);
  });

  it("upsertPad, applyLaunchUpdate, createLaunchRetry, and syncAssertedStreams preserve invariants", async () => {
    const padSource = crypto.randomUUID();
    const pad = await upsertPad(db, padSource, { name: "LC-39A", latitude: 28.6, longitude: -80.6 }, asserted());
    const updatedPad = await upsertPad(db, padSource, { name: "LC-39A Updated", latitude: 28.6, longitude: -80.6 }, asserted(), pad);
    expect(updatedPad.id).toBe(pad.id);
    expect(updatedPad.name).toBe("LC-39A Updated");

    const sourceId = crypto.randomUUID();
    const created = await newLaunch({ sourceId, padId: pad.id, missionName: "Alpha" });
    const current = (await getItem(db, "launch", created.id))!.item;
    const { updated, launch } = await applyLaunchUpdate(db, current, { missionName: "Beta", status: "On Hold" }, asserted());
    expect(updated).toBe(true);
    expect(launch.missionName).toBe("Beta");
    expect(launch.status).toBe("On Hold");

    const fact = await recordScrubFact(db, launch.id, "scrubbed", (entityId) => derived([entityId]));
    const retry = await createLaunchRetry(
      db,
      { type: "launch", name: "Falcon 9 Retry", sourceId, status: "Go for Launch" },
      launch.id,
      asserted(),
      (factId, retryEntityId) => derived([factId, retryEntityId]),
      fact.entityId,
    );
    const chain = await getPreviousChain(db, retry.id);
    expect(chain.map((c) => c.item.id)).toEqual([retry.id, launch.id]);

    const streamProv = asserted({ method: "vid_urls" });
    const baseStream = {
      title: "Official Webcast",
      publisher: "SpaceX",
      typeId: "1",
      typeName: "Official Webcast",
      priority: 1,
      language: "English",
      live: 1,
      startTime: null,
      endTime: null,
    };
    await syncAssertedStreams(db, retry.id, [{ url: "https://youtube.com/watch?v=aaaaaaaaaaa", ...baseStream }], streamProv);
    expect((await listAttachments(db, { type: "launch", id: retry.id })).length).toBe(1);
    await syncAssertedStreams(db, retry.id, [], streamProv);
    expect((await listAttachments(db, { type: "launch", id: retry.id })).length).toBe(0);
    await syncAssertedStreams(db, retry.id, [{ url: "https://youtube.com/watch?v=aaaaaaaaaaa", ...baseStream }], streamProv);
    expect((await listAttachments(db, { type: "launch", id: retry.id })).length).toBe(1);
  });
});
