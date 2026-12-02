import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { NOW, bootstrapAdmin, call, signInMember } from "./fakes";

// Remise à zéro avant l'ouverture au public (migration 0014) : rejouée ici sur
// une base remplie comme celle de la période de test.

async function count(sql: string): Promise<number> {
  return (await env.DB.prepare(`SELECT COUNT(*) AS n FROM (${sql})`).first<{ n: number }>())?.n ?? -1;
}

describe("remise à zéro (migration 0014)", () => {
  it("efface les comptes de test et les demandes, garde l'administrateur et ses réglages", async () => {
    const admin = await bootstrapAdmin();
    const member = await signInMember("google", { subject: "testeur", email: "testeur@example.com" });
    const follow = (userId: string) =>
      env.DB.prepare(
        `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, added_at, updated_at)
         VALUES (?, 'movie', 603, 'r-603', ?2, ?2)`,
      ).bind(userId, NOW);
    await env.DB.batch([
      env.DB.prepare(
        `INSERT INTO requests (id, media_type, tmdb_id, title, created_at, updated_at)
         VALUES ('r-603', 'movie', 603, 'Matrix', ?1, ?1)`,
      ).bind(NOW),
      follow(admin.user.id),
      follow(member.user.id),
    ]);
    await call("PUT", "/v1/devices", { platform: "android", token: "fcm-remise_ABCDEFGHIJKLMNOPQRSTUVWX" }, member.access_token);
    await env.DB.batch([
      env.DB.prepare("INSERT INTO credentials (user_id, iv, ciphertext, updated_at) VALUES (?, 'iv', 'chiffre', ?)").bind(admin.user.id, NOW),
      env.DB.prepare("INSERT INTO webhook_tokens (token_hash, created_by, created_at) VALUES ('h', ?, ?)").bind(admin.user.id, NOW),
      env.DB.prepare("INSERT INTO allowed_emails (email, created_at) VALUES ('proche@example.com', ?)").bind(NOW),
      env.DB.prepare("INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at) VALUES ('movie', 603, ?1, ?1)").bind(NOW),
      env.DB.prepare("INSERT INTO ai_usage (month, kind, calls) VALUES ('2026-12', 'picks', 3)"),
      env.DB.prepare("INSERT INTO picks (user_id, titles, generated_at) VALUES (?, '[]', ?)").bind(member.user.id, NOW),
      env.DB.prepare("INSERT INTO picks (user_id, titles, generated_at) VALUES (?, '[]', ?)").bind(admin.user.id, NOW),
      env.DB.prepare("INSERT INTO plex_history (user_id, media_type, tmdb_id, viewed_at) VALUES (?, 'movie', 11, ?)").bind(member.user.id, NOW),
      env.DB.prepare("INSERT INTO ai_searches (user_id, searched_at) VALUES (?, ?)").bind(member.user.id, NOW),
    ]);
    expect(await count("SELECT 1 FROM requests")).toBe(1);

    const reset = env.TEST_MIGRATIONS.find((migration) => migration.name.startsWith("0014_"));
    if (!reset) throw new Error("migration 0014 introuvable");
    await env.DB.batch(reset.queries.map((query) => env.DB.prepare(query)));

    expect(await count("SELECT 1 FROM users")).toBe(1);
    expect(await env.DB.prepare("SELECT id, role, plex_mode FROM users").first()).toEqual({
      id: admin.user.id,
      role: "admin",
      plex_mode: 1,
    });
    for (const table of ["watchlist_items", "requests", "notified", "devices", "ai_searches"]) {
      expect(await count(`SELECT 1 FROM ${table}`), table).toBe(0);
    }
    for (const table of ["identities", "sessions", "picks"]) {
      expect(await count(`SELECT 1 FROM ${table} WHERE user_id <> '${admin.user.id}'`), table).toBe(0);
      expect(await count(`SELECT 1 FROM ${table} WHERE user_id = '${admin.user.id}'`), table).toBeGreaterThan(0);
    }
    expect(await count("SELECT 1 FROM plex_history")).toBe(0);
    for (const table of ["credentials", "webhook_tokens", "allowed_emails", "library", "ai_usage", "automation"]) {
      expect(await count(`SELECT 1 FROM ${table}`), table).toBe(1);
    }

    // L'administrateur reste connecté ; l'ancien testeur ne l'est plus.
    expect((await call("GET", "/v1/me", undefined, admin.access_token)).status).toBe(200);
    expect((await call("POST", "/v1/auth/refresh", { refresh_token: member.refresh_token })).status).toBe(401);
  });
});
