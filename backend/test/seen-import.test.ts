import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { runAutomation } from "../src/autosearch";
import { IMPORT_RETRY, MAX_IMPORTS_PER_RUN } from "../src/seenimport";
import type { WatchlistItem } from "../src/watchlist";
import { NOW, bootstrapAdmin, call, deps, fetchCalls, replyToFetch, setNow, signInMember, type SessionBody } from "./fakes";

// Plex et TMDB sont simulés : adresses en `.test`, jeton factice.

const PLEX = { url: "https://plex.test", token: "jeton-plex" };

let admin: SessionBody;
let member: SessionBody;
let other: SessionBody;

/** Ce que Plex et TMDB répondent pendant un test. */
let history: Record<string, unknown>[];
let seasons: Record<string, unknown>[];
let titles: Record<string, unknown>;

const episode = (season: number, number: number, viewedAt: number, account = 7) => ({
  type: "episode",
  ratingKey: `3${season}${number}`,
  grandparentRatingKey: "21",
  parentIndex: season,
  index: number,
  accountID: account,
  viewedAt,
});
const film = (ratingKey: string, viewedAt: number, account = 7) => ({ type: "movie", ratingKey, accountID: account, viewedAt });

beforeAll(async () => {
  admin = await bootstrapAdmin();
  member = await signInMember("google", { subject: "import-1" });
  other = await signInMember("google", { subject: "import-2" });
});

beforeEach(async () => {
  setNow(NOW);
  fetchCalls.length = 0;
  history = [];
  // Série de Plex : 2 épisodes en saison 1, 1 en saison 2, 4 « spéciaux » à part.
  seasons = [
    { index: 0, leafCount: 4 },
    { index: 1, leafCount: 2 },
    { index: 2, leafCount: 1 },
  ];
  titles = {
    "/3/movie/603": { id: 603, title: "Matrix", poster_path: "/matrix.jpg", release_date: "1999-03-30" },
    "/3/movie/604": { id: 604, title: "Matrix Reloaded", poster_path: "/reloaded.jpg", release_date: "2003-05-15" },
    "/3/tv/4242": { id: 4242, name: "La Série", poster_path: "/serie.jpg", first_air_date: "2020-01-01", seasons: [{ season_number: 1 }, { season_number: 2 }] },
  };
  replyToFetch((raw) => {
    const url = new URL(raw);
    if (url.hostname === "api.themoviedb.org") {
      const body = titles[url.pathname];
      return body ? Response.json(body) : new Response('{"status_code":34}', { status: url.pathname.startsWith("/3/movie/50") ? 500 : 404 });
    }
    if (url.hostname !== "plex.test") return new Response("{}", { status: 404 });
    switch (url.pathname) {
      case "/identity":
        return Response.json({ MediaContainer: { machineIdentifier: "abc123def" } });
      case "/library/sections":
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie" }, { key: "2", type: "show" }] } });
      case "/library/sections/1/all":
        return Response.json({
          MediaContainer: {
            Metadata: [
              { ratingKey: "11", title: "Film 603", Guid: [{ id: "tmdb://603" }] },
              { ratingKey: "12", title: "Film 604", Guid: [{ id: "tmdb://604" }] },
            ],
          },
        });
      case "/library/sections/2/all":
        return Response.json({ MediaContainer: { Metadata: [{ ratingKey: "21", title: "La Série", Guid: [{ id: "tmdb://4242" }] }] } });
      case "/library/metadata/21/children":
        return Response.json({ MediaContainer: { Metadata: seasons } });
      case "/status/sessions/history/all": {
        const start = Number(url.searchParams.get("X-Plex-Container-Start"));
        const size = Number(url.searchParams.get("X-Plex-Container-Size"));
        return Response.json({ MediaContainer: { Metadata: history.slice(start, start + size) } });
      }
      default:
        return new Response("{}", { status: 404 });
    }
  });
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items"),
    env.DB.prepare("DELETE FROM requests"),
    env.DB.prepare("DELETE FROM credentials"),
    env.DB.prepare("DELETE FROM tmdb_cache"),
    env.DB.prepare("DELETE FROM library"),
    env.DB.prepare("DELETE FROM plex_history"),
    env.DB.prepare("DELETE FROM plex_episode_views"),
    env.DB.prepare("UPDATE users SET plex_account_id = NULL, plex_account_name = NULL, plex_import_at = NULL"),
    env.DB.prepare("UPDATE automation SET plex_synced_at = NULL, plex_status = NULL, plex_items = NULL, plex_machine_id = NULL"),
  ]);
});

