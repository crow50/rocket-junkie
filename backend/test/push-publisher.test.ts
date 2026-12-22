import { describe, expect, it } from "vitest";
import { fcmPublisher, mergeChanges, MAX_MESSAGES_PER_TICK } from "../src/push/publisher";
import type { PushChange } from "../src/push/message";
import type { SendResult } from "../src/push/fcm";

/** Seam: how a tick's changes become messages (issue #17). */
const change = (id: number, over: Partial<PushChange> = {}, launch: Partial<PushChange["launch"]> = {}): PushChange => ({
  launch: { id, name: `Launch ${id}`, status: "Go for Launch", targetTime: "2026-12-12T03:15:00Z", targetTimePrecision: "Minute", agencySourceId: "121", ...launch },
  padSourceId: "80",
  kinds: ["status"],
  ...over,
});

describe("merging a tick's changes", () => {
  it("makes one change per Launch, with every kind in a fixed order and the latest values", () => {
    const merged = mergeChanges([
      change(1, { kinds: ["stream-live"] }, { status: "Go for Launch" }),
      change(2),
      change(1, { kinds: ["target-time", "status"] }, { status: "On Hold", targetTime: "2026-12-13T03:15:00Z" }),
    ]);

    expect(merged.map((c) => c.launch.id)).toEqual([1, 2]);
    expect(merged[0].kinds).toEqual(["target-time", "status", "stream-live"]);
    expect(merged[0].launch).toMatchObject({ status: "On Hold", targetTime: "2026-12-13T03:15:00Z" });
  });

  it("changes nothing in the changes it was given", () => {
    const first = change(1);
    mergeChanges([first, change(1, { kinds: ["scrub"] })]);

    expect(first.kinds).toEqual(["status"]);
  });
});

describe("sending a tick's messages", () => {
  const client = (results: SendResult[]) => {
    const bodies: unknown[] = [];
    return { bodies, client: { send: async (body: unknown): Promise<SendResult> => (bodies.push(body), results[Math.min(bodies.length - 1, results.length - 1)]) } };
  };

  it("counts each message sent and each that failed, and logs the status of a failure, nothing else", async () => {
    const { client: c } = client([{ ok: true, status: 200 }, { ok: false, status: 403 }]);
    const logs: Array<[string, Record<string, unknown>]> = [];

    const result = await fcmPublisher(c, "", (event, data) => logs.push([event, data]))([change(1), change(2)]);

    expect(result).toEqual({ sent: 1, failed: 1, results: [true, false] });
    expect(logs).toEqual([["push-send-failed", { status: 403 }]]);
  });

  it("sends no more than the cap in a tick, so the Worker's subrequest limit is left for polling", async () => {
    const { client: c, bodies } = client([{ ok: true, status: 200 }]);
    const many = Array.from({ length: MAX_MESSAGES_PER_TICK + 5 }, (_, i) => change(i + 1));
    const logs: Array<[string, Record<string, unknown>]> = [];

    const result = await fcmPublisher(c, "", (event, data) => logs.push([event, data]))(many);

    expect(bodies).toHaveLength(MAX_MESSAGES_PER_TICK);
    expect(result).toEqual({
      sent: MAX_MESSAGES_PER_TICK,
      failed: 5,
      results: [...Array(MAX_MESSAGES_PER_TICK).fill(true), ...Array(5).fill(false)],
    });
    expect(logs).toContainEqual(["push-capped", { dropped: 5 }]);
  });
});
