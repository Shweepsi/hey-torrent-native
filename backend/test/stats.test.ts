import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { costMicros, monthOf } from "../src/aiusage";
import { runAutomation } from "../src/autosearch";
import { RECOMMEND_MODEL } from "../src/claude";
import { ALERT_AFTER } from "../src/monitoring";
import { median } from "../src/stats";
import { NOW, bootstrapAdmin, call, deps, pushes, replyToFetch, signInMember, type SessionBody } from "./fakes";

// Plex et Claude sont simulés : adresses en `.test`, clés factices.

const DAY = 86_400;
const MAIN_ID = "0b6f1c2e-3d4a-4b5c-8d9e-0f1a2b3c4d5e";
const PLEX = { url: "https://plex.test", token: "jeton-plex" };
const ANDROID_TOKEN = "fcm-token_ABCDEFGHIJKLMNOPQRSTUVWXYZ:0123456789";

let admin: SessionBody;
let member: SessionBody;

beforeAll(async () => {
  admin = await bootstrapAdmin();
  member = await signInMember("google", { subject: "membre-stats" });
  const response = await call("PUT", "/v1/devices", { platform: "android", token: ANDROID_TOKEN }, admin.access_token);
  expect(response.status).toBe(204);
});

beforeEach(async () => {
  pushes.length = 0;
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items"),
    env.DB.prepare("DELETE FROM requests"),
    env.DB.prepare("DELETE FROM ai_usage"),
    env.DB.prepare("DELETE FROM service_alerts"),
    env.DB.prepare("DELETE FROM credentials"),
    env.DB.prepare(
      "UPDATE automation SET searched_at = NULL, source_reports = NULL, assistant_status = NULL, plex_synced_at = NULL, plex_status = NULL, ran_at = NULL",
    ),
  ]);
});

async function saveSettings(settings: Record<string, unknown>) {
  const response = await call("PUT", "/v1/admin/settings", { settings: JSON.stringify(settings) }, admin.access_token);
  expect(response.status).toBe(200);
}

async function insertRequest(id: string, mediaType: "movie" | "tv", status: string, createdAt: number, availableAt: number | null = null) {
  await env.DB.prepare(
    `INSERT INTO requests (id, media_type, tmdb_id, title, year, status, created_at, updated_at, available_at, waiting_since)
     VALUES (?1, ?2, ?3, ?1, 2024, ?4, ?5, COALESCE(?6, ?5), ?6, ?5)`,
  )
    .bind(id, mediaType, Math.floor(Math.random() * 1e6), status, createdAt, availableAt)
    .run();
}

async function follow(userId: string, requestId: string, addedAt: number) {
  await env.DB.prepare(
    `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, added_at, updated_at)
     SELECT ?1, media_type, tmdb_id, id, ?3, ?3 FROM requests WHERE id = ?2`,
  )
    .bind(userId, requestId, addedAt)
    .run();
}

interface Stats {
  circle: Record<string, number>;
  queue: Record<string, number>;
  periods: Record<"last_30_days" | "all_time", Record<string, unknown> & { top: { title: string; followers: number }[] }>;
  ai: { month: string; cost_micros: number; calls: number; by_use: { kind: string; calls: number }[] };
  services: { service: string; state: string; since: number | null }[];
}

async function stats(token = admin.access_token): Promise<Stats> {
  const response = await call("GET", "/v1/admin/stats", undefined, token);
  expect(response.status).toBe(200);
  return (await response.json()) as Stats;
}

const run = (now = NOW) => runAutomation(env, deps.fetch, deps.push(env), now);

describe("statistiques", () => {
  it("réservées à l'administrateur", async () => {
    const response = await call("GET", "/v1/admin/stats", undefined, member.access_token);
    expect(response.status).toBe(403);
  });

  it("compte le cercle, les demandes des 30 jours et depuis le début", async () => {
    await insertRequest("ancien", "movie", "available", NOW - 90 * DAY, NOW - 80 * DAY);
    await insertRequest("recent", "tv", "available", NOW - 10 * DAY, NOW - 6 * DAY);
    await insertRequest("rapide", "movie", "available", NOW - 5 * DAY, NOW - 3 * DAY);
    await insertRequest("attend", "movie", "requested", NOW - 30 * DAY + 3600);
    await insertRequest("refus", "movie", "refused", NOW - 2 * DAY);
    await follow(admin.user.id, "recent", NOW - 9 * DAY);
    await follow(member.user.id, "recent", NOW - 8 * DAY);
    await follow(member.user.id, "ancien", NOW - 85 * DAY);

    const body = await stats();
    expect(body.circle).toMatchObject({ members: 2, associated: 2, free: 0, active_7_days: 2, active_30_days: 2, android: 1, ios: 0 });
    expect(body.queue).toMatchObject({ waiting: 1, in_progress: 0, waiting_long: 1 });
    expect(body.periods.last_30_days).toMatchObject({
      added: 4,
      added_movies: 3,
      added_series: 1,
      available: 2,
      refused: 1,
      // Délais de 2 et 4 jours : médiane 3 jours.
      median_delay: 3 * DAY,
    });
    expect(body.periods.last_30_days.top.map((t) => [t.title, t.followers])).toEqual([["recent", 2]]);
    expect(body.periods.all_time).toMatchObject({ added: 5, available: 3, median_delay: 4 * DAY });
    expect(body.periods.all_time.top.map((t) => t.title)).toEqual(["recent", "ancien"]);
  });

  it("une arrivée sur Plex marquée à la main date la demande", async () => {
    await insertRequest(MAIN_ID, "movie", "requested", NOW - DAY);
    const response = await call("POST", `/v1/admin/requests/${MAIN_ID}/available`, {}, admin.access_token);
    expect(response.status).toBe(200);
    const row = await env.DB.prepare("SELECT available_at FROM requests WHERE id = ?").bind(MAIN_ID).first<{ available_at: number }>();
    expect(row?.available_at).toBe(NOW);
  });

  it("médiane d'une liste triée", () => {
    expect(median([])).toBeNull();
    expect(median([5])).toBe(5);
    expect(median([1, 2, 10])).toBe(2);
    expect(median([1, 3])).toBe(2);
  });
});