async function saveSettings(settings: Record<string, unknown>) {
  const response = await call("PUT", "/v1/admin/settings", { settings: JSON.stringify(settings) }, admin.access_token);
  expect(response.status).toBe(200);
}

const run = (now = NOW) => runAutomation(env, deps.fetch, deps.push(env), now);
/** Nouveau passage sur Plex (la bibliothèque est relue toutes les 6 h). */
const runAgain = async (now = NOW) => {
  await env.DB.prepare("UPDATE automation SET plex_synced_at = NULL").run();
  await run(now);
};
const link = (session: SessionBody, accountId: number, name: string) =>
  call("PUT", `/v1/admin/members/${session.user.id}/plex`, { account_id: accountId, account_name: name }, admin.access_token);
const callsTo = (host: string) => fetchCalls.filter((c) => new URL(c.url).hostname === host);

async function items(session: SessionBody, withWatched = true): Promise<WatchlistItem[]> {
  const response = await call("GET", `/v1/watchlist${withWatched ? "?watched=1" : ""}`, undefined, session.access_token);
  expect(response.status).toBe(200);
  return ((await response.json()) as { items: WatchlistItem[] }).items;
}
const seenIds = async (session: SessionBody) =>
  (await items(session)).filter((item) => item.watched_at !== null).map((item) => `${item.media_type}:${item.tmdb_id}`).sort();

describe("films", () => {
  it("marque « Vu » les films de l'historique, à la date de la lecture, sans les montrer comme « à voir »", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    history = [film("11", NOW - 5_000), film("12", NOW - 900), film("11", NOW - 10_000), film("99", NOW - 10)];
    await run();

    const list = await items(member);
    // Les plus récemment lus d'abord.
    expect(list.map((item) => [item.tmdb_id, item.title, item.watched_at, item.status, item.poster_path, item.year])).toEqual([
      [604, "Matrix Reloaded", NOW - 900, "saved", "/reloaded.jpg", 2003],
      [603, "Matrix", NOW - 5_000, "saved", "/matrix.jpg", 1999],
    ]);
    expect(await items(member, false)).toEqual([]);
    // Rien ne part chez Anthropic, et un autre compte n'est pas touché.
    expect(callsTo("api.anthropic.com")).toHaveLength(0);
    expect(await items(other)).toEqual([]);
  });

  it("ne touche pas un titre déjà « Vu », ni un titre que la personne a retiré", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    await call("PUT", "/v1/watchlist/movie/603", { watched: true }, member.access_token);
    await call("PUT", "/v1/watchlist/movie/604", {}, member.access_token);
    await call("DELETE", "/v1/watchlist/movie/604", undefined, member.access_token);
    const before = (await items(member)).find((item) => item.tmdb_id === 603);
    expect(before?.watched_at).toBe(NOW);

    history = [film("11", NOW - 5_000), film("12", NOW - 900)];
    await run(NOW + 60);
    expect(await seenIds(member)).toEqual(["movie:603"]);
    expect((await items(member)).find((item) => item.tmdb_id === 603)?.watched_at).toBe(NOW);
  });

  it("sort un titre de sa demande, qui reste pour ceux qui l'attendent (elle est déjà servie par Plex)", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    await call("PUT", "/v1/watchlist/movie/603", {}, member.access_token);
    await call("PUT", "/v1/watchlist/movie/604", {}, member.access_token);
    // Un autre suiveur de Matrix Reloaded.
    await call("PUT", "/v1/watchlist/movie/604", {}, other.access_token);
    expect((await env.DB.prepare("SELECT COUNT(*) AS n FROM requests").first<{ n: number }>())?.n).toBe(2);

    history = [film("11", NOW - 5_000), film("12", NOW - 900)];
    await run(NOW + 60);

    expect(await seenIds(member)).toEqual(["movie:603", "movie:604"]);
    expect((await items(member, false))).toEqual([]);
    // Un titre de l'historique est sur Plex : sa demande est servie, elle ne disparaît pas.
    const left = (await env.DB.prepare("SELECT tmdb_id, status FROM requests ORDER BY tmdb_id").all<{ tmdb_id: number; status: string }>()).results;
    expect(left).toEqual([
      { tmdb_id: 603, status: "available" },
      { tmdb_id: 604, status: "available" },
    ]);
    expect((await items(other, false)).map((item) => [item.tmdb_id, item.status])).toEqual([[604, "available"]]);
  });
});

