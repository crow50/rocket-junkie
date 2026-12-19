import { describe, expect, it } from "vitest";
import expected from "./fixtures/push/launch-update.json";
import expectedStreamLive from "./fixtures/push/launch-update-stream-live.json";
import { launchUpdateMessage, topicsFor, type PushChange } from "../src/push/message";

/** Seam: the topics a Launch is published to and the message a phone receives (issue #17, docs/push.md). */
const change = (over: Partial<PushChange> = {}): PushChange => ({
  launch: {
    id: 7,
    name: "Falcon 9 Block 5 | Starlink Group 12-1",
    status: "To Be Confirmed",
    targetTime: "2026-12-13T03:15:00Z",
    targetTimePrecision: "Minute",
    agencySourceId: "121",
  },
  padSourceId: "80",
  kinds: ["target-time", "status"],
  ...over,
});

describe("topics", () => {
  it("are all, the Pad and the agency, from LL2's own ids", () => {
    expect(topicsFor(change())).toEqual(["all", "pad-80", "agency-121"]);
  });

  it("leave out a Pad or an agency the Launch does not have", () => {
    expect(topicsFor(change({ padSourceId: null }))).toEqual(["all", "agency-121"]);
    expect(topicsFor(change({ launch: { ...change().launch, agencySourceId: null } }))).toEqual(["all", "pad-80"]);
  });

  it("carry a prefix, so a test deploy never reaches real phones", () => {
    expect(topicsFor(change(), "test-")).toEqual(["test-all", "test-pad-80", "test-agency-121"]);
  });

  it("only ever use characters FCM allows in a topic name", () => {
    const odd = change({ padSourceId: "a b/c?d", launch: { ...change().launch, agencySourceId: "x'y" } });
    for (const topic of topicsFor(odd)) expect(topic).toMatch(/^[a-zA-Z0-9-_.~%]+$/);
  });
});

describe("the message", () => {
  it("is exactly the agreed FCM request body, which the phone's parser also reads", () => {
    expect(launchUpdateMessage(change())).toEqual({ message: expected.message });
  });

  it("tells of a Stream going live by the Launch's id and the kind, as the phone also reads", () => {
    expect(launchUpdateMessage(change({ kinds: ["stream-live"] }))).toEqual({ message: expectedStreamLive.message });
  });

  it("is data only, so the app decides what to show, with every value a string", () => {
    const { message } = launchUpdateMessage(change()) as { message: { data: Record<string, unknown>; notification?: unknown } };

    expect(message.notification).toBeUndefined();
    for (const value of Object.values(message.data)) expect(typeof value).toBe("string");
  });

  it("is one message to a condition, so a phone on several of the topics gets it once", () => {
    const { message } = launchUpdateMessage(change()) as { message: { condition: string; topic?: string } };

    expect(message.topic).toBeUndefined();
    expect(message.condition).toBe("'all' in topics || 'pad-80' in topics || 'agency-121' in topics");
  });

  it("gives an unknown Target time as an empty string, never the text null", () => {
    const { message } = launchUpdateMessage(change({ launch: { ...change().launch, targetTime: null, targetTimePrecision: null } })) as {
      message: { data: Record<string, string> };
    };

    expect(message.data.targetTime).toBe("");
    expect(message.data.targetTimePrecision).toBe("");
  });

  it("replaces an older message about the same Launch that is still waiting for an offline phone", () => {
    const { message } = launchUpdateMessage(change()) as { message: { android: { collapse_key: string } } };

    expect(message.android.collapse_key).toBe("launch-7");
  });
});
