import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

describe("D1 migrations", () => {
  it("applied the placeholder migration to the local database", async () => {
    const row = await env.DB.prepare(
      "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'schema_info'",
    ).first();
    expect(row).not.toBeNull();
  });

  it("recorded the migration in the migrations table", async () => {
    const { results } = await env.DB.prepare(
      "SELECT name FROM d1_migrations ORDER BY id",
    ).all<{ name: string }>();
    expect(results.map((r) => r.name)).toContain("0001_placeholder.sql");
  });

  it("lets the placeholder table be written and read", async () => {
    await env.DB.prepare("INSERT INTO schema_info (note) VALUES (?)").bind("hello").run();
    const row = await env.DB.prepare("SELECT note FROM schema_info").first<{ note: string }>();
    expect(row?.note).toBe("hello");
  });
});
