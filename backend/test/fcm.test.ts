import { beforeAll, describe, expect, it } from "vitest";
import { FcmClient, PushConfigError } from "../src/push/fcm";

/** Seam: sending one message through FCM HTTP v1 with a service account (issue #17). No live calls. */
const FCM_URL = "https://fcm.googleapis.com/v1/projects/rocket-test/messages:send";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const body = { message: { condition: "'all' in topics", data: { type: "launch-update" } } };

let privateKeyPem = "";
let publicKey: CryptoKey;

beforeAll(async () => {
  const pair = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  publicKey = pair.publicKey;
  const pkcs8 = new Uint8Array((await crypto.subtle.exportKey("pkcs8", pair.privateKey)) as ArrayBuffer);
  const b64 = btoa(String.fromCharCode(...pkcs8)).replace(/(.{64})/g, "$1\n");
  privateKeyPem = `-----BEGIN PRIVATE KEY-----\n${b64}\n-----END PRIVATE KEY-----\n`;
});

const account = (over: Record<string, unknown> = {}) =>
  JSON.stringify({
    type: "service_account",
    project_id: "rocket-test",
    private_key_id: "key-1",
    private_key: privateKeyPem,
    client_email: "push@rocket-test.iam.gserviceaccount.com",
    token_uri: TOKEN_URL,
    ...over,
  });

interface Sent {
  url: string;
  init: RequestInit;
}

/** A fake Google: hands out numbered tokens, and answers FCM from `fcm` (the last reply repeats). */
function google(fcm: Array<number | Response> = [200]) {
  const sent: Sent[] = [];
  let tokens = 0;
  const replies = [...fcm];
  const fetchFake = (async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = String(input);
    sent.push({ url, init });
    if (url === TOKEN_URL) return Response.json({ access_token: `token-${++tokens}`, expires_in: 3600, token_type: "Bearer" });
    if (url === FCM_URL) {
      const next = replies.length > 1 ? replies.shift()! : replies[0];
      return next instanceof Response ? next.clone() : Response.json({ name: "projects/rocket-test/messages/1" }, { status: next });
    }
    return new Response("unexpected", { status: 400 });
  }) as typeof fetch;
  return { sent, fetch: fetchFake, tokensIssued: () => tokens };
}

const b64urlToBytes = (s: string) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
const claimsOf = (jwt: string) => JSON.parse(new TextDecoder().decode(b64urlToBytes(jwt.split(".")[1])));