describe("séries", () => {
  it("passe en « Vu » quand tous les épisodes présents sur Plex sont lus, pas avant, et sans compter les spéciaux", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    // 2 épisodes sur 3, plus des spéciaux (saison 0) qui ne comptent pas, et un doublon.
    history = [episode(1, 2, NOW - 100), episode(0, 1, NOW - 150), episode(0, 2, NOW - 160), episode(1, 1, NOW - 200), episode(1, 1, NOW - 400)];
    await run();
    expect(await seenIds(member)).toEqual([]);
    const row = await env.DB.prepare("SELECT seen_all, episodes_total FROM plex_history WHERE user_id = ? AND tmdb_id = 4242")
      .bind(member.user.id)
      .first<{ seen_all: number; episodes_total: number }>();
    expect(row).toEqual({ seen_all: 0, episodes_total: 3 });

    // Le dernier épisode est lu : la série passe en « Vu », à la date de sa dernière lecture.
    history = [episode(2, 1, NOW + 3_000), ...history];
    await runAgain(NOW + 4_000);
    const list = await items(member);
    expect(list.map((item) => [item.media_type, item.tmdb_id, item.title, item.watched_at])).toEqual([["tv", 4242, "La Série", NOW + 3_000]]);
  });

  it("compte les épisodes par clé Plex quand Plex ne donne pas les numéros, sans doubler une relecture", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    const bare = (ratingKey: string, viewedAt: number) => ({ type: "episode", ratingKey, grandparentRatingKey: "21", accountID: 7, viewedAt });
    // Trois épisodes sur trois, dont un lu deux fois : il ne compte qu'une fois.
    history = [bare("301", NOW - 100), bare("302", NOW - 200), bare("301", NOW - 300)];
    await run();
    expect(await seenIds(member)).toEqual([]);
    history = [bare("303", NOW + 500), ...history];
    await runAgain(NOW + 600);
    expect(await seenIds(member)).toEqual(["tv:4242"]);
  });

  it("relit tout l'historique une fois, pour un compte relié avant l'import", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    // Historique déjà connu avant la mise à jour : la série y est, sans les épisodes.
    await env.DB.prepare("INSERT INTO plex_history (user_id, media_type, tmdb_id, viewed_at) VALUES (?, 'tv', 4242, ?)").bind(member.user.id, NOW - 10).run();
    await env.DB.prepare("UPDATE users SET plex_import_at = NULL WHERE id = ?").bind(member.user.id).run();
    history = [episode(1, 1, NOW - 5_000), episode(1, 2, NOW - 4_000), episode(2, 1, NOW - 3_000)];
    await run();
    expect(await seenIds(member)).toEqual(["tv:4242"]);
    const stamp = await env.DB.prepare("SELECT plex_import_at FROM users WHERE id = ?").bind(member.user.id).first<{ plex_import_at: number | null }>();
    expect(stamp?.plex_import_at).toBe(NOW);

    // Ensuite, seul le nouveau est lu : la page de l'historique est déjà connue dès la première entrée.
    const pages = () => callsTo("plex.test").filter((c) => c.url.includes("/status/sessions/history/all")).length;
    const before = pages();
    await runAgain();
    expect(pages()).toBe(before + 1);
  });

  it("laisse de côté une série que Plex ne décrit pas, et n'arrête ni les autres séries ni les comptes", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    seasons = [{ index: 1 }, { index: 2, leafCount: "pas un nombre" }];
    history = [episode(1, 1, NOW - 100), episode(1, 2, NOW - 90), episode(2, 1, NOW - 80), film("11", NOW - 70)];
    await run();
    expect(await seenIds(member)).toEqual(["movie:603"]);
    const row = await env.DB.prepare("SELECT seen_all, episodes_total FROM plex_history WHERE user_id = ? AND tmdb_id = 4242")
      .bind(member.user.id)
      .first<{ seen_all: number; episodes_total: number | null }>();
    expect(row).toEqual({ seen_all: 0, episodes_total: null });
    // Plex décrit enfin la série : le passage suivant la vérifie, sans nouvelle lecture.
    seasons = [{ index: 1, leafCount: 2 }, { index: 2, leafCount: 1 }];
    await runAgain();
    expect(await seenIds(member)).toEqual(["movie:603", "tv:4242"]);
  });
});

