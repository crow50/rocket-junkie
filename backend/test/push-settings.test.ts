import { beforeAll, describe, expect, it } from "vitest";
import { pushPublisher } from "../src/push/settings";
import type { PushChange } from "../src/push/message";

/** Seam: whether the Worker pushes at all, from its secret and vars (issue #17). The secret is never in the repo. */
const change: PushChange = {
  launch: { id: 7, name: "Falcon 9", status: "On Hold", targetTime: "2026-12-13T03:15:00Z", targetTimePrecision: "Minute", agencySourceId: "121" },
  padSourceId: "80",
  kinds: ["status"],
};

let keyPem = "";
beforeAll(async () => {
  const pair = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const pkcs8 = new Uint8Array((await crypto.subtle.exportKey("pkcs8", pair.privateKey)) as ArrayBuffer);
  keyPem = `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...pkcs8))}\n-----END PRIVATE KEY-----\n`;
});

const secret = () =>
  JSON.stringify({
    project_id: "rocket-test",
    private_key_id: "k",
    private_key: keyPem,
    client_email: "push@rocket-test.iam.gserviceaccount.com",
    token_uri: "https://oauth2.googleapis.com/token",
  });

function setup(env: Record<string, unknown>) {
  const logs: Array<[string, Record<string, unknown>]> = [];
  const requests: Array<{ url: string; body: string }> = [];
  const fetchFake = (async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = String(input);
    requests.push({ url, body: String(init.body ?? "") });
    return url.includes("oauth2") ? Response.json({ access_token: "t", expires_in: 3600 }) : Response.json({ name: "x" });
  }) as typeof fetch;
  const publish = pushPublisher(env, fetchFake, () => 0, (event, data) => logs.push([event, data]));
  return { publish, logs, requests };
}

describe("whether the Worker pushes", () => {
  it("does not, and says nothing, while there is no service account secret", () => {
    for (const env of [{}, { FCM_SERVICE_ACCOUNT: "" }, { FCM_SERVICE_ACCOUNT: "   " }]) {
      const { publish, logs } = setup(env);
      expect(publish).toBeUndefined();
      expect(logs).toEqual([]);
    }
  });

  it("does not, and logs why without the key, when the secret is unusable, so polling carries on", () => {
    const { publish, logs } = setup({ FCM_SERVICE_ACCOUNT: JSON.stringify({ project_id: "rocket-test", private_key: keyPem }) });

    expect(publish).toBeUndefined();
    expect(logs).toHaveLength(1);
    expect(logs[0][0]).toBe("push-disabled");
    expect(JSON.stringify(logs)).not.toContain("PRIVATE KEY");
  });

  it("does, with a good secret, sending each change to its topics", async () => {
    const { publish, requests } = setup({ FCM_SERVICE_ACCOUNT: secret() });

    expect(await publish!([change])).toEqual({ sent: 1, failed: 0, results: [true] });

    const sent = requests.find((r) => r.url.includes("fcm.googleapis.com"))!;
    expect(JSON.parse(sent.body).message.condition).toBe("'all' in topics || 'pad-80' in topics || 'agency-121' in topics");
  });

  it("also sends Event changes to the events topic, with the same prefix and one access token (#116)", async () => {
    const { publish, requests } = setup({ FCM_SERVICE_ACCOUNT: secret(), PUSH_TOPIC_PREFIX: "test-" });
    const event = { event: { id: 12, name: "US EVA-103", typeName: "Spacewalk", date: "2026-12-29T13:00:00Z", datePrecision: "Minute" }, kinds: ["date" as const] };

    await publish!([change]);
    expect(await publish!.events!([event])).toEqual({ sent: 1, failed: 0, results: [true] });

    const sent = requests.filter((r) => r.url.includes("fcm.googleapis.com")).map((r) => JSON.parse(r.body).message);
    expect(sent[1].condition).toBe("'test-events' in topics");
    expect(requests.filter((r) => r.url.includes("oauth2"))).toHaveLength(1);
  });

  it("puts the configured prefix on every topic, so a test deploy never reaches real phones", async () => {
    const { publish, requests } = setup({ FCM_SERVICE_ACCOUNT: secret(), PUSH_TOPIC_PREFIX: "test-" });

    await publish!([change]);

    const sent = requests.find((r) => r.url.includes("fcm.googleapis.com"))!;
    expect(JSON.parse(sent.body).message.condition).toBe("'test-all' in topics || 'test-pad-80' in topics || 'test-agency-121' in topics");
  });

  it("does not, and logs why, when the prefix has characters a topic cannot", () => {
    const { publish, logs } = setup({ FCM_SERVICE_ACCOUNT: secret(), PUSH_TOPIC_PREFIX: "bad prefix/" });

    expect(publish).toBeUndefined();
    expect(logs[0][0]).toBe("push-disabled");
  });
});
