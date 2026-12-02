import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { MAX_FOR_YOU, MAX_RECENT, rankRecommendations } from "../src/discover";
import { NOW, bootstrapAdmin, call, fetchCalls, replyToFetch, setNow, signIn, signInMember, type SessionBody } from "./fakes";

// TMDB est simulé : chaque fiche est servie par `replyToFetch` selon son chemin.

interface Listed {
  id: number;
  media_type: string;
  title?: string;
  name?: string;
  genre_ids?: number[];
}

const rec = (id: number, extra: Record<string, unknown> = {}) => ({
  id,
  media_type: "movie",
  title: `Film ${id}`,
  poster_path: `/p${id}.jpg`,
  vote_count: 500,
  original_language: "en",
  ...extra,
});

let titles: Record<string, unknown>;
let member: SessionBody;
let other: SessionBody;

beforeAll(async () => {
  await bootstrapAdmin();
  member = await signInMember("google", { subject: "decouverte-1" });
  other = await signInMember("google", { subject: "decouverte-2" });
});

beforeEach(async () => {
  setNow(NOW);
  fetchCalls.length = 0;
  titles = {};
  replyToFetch((url) => {
    const body = titles[new URL(url).pathname];
    return body ? new Response(JSON.stringify(body)) : new Response('{"status_code":34}', { status: 404 });
  });
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items"),
    env.DB.prepare("DELETE FROM requests"),
    env.DB.prepare("DELETE FROM tmdb_cache"),
    env.DB.prepare("DELETE FROM library"),
  ]);
});

const get = (path: string, session: SessionBody | null = member) => call("GET", path, undefined, session?.access_token);

async function results(path: string, session: SessionBody = member): Promise<Listed[]> {
  const response = await get(path, session);
  expect(response.status).toBe(200);
  return ((await response.json()) as { results: Listed[] }).results;
}

async function inLibrary(mediaType: string, tmdbId: number, addedAt: number | null) {
  await env.DB.prepare("INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at, added_at) VALUES (?, ?, ?, ?, ?)")
    .bind(mediaType, tmdbId, NOW, NOW, addedAt)
    .run();
}

async function inWatchlist(session: SessionBody, mediaType: string, tmdbId: number, addedAt: number, deleted = false) {
  await env.DB.prepare(
    `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, added_at, updated_at, deleted_at) VALUES (?, ?, ?, ?, ?, ?)`,
  )
    .bind(session.user.id, mediaType, tmdbId, addedAt, addedAt, deleted ? addedAt : null)
    .run();
}

describe("accès", () => {
  it("exige un compte accepté", async () => {
    for (const path of ["/v1/library", "/v1/library/recent", "/v1/discover/for-you"]) {
      expect((await get(path, null)).status, path).toBe(401);
      expect((await call("POST", path, {}, member.access_token)).status, path).toBe(404);
    }
  });
});

describe("GET /v1/library", () => {
  it("rend les identifiants présents sur Plex, par type", async () => {
    expect(await (await get("/v1/library")).json()).toEqual({ movie: [], tv: [] });
    await inLibrary("movie", 603, NOW);
    await inLibrary("movie", 11, null);
    await inLibrary("tv", 1399, NOW);
    expect(await (await get("/v1/library")).json()).toEqual({ movie: [11, 603], tv: [1399] });
    expect(fetchCalls).toHaveLength(0);
  });
});

describe("GET /v1/library/recent", () => {
  it("rend les derniers ajouts, du plus récent au plus ancien, au format d'une liste TMDB", async () => {
    titles["/3/movie/603"] = {
      id: 603,
      title: "Matrix",
      poster_path: "/matrix.jpg",
      release_date: "1999-03-30",
      original_language: "en",
      vote_count: 9000,
      genres: [{ id: 28, name: "Action" }, { id: "x" }, { id: 878 }],
      credits: { cast: [] },
    };
    titles["/3/tv/1399"] = { id: 1399, name: "La Série", poster_path: "/serie.jpg", first_air_date: "2011-04-17" };
    titles["/3/movie/7"] = { id: 7, title: "Sans affiche", poster_path: null };
    await inLibrary("movie", 603, NOW - 50);
    await inLibrary("tv", 1399, NOW - 10);
    await inLibrary("movie", 7, NOW - 5);
    await inLibrary("movie", 404, NOW - 1); // Fiche introuvable chez TMDB.
    await inLibrary("movie", 8, null); // Jamais daté : pas « récent ».

    const listed = await results("/v1/library/recent");
    expect(listed.map((t) => [t.media_type, t.id])).toEqual([
      ["tv", 1399],
      ["movie", 603],
    ]);
    expect(listed[1]).toMatchObject({ title: "Matrix", genre_ids: [28, 878] });
    expect(listed[1]).not.toHaveProperty("credits");
  });

  it("garde une liste complète une heure, pas une liste incomplète", async () => {
    titles["/3/movie/603"] = { id: 603, title: "Matrix", poster_path: "/matrix.jpg" };
    await inLibrary("movie", 603, NOW - 50);
    await inLibrary("movie", 604, NOW - 40);
    expect(await results("/v1/library/recent")).toHaveLength(1);
    // Incomplète (604 en échec) : recalculée, la fiche arrivée entre-temps apparaît.
    titles["/3/movie/604"] = { id: 604, title: "Suite", poster_path: "/suite.jpg" };
    await env.DB.prepare("DELETE FROM tmdb_cache").run();
    expect(await results("/v1/library/recent")).toHaveLength(2);
    // Complète : servie du cache, même pour un autre compte, sans relire TMDB.
    await inLibrary("movie", 605, NOW);
    fetchCalls.length = 0;
    expect(await results("/v1/library/recent", other)).toHaveLength(2);
    expect(fetchCalls).toHaveLength(0);
    setNow(NOW + 3601);
    titles["/3/movie/605"] = { id: 605, title: "Fin", poster_path: "/fin.jpg" };
    // Le jeton d'accès a expiré avec l'heure : nouvelle session.
    const later = await signInMember("google", { subject: "decouverte-3" });
    expect((await results("/v1/library/recent", later))[0]?.id).toBe(605);
  });

  it(`rend ${MAX_RECENT} titres au plus`, async () => {
    for (let id = 1; id <= MAX_RECENT + 3; id += 1) {
      titles[`/3/movie/${id}`] = { id, title: `Film ${id}`, poster_path: "/a.jpg" };
      await inLibrary("movie", id, NOW - id);
    }
    expect(await results("/v1/library/recent")).toHaveLength(MAX_RECENT);
  });
});

