import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { DEFAULT_RANKING } from "../src/streams";
import { parseSettings, parseStreamRanking, requestHeaders, SettingsError } from "../src/ll2/settings";

const base = { APP_NAME: "RocketJunkie", VERSION: "abc123", CONTACT_URL: "https://example.org/contact" };

describe("LL2 settings", () => {
  it("defaults to the pinned API version, normal detail, a 90-day window and 15 calls an hour", () => {
    const s = parseSettings(base);
    expect(s).toMatchObject({
      baseUrl: "https://ll.thespacedevs.com",
      apiVersion: "2.3.0",
      detailLevel: "normal",
      windowDays: 90,
      callsPerHour: 15,
      hotIntervalMinutes: 5,
      idleIntervalMinutes: 60,
      sweepIntervalMinutes: 360,
      hotLeadMinutes: 120,
      scrubLeadMinutes: 360,
      scrubMarginMinutes: 360,
    });
    expect(s.apiKey).toBeNull();
  });

  it("reads every tunable from the environment", () => {
    const s = parseSettings({
      ...base,
      LL2_WINDOW_DAYS: "30",
      LL2_CALLS_PER_HOUR: "200",
      LL2_HOT_INTERVAL_MINUTES: "2",
      LL2_IDLE_INTERVAL_MINUTES: "30",
      LL2_SWEEP_INTERVAL_MINUTES: "120",
      LL2_HOT_LEAD_MINUTES: "90",
      LL2_CURSOR_OVERLAP_MINUTES: "10",
      LL2_SCRUB_LEAD_MINUTES: "480",
      LL2_SCRUB_MARGIN_MINUTES: "240",
      LL2_DETAIL_LEVEL: "detailed",
    });
    expect(s).toMatchObject({
      windowDays: 30,
      callsPerHour: 200,
      hotIntervalMinutes: 2,
      idleIntervalMinutes: 30,
      sweepIntervalMinutes: 120,
      hotLeadMinutes: 90,
      cursorOverlapMinutes: 10,
      scrubLeadMinutes: 480,
      scrubMarginMinutes: 240,
      detailLevel: "detailed",
    });
  });

  it("does not raise the call budget just because an API key is set", () => {
    expect(parseSettings({ ...base, LL2_API_KEY: "secret" }).callsPerHour).toBe(15);
  });

  it("rejects the lldev host, which serves stale data not meant for production", () => {
    expect(() => parseSettings({ ...base, LL2_BASE_URL: "https://lldev.thespacedevs.com" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_BASE_URL: "https://lldev.thespacedevs.com" })).toThrow(/lldev/);
  });

  it("rejects any host outside the allow-list and plain http", () => {
    expect(() => parseSettings({ ...base, LL2_BASE_URL: "https://example.com" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_BASE_URL: "http://ll.thespacedevs.com" })).toThrow(SettingsError);
  });

  it("requires the app name and contact URL the owner chooses", () => {
    expect(() => parseSettings({ ...base, CONTACT_URL: "" })).toThrow(/CONTACT_URL/);
    expect(() => parseSettings({ ...base, APP_NAME: undefined })).toThrow(/APP_NAME/);
  });

  it("rejects non-positive or non-numeric tunables and unknown detail levels", () => {
    expect(() => parseSettings({ ...base, LL2_CALLS_PER_HOUR: "0" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_CALLS_PER_HOUR: "0.5" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_CALLS_PER_HOUR: "12.5" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_WINDOW_DAYS: "lots" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_SCRUB_LEAD_MINUTES: "-60" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_SCRUB_MARGIN_MINUTES: "soon" })).toThrow(SettingsError);
    expect(() => parseSettings({ ...base, LL2_DETAIL_LEVEL: "verbose" })).toThrow(SettingsError);
  });

  it("builds the User-Agent from settings and sends the API key as a token", () => {
    expect(requestHeaders(parseSettings(base))).toEqual({
      "User-Agent": "RocketJunkie/abc123 (https://example.org/contact)",
      Accept: "application/json",
    });
    expect(requestHeaders(parseSettings({ ...base, LL2_API_KEY: "k" }))).toMatchObject({ Authorization: "Token k" });
  });

  it("never shows the API key when settings are logged", () => {
    const s = parseSettings({ ...base, LL2_API_KEY: "super-secret" });
    expect(JSON.stringify(s)).not.toContain("super-secret");
    expect(String(s.apiKey)).not.toContain("super-secret");
  });
});

describe("Stream settings (#7)", () => {
  it("make the lookups about 24 hours and 1 hour before liftoff unless told otherwise", () => {
    expect(parseSettings(base)).toMatchObject({ streamEarlyLookupMinutes: 1440, streamLateLookupMinutes: 60 });
    const s = parseSettings({ ...base, LL2_STREAM_EARLY_LOOKUP_MINUTES: "720", LL2_STREAM_LATE_LOOKUP_MINUTES: "30" });
    expect(s).toMatchObject({ streamEarlyLookupMinutes: 720, streamLateLookupMinutes: 30 });
    expect(() => parseSettings({ ...base, LL2_STREAM_LATE_LOOKUP_MINUTES: "0" })).toThrow(SettingsError);
  });

  it("rank by the type order, sort-last lists and priority direction, needing no poller settings", () => {
    // The read API reads these, and must not fail for want of the poller's CONTACT_URL.
    expect(parseStreamRanking({})).toEqual(DEFAULT_RANKING);
    expect(
      parseStreamRanking({
        LL2_STREAM_TYPE_ORDER: "Video, Official Webcast",
        LL2_STREAM_LAST_TYPES: "Recap,Highlights",
        LL2_STREAM_LAST_PUBLISHERS: "Someone Else",
        LL2_STREAM_PRIORITY: "lower-first",
      }),
    ).toEqual({
      typeOrder: ["Video", "Official Webcast"],
      lastTypes: ["Recap", "Highlights"],
      lastPublishers: ["Someone Else"],
      higherPriorityFirst: false,
    });
    expect(() => parseStreamRanking({ LL2_STREAM_PRIORITY: "sideways" })).toThrow(/LL2_STREAM_PRIORITY/);
  });
});

describe("production configuration in wrangler.jsonc", () => {
  const vars = env as unknown as Record<string, unknown>;
  it("carries the owner's CONTACT_URL, so polling can run", () => {
    expect(vars.CONTACT_URL).toBe("https://github.com/crow50");
    expect(() => parseSettings(vars)).not.toThrow();
  });
  it("is valid once CONTACT_URL is set, uses the production host and has no API key in vars", () => {
    const s = parseSettings({ ...vars, CONTACT_URL: "https://example.org/contact" });
    expect(s).toMatchObject({ baseUrl: "https://ll.thespacedevs.com", apiVersion: "2.3.0", detailLevel: "normal", callsPerHour: 15 });
    expect(s).toMatchObject({ scrubLeadMinutes: 360, scrubMarginMinutes: 360 });
    expect(vars.LL2_SCRUB_LEAD_MINUTES).toBe("360");
    expect(s).toMatchObject({ streamEarlyLookupMinutes: 1440, streamLateLookupMinutes: 60 });
    expect(vars.LL2_STREAM_EARLY_LOOKUP_MINUTES).toBe("1440");
    expect(vars.LL2_STREAM_PRIORITY).toBe("higher-first");
    expect(parseStreamRanking(vars)).toEqual(DEFAULT_RANKING);
    expect(vars.LL2_API_KEY).toBeUndefined();
  });
});
