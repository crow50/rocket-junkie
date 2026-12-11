// The scrub inference rule (#6) as a pure function. Every case is synthetic: there is no real LL2
// history to calibrate against yet. The worked scenarios are the ones in the #6 triage brief:
// original target Dec 5, 10:00 UTC, instantaneous window.
import { describe, expect, it } from "vitest";
import { inferScrub, SCRUB_RULE } from "../src/ll2/scrub";

const HOUR = 3_600_000;
const DEFAULTS = { scrubLeadMinutes: 360, scrubMarginMinutes: 360 };
const stored = {
  targetTime: "2026-12-05T10:00:00Z",
  targetTimePrecision: "Minute",
  windowEnd: "2026-12-05T10:00:00Z",
  statusSourceId: "1",
};
const GO = "1";
const observed = (net: string | null, netPrecision = "Minute", statusId = GO) => ({ net, netPrecision, statusId });
const at = (iso: string) => Date.parse(iso);

describe("the scrub inference rule: worked scenarios", () => {
  it("a move to the next day seen 2 h 30 min before the target is a scrub (called off for the day)", () => {
    const verdict = inferScrub(stored, observed("2026-12-06T10:00:00Z"), at("2026-12-05T07:30:00Z"), DEFAULTS);
    expect(verdict).toEqual({
      kind: "scrub",
      evidence:
        "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC",
    });
  });

  it("a 15 min move seen 5 min before the target is a delay (a recycle)", () => {
    expect(inferScrub(stored, observed("2026-12-05T10:15:00Z"), at("2026-12-05T09:55:00Z"), DEFAULTS)).toEqual({
      kind: "delay",
    });
  });

  it("an abort at T-0 then a move to the next day is a scrub, with the time after the target", () => {
    expect(inferScrub(stored, observed("2026-12-06T10:20:00Z"), at("2026-12-05T10:05:00Z"), DEFAULTS)).toEqual({
      kind: "scrub",
      evidence: "Scrub inferred: moved to Dec 6 2026, 10:20 UTC, 5 min after the target of Dec 5 2026, 10:00 UTC",
    });
  });

  it("a move to Dec 8 seen on Dec 1 is a delay: the try was not under way", () => {
    expect(inferScrub(stored, observed("2026-12-08T10:00:00Z"), at("2026-12-01T10:00:00Z"), DEFAULTS).kind).toBe("delay");
  });

  it("a move to 12:00 the same day seen at 08:00 is a delay: shorter than the margin", () => {
    expect(inferScrub(stored, observed("2026-12-05T12:00:00Z"), at("2026-12-05T08:00:00Z"), DEFAULTS).kind).toBe("delay");
  });

  it("a move earlier, or no move, is never a scrub", () => {
    expect(inferScrub(stored, observed("2026-12-04T10:00:00Z"), at("2026-12-05T09:00:00Z"), DEFAULTS).kind).toBe("delay");
    expect(inferScrub(stored, observed(stored.targetTime), at("2026-12-05T11:00:00Z"), DEFAULTS).kind).toBe("delay");
  });
});

describe("liftoff evidence", () => {
  const nextDay = "2026-12-06T10:00:00Z";
  const seen = at("2026-12-05T10:30:00Z");

  it.each([
    ["6", "Launch in Flight"],
    ["3", "Launch Successful"],
    ["4", "Launch Failure"],
    ["7", "Launch was a Partial Failure"],
  ])("a move seen while LL2 reports status %s (%s) is not a scrub", (statusId) => {
    expect(inferScrub(stored, observed(nextDay, "Minute", statusId), seen, DEFAULTS).kind).toBe("delay");
  });

  it("a move after we already stored liftoff or an outcome is not a scrub: that try was made", () => {
    for (const statusSourceId of ["6", "3", "4", "7", "9"]) {
      expect(inferScrub({ ...stored, statusSourceId }, observed(nextDay, "Minute", "2"), seen, DEFAULTS).kind).toBe("delay");
    }
  });

  it.each([
    ["5", "On Hold"],
    ["99", "an unseen status"],
  ])("status %s (%s) is not liftoff evidence, so the move is a scrub", (statusId) => {
    expect(inferScrub(stored, observed(nextDay, "Minute", statusId), seen, DEFAULTS).kind).toBe("scrub");
  });
});