describe("the access token", () => {
  it("is a JWT signed with the service account's key, exchanged at Google's token endpoint", async () => {
    const g = google();
    const client = new FcmClient({ serviceAccount: account(), fetch: g.fetch, now: () => 1_000_000 });

    await client.send(body);

    const request = g.sent[0];
    expect(request.url).toBe(TOKEN_URL);
    const form = new URLSearchParams(String(request.init.body));
    expect(form.get("grant_type")).toBe("urn:ietf:params:oauth:grant-type:jwt-bearer");
    const [header, claims, signature] = form.get("assertion")!.split(".");
    expect(JSON.parse(new TextDecoder().decode(b64urlToBytes(header)))).toEqual({ alg: "RS256", typ: "JWT", kid: "key-1" });
    expect(claimsOf(form.get("assertion")!)).toEqual({
      iss: "push@rocket-test.iam.gserviceaccount.com",
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: TOKEN_URL,
      iat: 1000,
      exp: 4600,
    });
    const signed = new TextEncoder().encode(`${header}.${claims}`);
    expect(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", publicKey, b64urlToBytes(signature), signed)).toBe(true);
  });

  it("is kept and reused until a minute before it runs out", async () => {
    const g = google();
    let now = 1_000_000;
    const client = new FcmClient({ serviceAccount: account(), fetch: g.fetch, now: () => now });

    await client.send(body);
    now += 3_000_000; // 50 minutes later
    await client.send(body);
    expect(g.tokensIssued()).toBe(1);

    now += 541_000; // 59 minutes and 1 second after the first
    await client.send(body);
    expect(g.tokensIssued()).toBe(2);
  });
});

describe("sending", () => {
  it("posts the message to the project's endpoint as the service account", async () => {
    const g = google();
    const client = new FcmClient({ serviceAccount: account(), fetch: g.fetch, now: () => 0 });

    const result = await client.send(body);

    expect(result).toEqual({ ok: true, status: 200 });
    const request = g.sent[1];
    expect(request.url).toBe(FCM_URL);
    expect(request.init.method).toBe("POST");
    expect(new Headers(request.init.headers).get("Authorization")).toBe("Bearer token-1");
    expect(new Headers(request.init.headers).get("Content-Type")).toBe("application/json");
    expect(JSON.parse(String(request.init.body))).toEqual(body);
  });

  it("gets a fresh token and tries once more when FCM says the token is no good", async () => {
    const g = google([401, 200]);
    const client = new FcmClient({ serviceAccount: account(), fetch: g.fetch, now: () => 0 });

    expect(await client.send(body)).toEqual({ ok: true, status: 200 });
    expect(g.tokensIssued()).toBe(2);
    expect(new Headers(g.sent[3].init.headers).get("Authorization")).toBe("Bearer token-2");
  });

  it("tries once more after a 429 or 5xx, and then reports the failure", async () => {
    for (const status of [429, 503]) {
      const g = google([status]);
      const client = new FcmClient({ serviceAccount: account(), fetch: g.fetch, now: () => 0 });

      expect(await client.send(body)).toEqual({ ok: false, status });
      expect(g.sent.filter((s) => s.url === FCM_URL)).toHaveLength(2);
    }
  });

  it("does not repeat a request FCM refuses as wrong", async () => {
    const g = google([400]);
    const client = new FcmClient({ serviceAccount: account(), fetch: g.fetch, now: () => 0 });

    expect(await client.send(body)).toEqual({ ok: false, status: 400 });
    expect(g.sent.filter((s) => s.url === FCM_URL)).toHaveLength(1);
  });

  it("reports a failed token exchange as a failure and says nothing of the key", async () => {
    const fetchFake = (async () => new Response("denied", { status: 400 })) as typeof fetch;
    const client = new FcmClient({ serviceAccount: account(), fetch: fetchFake, now: () => 0 });

    const result = await client.send(body);

    expect(result.ok).toBe(false);
    expect(JSON.stringify(result)).not.toContain("PRIVATE KEY");
  });
});

describe("the service account", () => {
  it("must be JSON with a key, an email, a project and a token endpoint", () => {
    for (const bad of ["not json", "{}", account({ private_key: undefined }), account({ project_id: "" }), account({ client_email: 3 })]) {
      expect(() => new FcmClient({ serviceAccount: bad, fetch, now: () => 0 })).toThrow(PushConfigError);
    }
  });

  it("must name Google's own token endpoint, so the key can never be sent anywhere else", () => {
    expect(() => new FcmClient({ serviceAccount: account({ token_uri: "https://evil.example/token" }), fetch, now: () => 0 })).toThrow(PushConfigError);
    expect(() => new FcmClient({ serviceAccount: account({ token_uri: "http://oauth2.googleapis.com/token" }), fetch, now: () => 0 })).toThrow(PushConfigError);
  });

  it("never puts the key in an error message", () => {
    try {
      new FcmClient({ serviceAccount: account({ project_id: "" }), fetch, now: () => 0 });
    } catch (e) {
      expect((e as Error).message).not.toContain("PRIVATE KEY");
    }
  });

  it("must be a project id that is safe to put in a URL", () => {
    expect(() => new FcmClient({ serviceAccount: account({ project_id: "a/../b" }), fetch, now: () => 0 })).toThrow(PushConfigError);
  });
});
