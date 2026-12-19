import * as Sentry from "@sentry/cloudflare";

// Error reporting to the owner's GlitchTip (docs/error-reporting.md). It follows the backend's
// logging policy (docs/security.md): an error is reported by its class, its stack and the deploy
// that threw it, and never with anything that came from a client. The DSN is the `SENTRY_DSN` Worker
// secret, so no DSN is in the repository, and without it nothing is sent.

/** Fixed line for a DSN we refuse; never the DSN itself. */
const DISABLED = "sentry-disabled: SENTRY_DSN is not a valid https DSN";

let warned = false;

/** The DSN from the `SENTRY_DSN` secret, or undefined: unset, or not an https DSN of the form key@host/project. */
export function readDsn(env: Record<string, unknown>): string | undefined {
  const value = env.SENTRY_DSN;
  if (typeof value !== "string" || value.trim() === "") return undefined;
  try {
    const url = new URL(value.trim());
    // https only (the events cross the public internet), with a public key and a numeric project id.
    if (url.protocol === "https:" && url.username !== "" && /^\/[0-9]+$/.test(url.pathname)) return value.trim();
  } catch {
    // fall through
  }
  if (!warned) {
    warned = true;
    console.warn(DISABLED);
  }
  return undefined;
}

/**
 * What may leave the Worker about an error: its class, stack frames, the release and the runtime.
 * Everything a request or a message can carry is removed here, after the SDK has added its own, so a
 * new SDK default cannot widen what is sent. `contexts` is an allow-list for the same reason.
 */
export function scrubEvent<E extends Sentry.ErrorEvent>(event: E): E {
  const scrubbed = event as Sentry.ErrorEvent & Record<string, unknown>;
  // The URL, query string, headers (IP, user agent), cookies, body and Cloudflare's `cf` (colo, country, position).
  delete scrubbed.request;
  delete scrubbed.user;
  delete scrubbed.server_name;
  // A route's path can be anything a client typed (docs/security.md logs only the matched pattern).
  delete scrubbed.transaction;
  // Messages echo request data, as the logging policy says, so only the class and the stack are kept.
  delete scrubbed.message;
  delete scrubbed.logentry;
  delete scrubbed.breadcrumbs;
  delete scrubbed.extra;
  delete scrubbed.tags;
  delete scrubbed.spans;

  for (const exception of scrubbed.exception?.values ?? []) {
    delete exception.value;
    if (exception.mechanism) delete exception.mechanism.data;
    for (const frame of exception.stacktrace?.frames ?? []) {
      delete frame.vars;
      delete frame.pre_context;
      delete frame.context_line;
      delete frame.post_context;
    }
  }

  const runtime = scrubbed.contexts?.runtime;
  scrubbed.contexts = runtime ? { runtime } : {};
  return event;
}

/**
 * `sendDefaultPii` no longer exists in SDK v11: `dataCollection` replaces it, and its defaults collect
 * headers, cookies, query parameters, bodies and user info. So every category is switched off here by name.
 * `ExhaustiveDataCollection` makes a new category in a later SDK a build error, to be decided on then.
 */
const dataCollection = {
  userInfo: false,
  cookies: false,
  httpHeaders: { request: false, response: false },
  httpBodies: [],
  urlQueryParams: false,
  graphQL: { document: false, variables: false },
  genAI: { inputs: false, outputs: false },
  mcp: { inputs: false, outputs: false },
  databaseQueryData: false,
  queues: false,
  stackFrameVariables: false,
  frameContextLines: 0,
} satisfies Sentry.ExhaustiveDataCollection;

/** Options for `withSentry`. `overrides` is for tests, which replace the transport. */
export function sentryOptions(env: Cloudflare.Env, overrides: Partial<Sentry.CloudflareOptions> = {}): Sentry.CloudflareOptions {
  // Reporting is never allowed to stop the Worker answering: an env that cannot be read just turns it off.
  let dsn: string | undefined;
  let release = "dev";
  try {
    dsn = readDsn(env as unknown as Record<string, unknown>);
    release = env.VERSION || "dev";
  } catch {
    dsn = undefined;
  }
  return {
    dsn,
    release: `rocket-junkie-backend@${release}`,
    environment: release === "dev" ? "development" : "production",
    dataCollection,
    // An error tracker only: no traces, spans, client reports or attachments.
    tracesSampleRate: 0,
    sendClientReports: false,
    beforeSend: (event) => scrubEvent(event),
    beforeBreadcrumb: () => null,
    ...overrides,
  };
}

/** Reports an error the Worker handled itself (the entry point's catch, a failed cron tick). Never throws. */
export function reportError(error: unknown): void {
  try {
    Sentry.captureException(error);
  } catch {
    // Reporting must never turn a handled error into a failure.
  }
}

/** Waits (briefly) for what was reported to leave, for work that outlives its handler, like a cron tick. */
export async function flushReports(): Promise<void> {
  try {
    await Sentry.flush(2000);
  } catch {
    // Same: best effort.
  }
}
