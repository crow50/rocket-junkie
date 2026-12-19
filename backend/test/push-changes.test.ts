import { describe, expect, it } from "vitest";
import { detectChanges, isPushWorthy, type PushView } from "../src/push/changes";

/** Seam: what counts as a change worth telling phones about (issue #17). */
const view = (over: Partial<PushView> = {}): PushView => ({
  targetTime: "2026-12-12T03:15:00Z",
  targetTimePrecision: "Minute",
  status: "Go for Launch",
  webcastLive: 0,
  ...over,
});

describe("detecting changes", () => {
  it("finds nothing in an unchanged Launch", () => {
    expect(detectChanges(view(), view())).toEqual([]);
  });

  it("finds a moved Target time", () => {
    expect(detectChanges(view(), view({ targetTime: "2026-12-13T03:15:00Z" }))).toEqual(["target-time"]);
  });

  it("finds a changed precision, which can turn Time TBD into a real time", () => {
    expect(detectChanges(view({ targetTimePrecision: "Day" }), view())).toEqual(["target-time"]);
  });

  it("finds a changed status, as given, including one never seen before", () => {
    expect(detectChanges(view(), view({ status: "Payload Spinning Up" }))).toEqual(["status"]);
  });

  it("finds both a move and a status change, in a fixed order", () => {
    expect(detectChanges(view(), view({ status: "On Hold", targetTime: "2026-12-12T09:00:00Z" }))).toEqual(["target-time", "status"]);
  });

  it("finds a Stream going live, once, and not a Stream staying live or going off", () => {
    expect(detectChanges(view({ webcastLive: 0 }), view({ webcastLive: 1 }))).toEqual(["stream-live"]);
    expect(detectChanges(view({ webcastLive: null }), view({ webcastLive: 1 }))).toEqual(["stream-live"]);
    expect(detectChanges(view({ webcastLive: 1 }), view({ webcastLive: 1 }))).toEqual([]);
    expect(detectChanges(view({ webcastLive: 1 }), view({ webcastLive: 0 }))).not.toContain("stream-live");
  });

  it("finds a Stream ending, once, only after LL2 had it on", () => {
    expect(detectChanges(view({ webcastLive: 1 }), view({ webcastLive: 0 }))).toEqual(["stream-ended"]);
    expect(detectChanges(view({ webcastLive: 0 }), view({ webcastLive: 0 }))).toEqual([]);
    expect(detectChanges(view({ webcastLive: null }), view({ webcastLive: 0 }))).toEqual([]);
    expect(detectChanges(view({ webcastLive: 1 }), view({ webcastLive: null }))).toEqual([]);
  });
});

describe("whether it is worth a message", () => {
  const tbd = { targetTimePrecision: "Month", targetTime: "2027-02-01T00:00:00Z" };

  it("sends for a Launch known to the hour", () => {
    expect(isPushWorthy(view(), view({ status: "On Hold" }))).toBe(true);
  });

  it("sends when a Launch gains a precise time, or loses it", () => {
    expect(isPushWorthy(view(tbd), view())).toBe(true);
    expect(isPushWorthy(view(), view(tbd))).toBe(true);
  });

  it("sends nothing while a Launch is Date TBD or Time TBD both before and after", () => {
    expect(isPushWorthy(view(tbd), view({ ...tbd, targetTime: "2027-03-01T00:00:00Z" }))).toBe(false);
    expect(isPushWorthy(view({ targetTimePrecision: "Day" }), view({ targetTimePrecision: "Day", status: "Go for Launch" }))).toBe(false);
  });

  it("treats a precision never seen before as not known to the hour", () => {
    expect(isPushWorthy(view({ targetTimePrecision: "Sometime Soon" }), view({ targetTimePrecision: "Soon-ish" }))).toBe(false);
  });
});
