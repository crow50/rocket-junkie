import { describe, expect, it } from "vitest";
import apiDoc from "../../docs/api.md?raw";
import { isoDurationSeconds, rocketDetailOf } from "../src/ll2/rocket";
import real from "./fixtures/ll2/captured/lookup-detailed-rocket-falcon9.json";

// Issue #60: what the Launch page shows of a rocket (its configuration, its boosters' reuse and their
// landings), read from the `rocket` of an LL2 `detailed` launch. The expected values are literals from
// the real capture of Falcon 9 Block 5 | USSF-491 (captured 2026-12-16); the variants below are
// SYNTHETIC edits of it, for cases the capture does not hold.

type Obj = Record<string, any>;
const launch = (edit?: (rocket: Obj) => void): Obj => {
  const l = structuredClone(real) as Obj;
  edit?.(l.rocket);
  return l;
};

describe("the vehicle", () => {
  it("is the rocket's configuration as LL2 gives it, in metric units", () => {
    expect(rocketDetailOf(launch())?.vehicle).toEqual({
      fullName: "Falcon 9 Block 5",
      variant: "Block 5",
      reusable: true,
      lengthM: 70,
      diameterM: 3.65,
      liftoffMassT: 549,
      thrustKn: 7607,
      leoCapacityKg: 22800,
      gtoCapacityKg: 8300,
      maidenFlight: "2018-05-11",
      totalLaunches: 656,
      successfulLaunches: 655,
      failedLaunches: 1,
      attemptedLandings: 646,
      successfulLandings: 641,
    });
  });

  it("leaves a value LL2 does not give, or gives as another type, null", () => {
    const vehicle = rocketDetailOf(
      launch((r) => {
        r.configuration.gto_capacity = null;
        r.configuration.length = "seventy";
        delete r.configuration.to_thrust;
        r.configuration.reusable = "yes";
      }),
    )?.vehicle;
    expect(vehicle).toMatchObject({ gtoCapacityKg: null, lengthM: null, thrustKn: null, reusable: null, diameterM: 3.65 });
  });

  it("is null when the configuration has no name, and the rocket has nothing else to show", () => {
    const detail = rocketDetailOf(launch((r) => (r.configuration = { id: 1, response_mode: "normal" })));
    expect(detail?.vehicle).toBeNull();
  });
});

describe("a booster", () => {
  it("has its serial, which flight it is, its last flight and turnaround, and its own record", () => {
    expect(rocketDetailOf(launch())?.boosters?.[0]).toMatchObject({
      type: "Core",
      reused: true,
      flightNumber: 19,
      serialNumber: "B1093",
      previousFlightDate: "2026-10-31T04:04:34Z",
      // P46DT22H16M26S
      turnaroundSeconds: 4_054_586,
      flights: 18,
      attemptedLandings: 18,
      successfulLandings: 18,
    });
  });

  it("is on its first flight without a previous date or turnaround", () => {
    const detail = rocketDetailOf(
      launch((r) => {
        Object.assign(r.launcher_stage[0], { reused: false, launcher_flight_number: 1, previous_flight_date: null, turn_around_time: null });
      }),
    );
    expect(detail?.boosters?.[0]).toMatchObject({ reused: false, flightNumber: 1, previousFlightDate: null, turnaroundSeconds: null });
  });

  it("has no turnaround when LL2 gives a zero duration, which no real turnaround is", () => {
    const detail = rocketDetailOf(launch((r) => (r.launcher_stage[0].turn_around_time = "P0D")));
    expect(detail?.boosters?.[0].turnaroundSeconds).toBeNull();
  });

  it("keeps every stage, in LL2's order, for a rocket with side boosters", () => {
    const detail = rocketDetailOf(
      launch((r) => {
        const core = r.launcher_stage[0];
        r.launcher_stage = [core, { ...core, id: 2, type: "Strap-on Booster" }, { ...core, id: 3, type: "Strap-on Booster" }];
      }),
    );
    expect(detail?.boosters?.map((b: Obj) => b.type)).toEqual(["Core", "Strap-on Booster", "Strap-on Booster"]);
  });

  it("is an empty list when LL2 lists no stages, and unknown when it says nothing", () => {
    expect(rocketDetailOf(launch((r) => (r.launcher_stage = [])))?.boosters).toEqual([]);
    expect(rocketDetailOf(launch((r) => delete r.launcher_stage))?.boosters).toBeNull();
  });
});

