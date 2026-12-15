import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { runAutomation } from "../src/autosearch";
import { FREEZE_BATCH, freezeWholeSeries } from "../src/watchlist";
import { NOW, bootstrapAdmin, deps, replyToFetch, setNow, signInMember, type SessionBody } from "./fakes";

// TMDB est simulé. Les anciennes entrées « série entière » (`seasons = NULL`)
// sont figées une fois sur les saisons de leur fiche (2026-12-15).

const SHOW = { id: 202, name: "La Série", first_air_date: "2020-01-01", seasons: [{ season_number: 0 }, { season_number: 1 }, { season_number: 2 }, { season_number: 3 }] };
const OTHER = { id: 203, name: "L'Autre", first_air_date: "2021-01-01", seasons: [{ season_number: 1 }] };

let member: SessionBody;

beforeAll(async () => {
  await bootstrapAdmin();
  member = await signInMember("google", { subject: "membre-figer" });
});

beforeEach(async () => {
  setNow(NOW);
  replyToFetch((url) => {
    const path = new URL(url).pathname;
    if (path === "/3/tv/202") return new Response(JSON.stringify(SHOW));
    if (path === "/3/tv/203") return new Response(JSON.stringify(OTHER));
    if (/^\/3\/tv\/1[0-9]{3}$/.test(path)) return new Response(JSON.stringify(OTHER));
    return new Response("{}", { status: 500 });
  });
  await env.DB.batch([env.DB.prepare("DELETE FROM watchlist_items"), env.DB.prepare("DELETE FROM tmdb_cache")]);
});

async function entry(tmdbId: number, options: { deleted?: boolean; addedAt?: number } = {}) {
  await env.DB.prepare(
    `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, seasons, added_at, updated_at, deleted_at)
     VALUES (?, 'tv', ?, NULL, ?, ?, ?)`,
  )
    .bind(member.user.id, tmdbId, options.addedAt ?? NOW - 100, NOW - 100, options.deleted ? NOW - 50 : null)
    .run();
}

const seasonsOf = async (tmdbId: number) =>
  (
    await env.DB.prepare("SELECT seasons, updated_at FROM watchlist_items WHERE tmdb_id = ?")
      .bind(tmdbId)
      .first<{ seasons: string | null; updated_at: number }>()
  ) ?? null;

describe("séries « entières » figées", () => {
  it("fige les séries « entières » existantes, sans les spéciaux", async () => {
    await entry(202);
    expect(await freezeWholeSeries(env, deps.fetch, NOW)).toBe(1);
    expect(await seasonsOf(202)).toEqual({ seasons: "[1,2,3]", updated_at: NOW });
  });

  it("laisse une entrée retirée", async () => {
    await entry(202, { deleted: true });
    expect(await freezeWholeSeries(env, deps.fetch, NOW)).toBe(0);
    expect((await seasonsOf(202))?.seasons).toBeNull();
  });

  it("passe un titre dont TMDB échoue et convertit les autres", async () => {
    await entry(999, { addedAt: NOW - 200 });
    await entry(203);
    expect(await freezeWholeSeries(env, deps.fetch, NOW)).toBe(1);
    expect((await seasonsOf(999))?.seasons).toBeNull();
    expect((await seasonsOf(203))?.seasons).toBe("[1]");
  });

  it("fige d'un coup toutes les entrées d'un même titre", async () => {
    const other = await signInMember("google", { subject: "membre-figer-2" });
    await entry(202);
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, seasons, added_at, updated_at)
       VALUES (?, 'tv', 202, NULL, ?, ?)`,
    )
      .bind(other.user.id, NOW - 100, NOW - 100)
      .run();
    expect(await freezeWholeSeries(env, deps.fetch, NOW)).toBe(1);
    const { results } = await env.DB.prepare("SELECT seasons FROM watchlist_items WHERE tmdb_id = 202").all<{ seasons: string }>();
    expect(results.map((row) => row.seasons)).toEqual(["[1,2,3]", "[1,2,3]"]);
  });

  it(`au plus ${FREEZE_BATCH} titres par passage`, async () => {
    for (let i = 0; i < FREEZE_BATCH + 1; i += 1) await entry(1000 + i);
    expect(await freezeWholeSeries(env, deps.fetch, NOW)).toBe(FREEZE_BATCH);
    expect(await freezeWholeSeries(env, deps.fetch, NOW)).toBe(1);
  });

  it("tourne dans la tâche horaire, même sans réglages de l'administrateur", async () => {
    await entry(202);
    await runAutomation(env, deps.fetch, deps.push(env), NOW);
    expect((await seasonsOf(202))?.seasons).toBe("[1,2,3]");
  });
});
