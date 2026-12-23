import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { NOW, call, signInMember } from "./fakes";

// Relance de l'accord IA (migration 0018), rejouée sur une base remplie.

describe("relance de l'accord IA (migration 0018)", () => {
  it("repose la question à qui n'a pas activé l'IA, sans toucher aux accords donnés", async () => {
    const accepted = await signInMember("google", { subject: "oui", email: "oui@example.com" });
    const declined = await signInMember("google", { subject: "non", email: "non@example.com" });
    await call("PUT", "/v1/me/ai-consent", { granted: true }, accepted.access_token);
    await call("PUT", "/v1/me/ai-consent", { granted: false }, declined.access_token);
    await env.DB.prepare(
      `INSERT INTO users (id, role, display_name, status, plex_mode, ai_consent_answered_at, status_changed_at, created_at, updated_at)
       VALUES ('demo', 'member', 'Démo', 'active', 1, ?1, ?1, ?1, ?1)`,
    )
      .bind(NOW)
      .run();

    const reask = env.TEST_MIGRATIONS.find((migration) => migration.name.startsWith("0018_"));
    if (!reask) throw new Error("migration 0018 introuvable");
    await env.DB.batch(reask.queries.map((query) => env.DB.prepare(query)));

    const me = async (token: string) => ((await (await call("GET", "/v1/me", undefined, token)).json()) as { user: unknown }).user;
    // Personne n'est activé d'office : la question revient, sans accord.
    expect(await me(declined.access_token)).toMatchObject({ ai_consent: false, ai_consent_answered: false });
    expect(await me(accepted.access_token)).toMatchObject({ ai_consent: true, ai_consent_answered: true });
    // Le compte de démonstration des relecteurs ne bouge pas.
    expect(await env.DB.prepare("SELECT ai_consent_answered_at FROM users WHERE id = 'demo'").first()).toEqual({
      ai_consent_answered_at: NOW,
    });

    // Un nouveau refus est gardé.
    await call("PUT", "/v1/me/ai-consent", { granted: false }, declined.access_token);
    expect(await me(declined.access_token)).toMatchObject({ ai_consent: false, ai_consent_answered: true });
  });
});
