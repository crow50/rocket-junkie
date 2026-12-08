import { env, exports } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

describe("GET /health", () => {
  it("returns 200 with JSON that includes a version", async () => {
    const res = await exports.default.fetch("https://example.com/health");
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toContain("application/json");
    const body = await res.json<{ version: string }>();
    expect(typeof body.version).toBe("string");
    expect(body.version.length).toBeGreaterThan(0);
  });

  it("reports the labelled fallback `dev` when no version is injected", async () => {
    const res = await exports.default.fetch("https://example.com/health");
    expect(await res.json()).toEqual({ version: "dev" });
  });

  it("reports the injected version when one is supplied", async () => {
    const { default: worker } = await import("../src/index");
    const res = await worker.fetch(new Request("https://example.com/health"), {
      ...env,
      VERSION: "abc1234",
    });
    expect(await res.json()).toEqual({ version: "abc1234" });
  });

  it("returns 404 for unknown paths", async () => {
    const res = await exports.default.fetch("https://example.com/nope");
    expect(res.status).toBe(404);
  });
});