describe("séries avec des saisons voulues", () => {
  // Saison 1 : 2 épisodes ; saison 2 : 1 épisode.
  beforeEach(async () => {
    titles["/3/tv/4242"] = {
      id: 4242,
      name: "La Série",
      first_air_date: "2020-01-01",
      seasons: [
        { season_number: 1, episode_count: 2 },
        { season_number: 2, episode_count: 1 },
      ],
      last_episode_to_air: { season_number: 2, episode_number: 1 },
    };
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
  });
  const requests = async () => (await env.DB.prepare("SELECT status FROM requests").all<{ status: string }>()).results.map((r) => r.status);

  it("saison 1 vue et seule sur Plex, saison 2 demandée : la demande reste, puis « Vu » une fois la saison 2 lue", async () => {
    seasons = [{ index: 1, leafCount: 2 }];
    history = [episode(1, 2, NOW - 100), episode(1, 1, NOW - 200)];
    await call("PUT", "/v1/watchlist/tv/4242", { seasons: [2] }, member.access_token);
    await run();
    await run(NOW + 3_600);
    expect(await seenIds(member)).toEqual([]);
    expect(await requests()).toEqual(["requested"]);

    // La saison 2 arrive et est lue le jour même : pas d'attente de 24 h.
    seasons = [{ index: 1, leafCount: 2 }, { index: 2, leafCount: 1 }];
    history = [episode(2, 1, NOW + 7_000), ...history];
    await runAgain(NOW + 7_200);
    expect(await seenIds(member)).toEqual(["tv:4242"]);
  });

  it("série déjà « Vu », saison 2 demandée ensuite : elle ne repasse pas en « Vu »", async () => {
    seasons = [{ index: 1, leafCount: 2 }];
    history = [episode(1, 2, NOW - 100), episode(1, 1, NOW - 200)];
    await run();
    expect(await seenIds(member)).toEqual(["tv:4242"]);
    await call("PUT", "/v1/watchlist/tv/4242", { seasons: [1, 2] }, member.access_token);
    await run(NOW + 3_600);
    expect(await seenIds(member)).toEqual([]);
    expect(await requests()).toEqual(["requested"]);
  });

  it("saison lue sur Plex, l'autre marquée vue dans l'app : elle se dit vue, puis la série passe en « Vu »", async () => {
    seasons = [{ index: 1, leafCount: 2 }, { index: 2, leafCount: 1 }];
    await call("PUT", "/v1/watchlist/tv/4242", { seasons: [1, 2] }, member.access_token);
    history = [episode(2, 1, NOW - 100)];
    await run();
    await env.DB.prepare("UPDATE requests SET status = 'available'").run();
    expect((await items(member))[0]).toMatchObject({ status: "available", season_progress: { on_plex: [1, 2], seen: [2] } });
    expect(await seenIds(member)).toEqual([]);
    await call("PUT", "/v1/watchlist/tv/4242", { seasons: [1, 2], watched: false, seen_seasons: [1] }, member.access_token);
    history = [episode(2, 1, NOW + 3_000), ...history];
    await runAgain(NOW + 4_000);
    expect(await seenIds(member)).toEqual(["tv:4242"]);
  });

  it("saison voulue vue en entier : « Vu »", async () => {
    seasons = [{ index: 1, leafCount: 2 }];
    history = [episode(1, 2, NOW - 100), episode(1, 1, NOW - 200)];
    await call("PUT", "/v1/watchlist/tv/4242", { seasons: [1] }, member.access_token);
    await run();
    expect(await seenIds(member)).toEqual(["tv:4242"]);
  });

  it("une série laissée de côté ne prend pas la place des autres titres au passage suivant", async () => {
    seasons = [{ index: 1, leafCount: 2 }];
    history = [episode(1, 2, NOW - 100), episode(1, 1, NOW - 200)];
    await call("PUT", "/v1/watchlist/tv/4242", { seasons: [2] }, member.access_token);
    await run();
    const tried = await env.DB.prepare("SELECT import_tried_at FROM plex_history WHERE user_id = ? AND tmdb_id = 4242")
      .bind(member.user.id)
      .first<{ import_tried_at: number | null }>();
    expect(tried?.import_tried_at).toBe(NOW);
  });
});