describe("a landing", () => {
  it("says it is planned, where, what kind and how far downrange, with no outcome yet", () => {
    expect(rocketDetailOf(launch())?.boosters?.[0].landing).toEqual({
      attempt: true,
      success: null,
      description: "The Falcon 9 first stage B1093 will land on ASDS OCISLY after its 19th flight.",
      downrangeKm: 574,
      location: { name: "Of Course I Still Love You", abbrev: "OCISLY" },
      latitude: null,
      longitude: null,
      type: { name: "Autonomous Spaceport Drone Ship", abbrev: "ASDS" },
    });
  });

  it("has an outcome once LL2 gives one, and a landing back at the pad reads the same way", () => {
    const landing = rocketDetailOf(
      launch((r) => {
        Object.assign(r.launcher_stage[0].landing, {
          success: true,
          downrange_distance: null,
          landing_location: { name: "Landing Zone 1", abbrev: "LZ-1" },
          type: { name: "Return To Launch Site", abbrev: "RTLS" },
        });
      }),
    )?.boosters?.[0].landing;
    expect(landing).toMatchObject({
      success: true,
      downrangeKm: null,
      location: { name: "Landing Zone 1", abbrev: "LZ-1" },
      type: { name: "Return To Launch Site", abbrev: "RTLS" },
    });
  });

  it("passes a type or place not seen before through as given", () => {
    const landing = rocketDetailOf(
      launch((r) => {
        r.launcher_stage[0].landing.type = { name: "Hovercraft Of The Future", abbrev: null };
        r.launcher_stage[0].landing.landing_location = { name: "Somewhere New" };
      }),
    )?.boosters?.[0].landing;
    expect(landing?.type).toEqual({ name: "Hovercraft Of The Future", abbrev: null });
    expect(landing?.location).toEqual({ name: "Somewhere New", abbrev: null });
  });

  it("is attempt false when LL2 says no landing is planned, and null for an expendable stage with none", () => {
    const planned = rocketDetailOf(launch((r) => Object.assign(r.launcher_stage[0].landing, { attempt: false, landing_location: null, type: null })));
    expect(planned?.boosters?.[0].landing).toMatchObject({ attempt: false, location: null, type: null });
    const none = rocketDetailOf(launch((r) => (r.launcher_stage[0].landing = null)));
    expect(none?.boosters?.[0].landing).toBeNull();
  });
});

describe("a launch with no rocket detail", () => {
  it("is null when there is no rocket at all", () => {
    const l = structuredClone(real) as Obj;
    delete l.rocket;
    expect(rocketDetailOf(l)).toBeNull();
  });
});

describe("ISO 8601 durations", () => {
  it("are read as seconds", () => {
    expect(isoDurationSeconds("P46DT22H16M26S")).toBe(4_054_586);
    expect(isoDurationSeconds("PT38M31S")).toBe(2_311);
    expect(isoDurationSeconds("P1D")).toBe(86_400);
    expect(isoDurationSeconds("PT0.5S")).toBe(0);
  });
  it("are null when not a duration in days and smaller, or not a string", () => {
    for (const bad of ["P1W", "P1Y", "46 days", "", "PT", null, 5]) expect(isoDurationSeconds(bad)).toBeNull();
  });
});

describe("the example in docs/api.md", () => {
  it("is what the parser makes of the real capture it names, with the Provenance shape the API serves", () => {
    const block = apiDoc.match(/<!-- rocket-detail-example -->\s*```json\n([\s\S]*?)\n```/);
    expect(block).not.toBeNull();
    const example = JSON.parse(block![1]);
    const { provenance, ...detail } = example;
    // `weather` on a landing is added when the response is built from the stored forecasts (#16), so the parser does not make it.
    for (const b of detail.boosters) {
      if (b.landing) {
        expect(b.landing).toHaveProperty("weather", null);
        delete b.landing.weather;
      }
    }
    expect(detail).toEqual(rocketDetailOf(real as Obj));
    expect(Object.keys(provenance).sort()).toEqual(["agent", "class", "method", "retrievedAt", "sourceUrl"]);
    expect(provenance).toMatchObject({ class: "Asserted", method: "rocket-detail", agent: { kind: "source", name: "Launch Library 2", version: null } });
  });
});
