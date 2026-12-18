// Sending a message through Firebase Cloud Messaging's HTTP v1 API from the Worker (issue #17). The
// service account is a Worker secret (FCM_SERVICE_ACCOUNT): it is never in the repository, and nothing
// here logs the key, the signed assertion or the access token.

export class PushConfigError extends Error {
  override name = "PushConfigError";
}

/** The only host the service account's key may be sent to, as a signed assertion. */
const TOKEN_HOST = "oauth2.googleapis.com";
const SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const TOKEN_LIFETIME_SECONDS = 3600;
/** A token is replaced this long before it runs out. */
const TOKEN_MARGIN_MS = 60_000;

export interface FcmDeps {
  /** The contents of the service account's JSON key file. */
  serviceAccount: string;
  fetch: typeof fetch;
  /** Injected clock, in milliseconds. */
  now: () => number;
}

export interface SendResult {
  ok: boolean;
  /** The HTTP status of the last attempt, or 0 when none was made or it could not be reached. */
  status: number;
}

interface ServiceAccount {
  projectId: string;
  keyId: string | undefined;
  email: string;
  privateKey: string;
  tokenUri: string;
}

function parseServiceAccount(json: string): ServiceAccount {
  let raw: Record<string, unknown>;
  try {
    raw = JSON.parse(json);
  } catch {
    throw new PushConfigError("The service account is not JSON");
  }
  const field = (k: string) => (typeof raw?.[k] === "string" && (raw[k] as string).trim() ? (raw[k] as string) : null);
  const projectId = field("project_id");
  const email = field("client_email");
  const privateKey = field("private_key");
  const tokenUri = field("token_uri");
  if (!projectId || !email || !privateKey || !tokenUri) {
    throw new PushConfigError("The service account needs project_id, client_email, private_key and token_uri");
  }
  // The project id goes into a URL path.
  if (!/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(projectId)) throw new PushConfigError("The project id is not a valid Firebase project id");
  let host: URL;
  try {
    host = new URL(tokenUri);
  } catch {
    throw new PushConfigError("The token endpoint is not a URL");
  }
  if (host.protocol !== "https:" || host.hostname !== TOKEN_HOST) {
    throw new PushConfigError(`The token endpoint must be https://${TOKEN_HOST}/...`);
  }
  return { projectId, keyId: field("private_key_id") ?? undefined, email, privateKey, tokenUri };
}

const b64url = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const b64urlJson = (v: unknown) => b64url(new TextEncoder().encode(JSON.stringify(v)));

async function importKey(pem: string): Promise<CryptoKey> {
  const der = atob(pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\s+/g, ""));
  const bytes = Uint8Array.from(der, (c) => c.charCodeAt(0));
  return crypto.subtle.importKey("pkcs8", bytes, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
}

export class FcmClient {
  readonly #deps: FcmDeps;
  readonly #account: ServiceAccount;
  #key: Promise<CryptoKey> | null = null;
  #token: { value: string; expiresAt: number } | null = null;

  /** Throws [PushConfigError] for a service account that is unusable or names another token endpoint. */
  constructor(deps: FcmDeps) {
    this.#deps = deps;
    this.#account = parseServiceAccount(deps.serviceAccount);
  }

  get projectId(): string {
    return this.#account.projectId;
  }

  async #accessToken(forceNew: boolean): Promise<string | null> {
    const now = this.#deps.now();
    if (!forceNew && this.#token && now < this.#token.expiresAt - TOKEN_MARGIN_MS) return this.#token.value;
    const { email, keyId, tokenUri } = this.#account;
    const iat = Math.floor(now / 1000);
    const header = b64urlJson({ alg: "RS256", typ: "JWT", ...(keyId ? { kid: keyId } : {}) });
    const claims = b64urlJson({ iss: email, scope: SCOPE, aud: tokenUri, iat, exp: iat + TOKEN_LIFETIME_SECONDS });
    this.#key ??= importKey(this.#account.privateKey);
    const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", await this.#key, new TextEncoder().encode(`${header}.${claims}`));
    const assertion = `${header}.${claims}.${b64url(new Uint8Array(signature))}`;
    const response = await this.#deps.fetch(tokenUri, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }).toString(),
    });
    if (!response.ok) return null;
    const granted = (await response.json()) as { access_token?: unknown; expires_in?: unknown };
    if (typeof granted.access_token !== "string") return null;
    const lifetime = typeof granted.expires_in === "number" ? granted.expires_in : TOKEN_LIFETIME_SECONDS;
    this.#token = { value: granted.access_token, expiresAt: now + lifetime * 1000 };
    return this.#token.value;
  }

  /**
   * Sends one FCM v1 request body. A token FCM refuses is replaced once, and a 429 or 5xx is tried once
   * more; any other refusal is final. Never throws for a response or a network failure: the result says.
   */
  async send(body: unknown): Promise<SendResult> {
    const url = `https://fcm.googleapis.com/v1/projects/${this.#account.projectId}/messages:send`;
    let status = 0;
    let freshToken = false;
    for (let attempt = 0; attempt < 2; attempt++) {
      try {
        const token = await this.#accessToken(freshToken);
        if (!token) return { ok: false, status: 0 };
        const response = await this.#deps.fetch(url, {
          method: "POST",
          headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
          body: JSON.stringify(body),
        });
        status = response.status;
        if (response.ok) return { ok: true, status };
        if (status === 401) freshToken = true;
        else if (status !== 429 && status < 500) return { ok: false, status };
      } catch {
        status = 0;
      }
    }
    return { ok: false, status };
  }
}