describe("coût de Claude", () => {
  it("chaque recommandation compte ses jetons dans le mois", async () => {
    await saveSettings({ anthropic_api_key: "cle-de-test" });
    replyToFetch(() =>
      Response.json({
        id: "msg_test",
        type: "message",
        role: "assistant",
        model: RECOMMEND_MODEL,
        content: [{ type: "text", text: JSON.stringify({ choice: "r1", reason: "Bonne qualité." }) }],
        stop_reason: "end_turn",
        stop_sequence: null,
        usage: { input_tokens: 10_000, output_tokens: 1_000 },
      }),
    );
    const query = { media_type: "movie", title: "Le Film", year: 2024, releases: [{ id: "r1", title: "Le.Film.2024.1080p" }] };
    for (let i = 0; i < 2; i++) {
      expect((await call("POST", "/v1/admin/recommend", query, admin.access_token)).status).toBe(200);
    }
    const body = await stats();
    // 10 000 jetons à 4 $ et 1 000 à 20 $ le million : 0,06 $ par appel.
    expect(body.ai).toMatchObject({ month: monthOf(NOW), calls: 2, cost_micros: 120_000 });
    expect(body.ai.by_use).toEqual([{ kind: "recommend", calls: 2, cost_micros: 120_000 }]);
  });

  it("le cache et un modèle inconnu se comptent", () => {
    const usage = { input_tokens: 0, output_tokens: 0, cache_creation_input_tokens: 1_000_000, cache_read_input_tokens: 1_000_000 };
    expect(costMicros(RECOMMEND_MODEL, usage as never)).toBe(5_200_000);
    expect(costMicros("modele-inconnu", { input_tokens: 1_000_000, output_tokens: 0 } as never)).toBe(4_000_000);
  });
});

describe("surveillance des services", () => {
  const plexDown = () => replyToFetch(() => new Response("", { status: 502 }));

  it("la tâche horaire laisse une preuve de vie", async () => {
    await run(NOW - 3 * 3600);
    let tasks = (await stats()).services.find((s) => s.service === "tasks");
    expect(tasks).toMatchObject({ state: "down", since: NOW - 3 * 3600 });
    await run();
    tasks = (await stats()).services.find((s) => s.service === "tasks");
    expect(tasks).toMatchObject({ state: "ok", since: null });
  });

  it("Plex en panne depuis 2 h : une seule alerte, puis plus rien jusqu'à la panne suivante", async () => {
    await saveSettings({ plex: PLEX });
    plexDown();
    await run(NOW);
    expect(pushes).toHaveLength(0);
    const plex = (await stats()).services.find((s) => s.service === "plex");
    expect(plex).toMatchObject({ state: "down", since: NOW });

    await run(NOW + ALERT_AFTER);
    expect(pushes.map((p) => p.message.bodyKey)).toEqual(["push_service_plex_down"]);
    await run(NOW + 3 * ALERT_AFTER);
    expect(pushes).toHaveLength(1);

    // Plex revient : la panne est oubliée.
    await env.DB.prepare("UPDATE automation SET plex_status = 'ok'").run();
    await env.DB.prepare("UPDATE automation SET plex_synced_at = ?").bind(NOW + 4 * ALERT_AFTER).run();
    await run(NOW + 4 * ALERT_AFTER);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM service_alerts").first()).toEqual({ n: 0 });
  });

  it("clé Claude refusée : alerte tout de suite", async () => {
    await saveSettings({ anthropic_api_key: "cle-de-test" });
    await env.DB.prepare("UPDATE automation SET assistant_status = 'auth_failed'").run();
    await run();
    expect(pushes.map((p) => p.message.bodyKey)).toEqual(["push_service_assistant_down"]);
    const assistant = (await stats()).services.find((s) => s.service === "assistant");
    expect(assistant).toMatchObject({ state: "down", since: NOW });
  });

  it("un service non réglé est éteint, sans alerte", async () => {
    await saveSettings({});
    await run();
    const body = await stats();
    expect(body.services.filter((s) => s.service !== "tasks").map((s) => s.state)).toEqual(["off", "off", "off"]);
    expect(pushes).toHaveLength(0);
  });
});
