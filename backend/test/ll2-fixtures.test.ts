import { describe, expect, it } from "vitest";
import { classifyPrecision } from "../src/ll2/precision";
import { validateLaunch } from "../src/ll2/shape";

// Real responses the owner captured from LL2 (see test/fixtures/ll2/README.md). Until some are
// committed these tests are skipped; once they are, they check our assumptions about LL2's shape.
const captured = import.meta.glob("./fixtures/ll2/captured/*.json", { eager: true, import: "default" }) as Record<
  string,
  unknown
>;
const synthetic = import.meta.glob("./fixtures/ll2/synthetic/*.json", { eager: true, import: "default" }) as Record<
  string,
  unknown
>;

function launchesIn(body: unknown): unknown[] {
  const b = body as { results?: unknown[] };
  return Array.isArray(b?.results) ? b.results : body && typeof body === "object" && "id" in body ? [body] : [];
}

describe("synthetic fixtures", () => {
  it("are labelled as synthetic", () => {
    expect(Object.keys(synthetic).length).toBeGreaterThan(0);
    for (const [file, body] of Object.entries(synthetic)) {
      expect((body as { _synthetic?: string })._synthetic, file).toMatch(/^SYNTHETIC/);
    }
  });
});

describe.skipIf(Object.keys(captured).length === 0)("captured LL2 responses", () => {
  it("contain launch objects that pass shape validation", () => {
    for (const [file, body] of Object.entries(captured)) {
      for (const launch of launchesIn(body)) expect(validateLaunch(launch), file).not.toBeNull();
    }
  });
  it("use only precision names we recognise", () => {
    for (const [file, body] of Object.entries(captured)) {
      for (const launch of launchesIn(body)) {
        const name = validateLaunch(launch)?.netPrecision;
        expect(classifyPrecision(name), `${file}: ${name}`).not.toBe("unrecognised");
      }
    }
  });
});