describe("compte libre", () => {
  it("ne voit rien de Plex : bibliothèque et ajouts récents vides, pas de lien", async () => {
    const free = (await (await signIn("google", { subject: "decouverte-libre" })).json()) as SessionBody;
    titles["/3/movie/603"] = { id: 603, title: "Matrix", poster_path: "/matrix.jpg" };
    await inLibrary("movie", 603, NOW - 50);
    expect(await (await get("/v1/library", free)).json()).toEqual({ movie: [], tv: [] });
    expect(await results("/v1/library/recent", free)).toEqual([]);
    const link = await get("/v1/library/link?media_type=movie&id=603", free);
    expect(link.status).toBe(404);
    // Le même titre reste visible d'un compte en mode Plex.
    expect(await (await get("/v1/library")).json()).toEqual({ movie: [603], tv: [] });
  });
});

describe("GET /v1/discover/for-you", () => {
  it("rend une liste vide sans watchlist, sans appeler TMDB", async () => {
    expect(await results("/v1/discover/for-you")).toEqual([]);
    expect(fetchCalls).toHaveLength(0);
  });

  it("additionne les recommandations des derniers ajouts et écarte la watchlist", async () => {
    titles["/3/movie/603"] = {
      id: 603,
      recommendations: { results: [rec(1), rec(2), rec(438631), rec(3, { poster_path: null }), rec(4, { vote_count: 10 }), "illisible", { id: "x" }] },
    };
    titles["/3/movie/438631"] = { id: 438631, recommendations: { results: [rec(5), rec(2), rec(603)] } };
    // Série : ses recommandations sans `media_type` sont des séries.
    titles["/3/tv/95396"] = { id: 95396, recommendations: { results: [{ id: 2, name: "Série 2", poster_path: "/s.jpg", vote_count: 80 }] } };
    await inWatchlist(member, "movie", 603, NOW - 30);
    await inWatchlist(member, "movie", 438631, NOW - 20);
    await inWatchlist(member, "tv", 95396, NOW - 10);
    await inWatchlist(member, "movie", 999, NOW, true); // Retiré : ni graine ni exclusion.
    await inWatchlist(other, "movie", 1, NOW); // La watchlist d'un autre ne compte pas.

    const listed = await results("/v1/discover/for-you");
    // Film 2 : 1/2 + 1/2 = 1, à égalité avec les premiers de chaque graine,
    // classés dans l'ordre des graines (dernier ajout d'abord).
    expect(listed.map((t) => `${t.media_type}:${t.id}`)).toEqual(["tv:2", "movie:5", "movie:2", "movie:1"]);
    expect(await results("/v1/discover/for-you", other)).toEqual([]);
  });

  it("ignore une graine dont la fiche est en échec", async () => {
    titles["/3/movie/603"] = { id: 603, recommendations: { results: [rec(1)] } };
    await inWatchlist(member, "movie", 603, NOW - 10);
    await inWatchlist(member, "movie", 404, NOW);
    expect((await results("/v1/discover/for-you")).map((t) => t.id)).toEqual([1]);
    replyToFetch(() => new Response("non", { status: 500 }));
    await env.DB.prepare("DELETE FROM tmdb_cache").run();
    expect(await results("/v1/discover/for-you")).toEqual([]);
  });

  it("se sert des titres marqués « Vu » comme d'un historique, et les écarte", async () => {
    titles["/3/movie/603"] = { id: 603, recommendations: { results: [rec(1), rec(438631)] } };
    titles["/3/movie/438631"] = { id: 438631, recommendations: { results: [rec(2), rec(603)] } };
    await inWatchlist(member, "movie", 603, NOW - 20);
    await inWatchlist(member, "movie", 438631, NOW - 10);
    await env.DB.prepare("UPDATE watchlist_items SET watched_at = ? WHERE user_id = ? AND tmdb_id = 603")
      .bind(NOW - 5, member.user.id)
      .run();
    // Matrix, vu, reste une graine (en deuxième, comme un titre vu sur Plex) et n'est jamais proposé.
    expect((await results("/v1/discover/for-you")).map((t) => t.id)).toEqual([2, 1]);
  });

  it("ne lit que les cinq derniers ajouts", async () => {
    for (let id = 1; id <= 7; id += 1) {
      titles[`/3/movie/${id}`] = { id, recommendations: { results: [rec(100 + id)] } };
      await inWatchlist(member, "movie", id, NOW - id);
    }
    const listed = await results("/v1/discover/for-you");
    expect(listed.map((t) => t.id)).toEqual([101, 102, 103, 104, 105]);
    expect(fetchCalls).toHaveLength(5);
  });
});

describe("classement", () => {
  it(`garde ${MAX_FOR_YOU} titres au plus`, () => {
    const list = Array.from({ length: 50 }, (_, i) => ({ id: i + 1, media_type: "movie" as const }));
    expect(rankRecommendations([list], new Set(), MAX_FOR_YOU)).toHaveLength(MAX_FOR_YOU);
  });
});