describe("liens et retraits", () => {
  it("changer de compte Plex retire les « Vu » de l'import, pas ceux posés à la main ; retirer le lien les garde", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    // 604 était déjà dans la watchlist (« à voir ») : l'import le passe en « Vu » sans le marquer comme sien.
    await call("PUT", "/v1/watchlist/movie/604", {}, member.access_token);
    history = [film("11", NOW - 5_000), film("12", NOW - 900)];
    await run(NOW + 60);
    expect(await seenIds(member)).toEqual(["movie:603", "movie:604"]);

    // Même compte Plex renommé : rien ne bouge.
    expect((await link(member, 7, "Zoé renommée")).status).toBe(204);
    expect(await seenIds(member)).toEqual(["movie:603", "movie:604"]);

    expect((await link(member, 5, "alex")).status).toBe(204);
    expect(await seenIds(member)).toEqual(["movie:604"]);
    const stamp = await env.DB.prepare("SELECT plex_import_at FROM users WHERE id = ?").bind(member.user.id).first<{ plex_import_at: number | null }>();
    expect(stamp?.plex_import_at).toBeNull();

    // Le nouveau compte relit tout ; retirer le lien garde ce qui est posé.
    history = [film("11", NOW - 700, 5)];
    await runAgain(NOW + 120);
    expect(await seenIds(member)).toEqual(["movie:603", "movie:604"]);
    expect((await call("DELETE", `/v1/admin/members/${member.user.id}/plex`, undefined, admin.access_token)).status).toBe(204);
    expect(await seenIds(member)).toEqual(["movie:603", "movie:604"]);
    expect((await env.DB.prepare("SELECT COUNT(*) AS n FROM plex_episode_views WHERE user_id = ?").bind(member.user.id).first<{ n: number }>())?.n).toBe(0);
  });

  it("un titre retiré de la watchlist après l'import n'y revient pas, même relu", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    history = [film("11", NOW - 5_000)];
    await run(NOW + 60);
    expect(await seenIds(member)).toEqual(["movie:603"]);
    expect((await call("DELETE", "/v1/watchlist/movie/603", undefined, member.access_token)).status).toBe(204);
    history = [film("11", NOW + 90), ...history];
    await runAgain(NOW + 120);
    expect(await seenIds(member)).toEqual([]);
  });
});