describe("the stored launch window", () => {
  const withWindow = { ...stored, windowEnd: "2026-12-05T14:00:00Z" };
  const seen = at("2026-12-05T09:00:00Z");

  it("measures the margin from the window end", () => {
    // 19:00 is 9 h after the target but only 5 h after the window end.
    expect(inferScrub(withWindow, observed("2026-12-05T19:00:00Z"), seen, DEFAULTS).kind).toBe("delay");
    expect(inferScrub(withWindow, observed("2026-12-05T20:01:00Z"), seen, DEFAULTS).kind).toBe("scrub");
  });

  it("falls back to the target time when the window end is missing", () => {
    const noWindow = { ...stored, windowEnd: null };
    expect(inferScrub(noWindow, observed("2026-12-05T16:01:00Z"), seen, DEFAULTS).kind).toBe("scrub");
    expect(inferScrub(noWindow, observed("2026-12-05T15:59:00Z"), seen, DEFAULTS).kind).toBe("delay");
  });
});

describe("a move to a coarser precision", () => {
  const seen = at("2026-12-05T08:00:00Z");

  it.each([
    ["Day", "2026-12-05T00:00:00Z", "Dec 5 2026 (Day)"],
    ["Month", "2026-12-01T00:00:00Z", "Dec 2026 (Month)"],
    ["Year", "2026-12-31T00:00:00Z", "2026 (Year)"],
  ])("counts as later regardless of its placeholder date (%s)", (precision, placeholder, shown) => {
    expect(inferScrub(stored, observed(placeholder, precision), seen, DEFAULTS)).toEqual({
      kind: "scrub",
      evidence: `Scrub inferred: moved to ${shown}, 2 h before the target of Dec 5 2026, 10:00 UTC`,
    });
  });

  it("is still a delay while the try was not under way", () => {
    expect(inferScrub(stored, observed("2026-12-01T00:00:00Z", "Month"), at("2026-12-01T00:00:00Z"), DEFAULTS).kind).toBe(
      "delay",
    );
  });

  it("a finer precision on a later date is judged by its date alone", () => {
    const daily = { ...stored, targetTime: "2026-12-05T00:00:00Z", targetTimePrecision: "Day", windowEnd: null };
    expect(inferScrub(daily, observed("2026-12-05T03:00:00Z"), at("2026-12-04T22:00:00Z"), DEFAULTS).kind).toBe("delay");
  });
});

describe("the settings L and M", () => {
  const nextDay = observed("2026-12-06T10:00:00Z");

  it("the lead time L decides when a try is under way", () => {
    const seen = at("2026-12-05T02:00:00Z"); // 8 h before the target
    expect(inferScrub(stored, nextDay, seen, DEFAULTS).kind).toBe("delay");
    expect(inferScrub(stored, nextDay, seen, { ...DEFAULTS, scrubLeadMinutes: 480 }).kind).toBe("scrub");
    expect(inferScrub(stored, nextDay, at("2026-12-05T04:00:00Z"), DEFAULTS).kind).toBe("scrub"); // exactly L
  });

  it("the margin M decides how far a move must go", () => {
    const seen = at("2026-12-05T09:00:00Z");
    const evening = observed("2026-12-05T18:00:00Z"); // 8 h after the window end
    expect(inferScrub(stored, evening, seen, DEFAULTS).kind).toBe("scrub");
    expect(inferScrub(stored, evening, seen, { ...DEFAULTS, scrubMarginMinutes: 600 }).kind).toBe("delay");
    expect(inferScrub(stored, observed("2026-12-05T16:00:00Z"), seen, DEFAULTS).kind).toBe("delay"); // exactly M
  });
});

describe("the rule's identity", () => {
  it("has a name and a version", () => {
    expect(SCRUB_RULE).toEqual({ name: "scrub-inference", version: "1" });
  });
});
