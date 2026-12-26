import { describe, expect, it } from "vitest";
import expected from "./fixtures/push/event-update.json";
import { detectEventChanges } from "../src/push/changes";
import { eventUpdateMessage, type EventPushChange } from "../src/push/message";
import { fcmEventPublisher, mergeEventChanges, MAX_EVENT_MESSAGES_PER_TICK } from "../src/push/publisher";
import type { SendResult } from "../src/push/fcm";

/** Seam: what makes an Event change worth a message, and the message a phone receives (#116, docs/push.md). */
const change = (id = 12, over: Partial<EventPushChange> = {}): EventPushChange => ({
  event: { id, name: "US EVA-103", typeName: "Spacewalk", date: "2026-12-29T13:00:00Z", datePrecision: "Minute" },
  kinds: ["date", "stream-live"],
  ...over,
});

describe("the Event message", () => {
  it("is the shared fixture, data only, to the one events topic, replacing an older one about the same Event", () => {
    const { _comment, ...fixture } = expected;
    expect(_comment).toBeTruthy();
    expect(eventUpdateMessage(change())).toEqual(fixture);
  });

  it("carries a prefix on the topic, and empty strings for what is not known", () => {
    const message = eventUpdateMessage(change(12, { event: { id: 12, name: "X", typeName: null, date: null, datePrecision: null }, kinds: ["stream-ended"] }), "test-") as {
      message: { condition: string; data: Record<string, string> };
    };
    expect(message.message.condition).toBe("'test-events' in topics");
    expect(message.message.data).toMatchObject({ eventType: "", date: "", datePrecision: "", change: "stream-ended" });
  });
});

describe("what changes are worth a message", () => {
  const view = (date: string | null, datePrecision: string | null, webcastLive: number | null = 0) => ({ date, datePrecision, webcastLive });

  it("a date moved between two hour-known dates, or one that gains or loses an hour-known date", () => {
    expect(detectEventChanges(view("2026-12-29T13:00:00Z", "Minute"), view("2026-12-29T15:00:00Z", "Minute"))).toEqual(["date"]);
    expect(detectEventChanges(view("2026-12-29T13:00:00Z", "Minute"), view("2026-12-29T13:00:00Z", "Day"))).toEqual(["date"]);
    expect(detectEventChanges(view("2026-12-29T00:00:00Z", "Day"), view("2026-12-29T13:00:00Z", "Hour"))).toEqual(["date"]);
  });

  it("not a placeholder date shifting, nor a change that is not about the date", () => {
    expect(detectEventChanges(view("2026-12-29T00:00:00Z", "Day"), view("2026-12-30T00:00:00Z", "Day"))).toEqual([]);
    expect(detectEventChanges(view("2026-12-29T13:00:00Z", "Minute"), view("2026-12-29T13:00:00Z", "Minute"))).toEqual([]);
  });

  it("the webcast turning on, and off after it was on, but not a flag never stated", () => {
    expect(detectEventChanges(view(null, null, 0), view(null, null, 1))).toEqual(["stream-live"]);
    expect(detectEventChanges(view(null, null, null), view(null, null, 1))).toEqual(["stream-live"]);
    expect(detectEventChanges(view(null, null, 1), view(null, null, 0))).toEqual(["stream-ended"]);
    expect(detectEventChanges(view(null, null, null), view(null, null, 0))).toEqual([]);
  });
});

describe("sending Event messages", () => {
  const sender = (results: SendResult[]) => {
    const bodies: unknown[] = [];
    return { bodies, client: { send: async (body: unknown): Promise<SendResult> => (bodies.push(body), results[Math.min(bodies.length - 1, results.length - 1)]) } };
  };

  it("merges changes to one Event into one message with every kind in a fixed order", () => {
    const merged = mergeEventChanges([change(1, { kinds: ["stream-live"] }), change(2), change(1, { kinds: ["date"] })]);
    expect(merged.map((c) => c.event.id)).toEqual([1, 2]);
    expect(merged[0].kinds).toEqual(["date", "stream-live"]);
  });

  it("counts what was sent and what failed, logging the status and nothing else", async () => {
    const { client } = sender([{ ok: true, status: 200 }, { ok: false, status: 403 }]);
    const logs: Array<[string, Record<string, unknown>]> = [];
    const result = await fcmEventPublisher(client, "", (event, data) => logs.push([event, data]))([change(1), change(2)]);
    expect(result).toEqual({ sent: 1, failed: 1, results: [true, false] });
    expect(logs).toEqual([["push-send-failed", { status: 403, kind: "event" }]]);
  });

  it("sends at most a few a tick and counts the rest as failed", async () => {
    const { client, bodies } = sender([{ ok: true, status: 200 }]);
    const many = Array.from({ length: MAX_EVENT_MESSAGES_PER_TICK + 3 }, (_, i) => change(i + 1));
    const result = await fcmEventPublisher(client, "", () => {})(many);
    expect(bodies).toHaveLength(MAX_EVENT_MESSAGES_PER_TICK);
    expect(result).toMatchObject({ sent: MAX_EVENT_MESSAGES_PER_TICK, failed: 3 });
  });
});