describe("limites et pannes de TMDB", () => {
  const seed = async (count: number) => {
    const statements = [];
    for (let id = 1000; id < 1000 + count; id += 1) {
      titles[`/3/movie/${id}`] = { id, title: `Film ${id}`, poster_path: null, release_date: "2001-01-01" };
      statements.push(
        env.DB.prepare("INSERT INTO plex_history (user_id, media_type, tmdb_id, viewed_at, seen_all) VALUES (?, 'movie', ?, ?, 1)").bind(
          member.user.id,
          id,
          NOW - id,
        ),
      );
    }
    await env.DB.batch(statements);
  };

  it("importe au plus 40 titres par passage, les plus récents d'abord ; le reste suit au passage suivant", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    await seed(MAX_IMPORTS_PER_RUN + 5);
    await run();
    const first = await items(member);
    expect(first).toHaveLength(MAX_IMPORTS_PER_RUN);
    // Les plus récents : `viewed_at` = NOW - id, donc les plus petits identifiants.
    expect(Math.max(...first.map((item) => item.tmdb_id))).toBe(1000 + MAX_IMPORTS_PER_RUN - 1);
    await run(NOW + 3_600);
    expect(await items(member)).toHaveLength(MAX_IMPORTS_PER_RUN + 5);
  });

  it("un titre inconnu de TMDB attend 24 h sans bloquer les autres ; un TMDB en panne arrête le passage", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    await seed(2);
    delete titles["/3/movie/1000"];
    await run();
    expect((await items(member)).map((item) => item.tmdb_id)).toEqual([1001]);
    const tried = await env.DB.prepare("SELECT import_tried_at FROM plex_history WHERE user_id = ? AND tmdb_id = 1000").bind(member.user.id).first<{ import_tried_at: number }>();
    expect(tried?.import_tried_at).toBe(NOW);

    const lookups = () => callsTo("api.themoviedb.org").filter((c) => c.url.includes("/3/movie/1000")).length;
    const before = lookups();
    await run(NOW + 3_600);
    expect(lookups()).toBe(before);
    titles["/3/movie/1000"] = { id: 1000, title: "Film 1000", poster_path: null, release_date: "2001-01-01" };
    await run(NOW + IMPORT_RETRY);
    expect((await items(member)).map((item) => item.tmdb_id).sort()).toEqual([1000, 1001]);

    // TMDB en panne (réponse 500) : trois échecs d'affilée arrêtent le passage, rien n'est marqué.
    const statements = [];
    for (const id of [500, 501, 502, 503, 504]) {
      statements.push(
        env.DB.prepare("INSERT INTO plex_history (user_id, media_type, tmdb_id, viewed_at, seen_all) VALUES (?, 'movie', ?, ?, 1)").bind(member.user.id, id, NOW + 10 - id),
      );
    }
    await env.DB.batch(statements);
    fetchCalls.length = 0;
    await run(NOW + 2 * IMPORT_RETRY);
    expect(callsTo("api.themoviedb.org").filter((c) => /\/3\/movie\/50[0-9]/.test(c.url))).toHaveLength(3);
    expect((await items(member)).map((item) => item.tmdb_id).sort()).toEqual([1000, 1001]);
    const marked = await env.DB.prepare("SELECT COUNT(*) AS n FROM plex_history WHERE import_tried_at IS NOT NULL AND tmdb_id >= 500 AND tmdb_id < 600").first<{ n: number }>();
    expect(marked?.n).toBe(0);
  });
});
