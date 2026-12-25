import { describe, expect, it } from "vitest";
import { launchState, overdueAfter, type LaunchState } from "../src/launch-state";

// The status-to-state mapping and the overdue instant (#47). The mapping table is the app's LaunchStateTest's too.

describe("launchState", () => {
  it("maps every known LL2 status to its category", () => {
    const expected: Record<string, LaunchState> = {
      "Go for Launch": "go",
      "To Be Confirmed": "to-be-confirmed",
      "To Be Determined": "to-be-confirmed",
      "On Hold": "hold",
      "Launch in Flight": "in-flight",
      "Launch Successful": "success",
      "Payload Deployed": "success",
      "Launch Failure": "failure",
      "Launch was a Partial Failure": "failure",
    };
    for (const [status, state] of Object.entries(expected)) expect(launchState(status, false), status).toBe(state);
  });

  it("passes a status it has not seen through as unknown", () => {
    expect(launchState("Payload Spinning Up", false)).toBe("unknown");
    expect(launchState(null, false)).toBe("unknown");
    expect(launchState("", false)).toBe("unknown");
  });

  it("lets a scrub we inferred win over whatever LL2 says", () => {
    expect(launchState("Go for Launch", true)).toBe("scrubbed");
    expect(launchState("Launch Successful", true)).toBe("scrubbed");
    expect(launchState(null, true)).toBe("scrubbed");
  });
});

describe("overdueAfter", () => {
  const target = "2026-12-14T10:00:00Z";

  it("is the Target time when there is no window", () => {
    expect(overdueAfter("go", target, "Minute", null)).toBe("2026-12-14T10:00:00.000Z");
    expect(overdueAfter("unknown", target, "Hour", null)).toBe("2026-12-14T10:00:00.000Z");
  });

  it("is the window end when that is later, and the Target time when the window ends earlier", () => {
    expect(overdueAfter("hold", target, "Minute", "2026-12-14T12:30:00Z")).toBe("2026-12-14T12:30:00.000Z");
    expect(overdueAfter("go", target, "Minute", "2026-12-14T09:00:00Z")).toBe("2026-12-14T10:00:00.000Z");
  });

  it("is the end of the Target time's UTC day for a Time TBD Launch", () => {
    expect(overdueAfter("to-be-confirmed", "2026-12-14T00:00:00Z", "Day", null)).toBe("2026-12-15T00:00:00.000Z");
    expect(overdueAfter("go", "2026-12-14T23:30:00Z", "Morning", "2026-12-14T12:00:00Z")).toBe("2026-12-15T00:00:00.000Z");
  });

  it("never comes for a Launch with an outcome, a scrub, one in flight, Date TBD, or no Target time", () => {
    for (const state of ["success", "failure", "scrubbed", "in-flight"] as const) {
      expect(overdueAfter(state, target, "Minute", null), state).toBeNull();
    }
    expect(overdueAfter("go", "2027-03-15T00:00:00Z", "Month", null)).toBeNull();
    expect(overdueAfter("go", target, "Sometime Soon", null)).toBeNull();
    expect(overdueAfter("go", null, "Minute", null)).toBeNull();
    expect(overdueAfter("go", "not a time", "Minute", null)).toBeNull();
  });
});
