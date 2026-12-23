import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { runAutomation } from "../src/autosearch";
import { MAX_PICKS, RECOMMEND_MODEL } from "../src/claude";
import { MAX_PICKS_PER_RUN, PICKS_INTERVAL, PICKS_RETRY } from "../src/history";
import { NOW, bootstrapAdmin, call, deps, fetchCalls, replyToFetch, setNow, signIn, signInMember, type SessionBody } from "./fakes";

// Plex, TMDB et Claude sont simulés : adresses en `.test`, clés factices.

const PLEX = { url: "https://plex.test", token: "jeton-plex" };
const KEY = "cle-de-test";

let admin: SessionBody;
let member: SessionBody;
let other: SessionBody;

/** Ce que Plex, TMDB et Claude répondent pendant un test. */
let accounts: unknown[];
let history: Record<string, unknown>[];
let titles: Record<string, unknown>;
let claude: (body: { messages: { content: string }[] }) => Response;

const rec = (id: number, extra: Record<string, unknown> = {}) => ({
  id,
  media_type: "movie",
  title: `Film ${id}`,
  poster_path: `/p${id}.jpg`,
  vote_count: 500,
  overview: `Résumé ${id}`,
  ...extra,
});

function claudePicks(picks: string[]): Response {
  return Response.json({
    id: "msg_test",
    type: "message",
    role: "assistant",
    model: RECOMMEND_MODEL,
    content: [{ type: "text", text: JSON.stringify({ picks }) }],
    stop_reason: "end_turn",
    stop_sequence: null,
    usage: { input_tokens: 500, output_tokens: 40 },
  });
}

beforeAll(async () => {
  admin = await bootstrapAdmin();
  member = await signInMember("google", { subject: "historique-1" });
  other = await signInMember("google", { subject: "historique-2" });
});

beforeEach(async () => {
  setNow(NOW);
  fetchCalls.length = 0;
  accounts = [{ id: 0, name: "" }, { id: 1, name: "proprio" }, { id: 7, name: "Zoé" }, { id: 5, name: "alex" }];
  history = [];
  titles = {};
  claude = () => new Response("{}", { status: 500 });
  replyToFetch((raw, init) => {
    const url = new URL(raw);
    if (url.hostname === "api.anthropic.com") return claude(JSON.parse(String(init.body)) as { messages: { content: string }[] });
    if (url.hostname === "api.themoviedb.org") {
      const body = titles[url.pathname];
      return body ? Response.json(body) : new Response('{"status_code":34}', { status: 404 });
    }
    if (url.hostname !== "plex.test") return new Response("{}", { status: 404 });
    switch (url.pathname) {
      case "/identity":
        return Response.json({ MediaContainer: { machineIdentifier: "abc123def" } });
      case "/accounts":
        return Response.json({ MediaContainer: { Account: accounts } });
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
      case "/status/sessions/history/all": {
        const start = Number(url.searchParams.get("X-Plex-Container-Start"));
        const size = Number(url.searchParams.get("X-Plex-Container-Size"));
        return Response.json({ MediaContainer: { Metadata: Array.isArray(history) ? history.slice(start, start + size) : history } });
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
    env.DB.prepare("DELETE FROM picks"),
    env.DB.prepare(
      "UPDATE users SET plex_account_id = NULL, plex_account_name = NULL, ai_consent_at = NULL, ai_consent_answered_at = NULL, picks_checked_at = NULL",
    ),
    env.DB.prepare("UPDATE automation SET plex_synced_at = NULL, plex_status = NULL, plex_items = NULL, plex_machine_id = NULL"),
    env.DB.prepare("DELETE FROM ai_searches"),
  ]);
});

async function saveSettings(settings: Record<string, unknown>) {
  const response = await call("PUT", "/v1/admin/settings", { settings: JSON.stringify(settings) }, admin.access_token);
  expect(response.status).toBe(200);
}

const run = (now = NOW) => runAutomation(env, deps.fetch, deps.push(env), now);
const link = (session: SessionBody, accountId: number, name: string, as = admin) =>
  call("PUT", `/v1/admin/members/${session.user.id}/plex`, { account_id: accountId, account_name: name }, as.access_token);
const consent = (session: SessionBody, granted: boolean) => call("PUT", "/v1/me/ai-consent", { granted }, session.access_token);
const callsTo = (host: string) => fetchCalls.filter((c) => new URL(c.url).hostname === host);

async function historyOf(session: SessionBody) {
  const { results } = await env.DB.prepare("SELECT media_type, tmdb_id, viewed_at FROM plex_history WHERE user_id = ? ORDER BY tmdb_id")
    .bind(session.user.id)
    .all();
  return results;
}

async function seen(session: SessionBody, mediaType: string, tmdbId: number, viewedAt: number) {
  await env.DB.prepare("INSERT INTO plex_history (user_id, media_type, tmdb_id, viewed_at) VALUES (?, ?, ?, ?)")
    .bind(session.user.id, mediaType, tmdbId, viewedAt)
    .run();
}

async function forYou(session: SessionBody) {
  const response = await call("GET", "/v1/discover/for-you", undefined, session.access_token);
  expect(response.status).toBe(200);
  const body = (await response.json()) as { source: string; results: { id: number }[] };
  return { source: body.source, ids: body.results.map((t) => t.id) };
}

const picksOf = async (session: SessionBody) =>
  (await env.DB.prepare("SELECT titles FROM picks WHERE user_id = ?").bind(session.user.id).first<{ titles: string }>())?.titles ?? null;

describe("lien avec un compte Plex", () => {
  it("liste les comptes du serveur, triés, sans le compte interne", async () => {
    await saveSettings({ plex: PLEX });
    const response = await call("GET", "/v1/admin/plex/accounts", undefined, admin.access_token);
    expect(await response.json()).toEqual({
      accounts: [
        { id: 5, name: "alex" },
        { id: 1, name: "proprio" },
        { id: 7, name: "Zoé" },
      ],
    });
    expect((await call("GET", "/v1/admin/plex/accounts", undefined, member.access_token)).status).toBe(403);
  });

  it("sans connexion à Plex, ou jeton refusé : une erreur typée", async () => {
    let response = await call("GET", "/v1/admin/plex/accounts", undefined, admin.access_token);
    expect(((await response.json()) as { error: string }).error).toBe("plex_unreachable");
    await saveSettings({ plex: PLEX });
    replyToFetch(() => new Response("", { status: 401 }));
    response = await call("GET", "/v1/admin/plex/accounts", undefined, admin.access_token);
    expect(((await response.json()) as { error: string }).error).toBe("plex_auth_failed");
  });

  it("relie un compte, visible de l'administrateur et de l'invité", async () => {
    expect((await link(member, 7, "Zoé", member)).status).toBe(403);
    expect((await link(member, 0, "Zoé")).status).toBe(400);
    expect((await link(member, 7, " ")).status).toBe(400);
    expect((await link(member, 7, "Zoé")).status).toBe(204);

    const members = ((await (await call("GET", "/v1/admin/members", undefined, admin.access_token)).json()) as {
      members: { id: string; plex_account_id: number | null; plex_account_name: string | null }[];
    }).members;
    expect(members.find((m) => m.id === member.user.id)).toMatchObject({ plex_account_id: 7, plex_account_name: "Zoé" });
    expect(members.find((m) => m.id === other.user.id)).toMatchObject({ plex_account_id: null, plex_account_name: null });

    const me = ((await (await call("GET", "/v1/me", undefined, member.access_token)).json()) as { user: Record<string, unknown> }).user;
    expect(me).toMatchObject({ plex_linked: true, ai_consent: false, ai_consent_answered: false, plex_account_name: "Zoé" });
  });

  it("un même compte Plex sert à plusieurs comptes, chacun avec son historique", async () => {
    await saveSettings({ plex: PLEX });
    expect((await link(member, 7, "Zoé")).status).toBe(204);
    expect((await link(other, 7, "Zoé")).status).toBe(204);
    history = [{ type: "movie", ratingKey: "11", viewedAt: NOW - 100, accountID: 7 }];
    await run();
    const expected = [{ media_type: "movie", tmdb_id: 603, viewed_at: NOW - 100 }];
    expect(await historyOf(member)).toEqual(expected);
    expect(await historyOf(other)).toEqual(expected);

    // Retirer le lien de l'un ne touche pas l'autre.
    expect((await call("DELETE", `/v1/admin/members/${member.user.id}/plex`, undefined, admin.access_token)).status).toBe(204);
    expect(await historyOf(member)).toEqual([]);
    expect(await historyOf(other)).toEqual(expected);
    const me = ((await (await call("GET", "/v1/me", undefined, other.access_token)).json()) as { user: Record<string, unknown> }).user;
    expect(me).toMatchObject({ plex_linked: true, plex_account_name: "Zoé" });
  });

  it("retirer le lien, ou changer de compte Plex, efface l'historique et les choix gardés", async () => {
    await link(member, 7, "Zoé");
    await seen(member, "movie", 603, NOW - 10);
    await env.DB.prepare("INSERT INTO picks (user_id, titles, generated_at) VALUES (?, '[]', ?)").bind(member.user.id, NOW).run();
    expect((await link(member, 7, "Zoé renommée")).status).toBe(204);
    expect(await historyOf(member)).toHaveLength(1);

    expect((await link(member, 5, "alex")).status).toBe(204);
    expect(await historyOf(member)).toEqual([]);
    expect(await picksOf(member)).toBeNull();

    await seen(member, "movie", 603, NOW - 10);
    expect((await call("DELETE", `/v1/admin/members/${member.user.id}/plex`, undefined, admin.access_token)).status).toBe(204);
    expect(await historyOf(member)).toEqual([]);
    const me = ((await (await call("GET", "/v1/me", undefined, member.access_token)).json()) as { user: Record<string, unknown> }).user;
    expect(me).toMatchObject({ plex_linked: false, plex_account_name: null });
  });
});

describe("lien « Ouvrir dans Plex »", () => {
  const linkOf = (session: SessionBody, mediaType: string, id: number) =>
    call("GET", `/v1/library/link?media_type=${mediaType}&id=${id}`, undefined, session.access_token);

  it("ouvre un titre de la bibliothèque, une fois l'identifiant du serveur lu", async () => {
    expect((await linkOf(member, "movie", 603)).status).toBe(404);
    await saveSettings({ plex: PLEX });
    await run();
    const response = await linkOf(member, "movie", 603);
    expect(await response.json()).toEqual({
      url: "https://app.plex.tv/desktop/#!/server/abc123def/details?key=%2Flibrary%2Fmetadata%2F11",
      app_url: "plex://libraries/abc123def/unmatched/%2Flibrary%2Fmetadata%2F11",
    });
    const series = (await (await linkOf(member, "tv", 4242)).json()) as { url: string; app_url: string };
    expect(series.url).toContain("metadata%2F21");
    expect(series.app_url).toBe("plex://libraries/abc123def/unmatched/tv/%2Flibrary%2Fmetadata%2F21");
    // Le lien ne porte jamais le jeton Plex.
    expect(JSON.stringify(await (await linkOf(member, "movie", 603)).json())).not.toContain("jeton");
  });

  it("lit l'identifiant du serveur sur le moment s'il n'est pas encore gardé", async () => {
    await saveSettings({ plex: PLEX });
    await run();
    // Bibliothèque lue avant que l'identifiant soit gardé (mise à jour du Worker).
    await env.DB.prepare("UPDATE automation SET plex_machine_id = NULL").run();
    const response = await linkOf(member, "movie", 603);
    expect(((await response.json()) as { url: string }).url).toContain("/server/abc123def/");
    const row = await env.DB.prepare("SELECT plex_machine_id FROM automation WHERE id = 1").first<{ plex_machine_id: string }>();
    expect(row?.plex_machine_id).toBe("abc123def");
  });

  it("refuse un titre absent de Plex, une requête illisible et un appel sans session", async () => {
    await saveSettings({ plex: PLEX });
    await run();
    expect((await linkOf(member, "movie", 999)).status).toBe(404);
    expect((await linkOf(member, "person", 603)).status).toBe(400);
    expect((await call("GET", "/v1/library/link?media_type=movie&id=603")).status).toBe(401);
  });
});

describe("recherche avec l'IA", () => {
  const ask = (session: SessionBody, query: string) => call("POST", "/v1/discover/ask", { query }, session.access_token);
  const claudeTitles = (titles: unknown[]) =>
    Response.json({
      id: "msg_test",
      type: "message",
      role: "assistant",
      model: RECOMMEND_MODEL,
      content: [{ type: "text", text: JSON.stringify({ titles }) }],
      stop_reason: "end_turn",
      stop_sequence: null,
      usage: { input_tokens: 100, output_tokens: 40 },
    });

  beforeEach(() => {
    titles["/3/search/multi"] = {
      results: [
        { id: 1, media_type: "tv", name: "Matrix, la série", first_air_date: "2020-01-01" },
        { id: 603, media_type: "movie", title: "Matrix", release_date: "1999-03-31" },
        { id: 605, media_type: "movie", title: "Matrix Revolutions", release_date: "2003-11-05" },
      ],
    };
  });

  it("n'envoie que la phrase, et rend les titres retrouvés sur TMDB", async () => {
    await saveSettings({ anthropic_api_key: KEY });
    claude = () =>
      claudeTitles([
        { type: "film", titre: "Matrix", annee: 1999 },
        { type: "film", titre: "Matrix Revolutions", annee: 2003 },
        { type: "film", titre: "Matrix", annee: 1999 },
        { type: "inconnu", titre: "Illisible" },
      ]);
    const response = await ask(member, "  un film de science-fiction culte  ");
    expect(response.status).toBe(200);
    const body = (await response.json()) as { results: { id: number; media_type: string }[] };
    expect(body.results.map((t) => [t.media_type, t.id])).toEqual([
      ["movie", 603],
      ["movie", 605],
    ]);
    const sent = JSON.parse(callsTo("api.anthropic.com")[0]?.body ?? "{}") as { model: string; messages: { content: string }[] };
    expect(sent.model).toBe(RECOMMEND_MODEL);
    expect(sent.messages).toEqual([{ role: "user", content: "un film de science-fiction culte" }]);
    expect(JSON.stringify(sent)).not.toContain(member.user.id);
  });

  it("limite chaque compte à 20 recherches par jour", async () => {
    await saveSettings({ anthropic_api_key: KEY });
    claude = () => claudeTitles([]);
    for (let i = 0; i < 20; i += 1) expect((await ask(member, "drôle")).status).toBe(200);
    expect(((await (await ask(member, "drôle")).json()) as { error: string }).error).toBe("rate_limited");
    expect((await ask(other, "drôle")).status).toBe(200);
    // 24 h plus tard, les recherches d'hier ne comptent plus.
    await env.DB.prepare("UPDATE ai_searches SET searched_at = searched_at - 86400").run();
    expect((await ask(member, "drôle")).status).toBe(200);
  });

  it("sans clé Anthropic, Claude en échec ou phrase vide : une erreur typée", async () => {
    expect(((await (await ask(member, "drôle")).json()) as { error: string }).error).toBe("assistant_not_configured");
    await saveSettings({ anthropic_api_key: KEY });
    expect(((await (await ask(member, "drôle")).json()) as { error: string }).error).toBe("assistant_unavailable");
    expect((await ask(member, "   ")).status).toBe(400);
    expect((await call("POST", "/v1/discover/ask", { query: "drôle" })).status).toBe(401);
  });
});

describe("lecture de l'historique", () => {
  it("range les lectures par titre TMDB, un épisode comptant pour sa série", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    history = [
      { type: "movie", ratingKey: "11", accountID: 7, viewedAt: NOW - 100 },
      { type: "movie", ratingKey: "11", accountID: 7, viewedAt: NOW - 500 },
      { type: "episode", ratingKey: "301", grandparentKey: "/library/metadata/21", accountID: 7, viewedAt: NOW - 200 },
      { type: "episode", ratingKey: "302", grandparentRatingKey: "21", accountID: 7, viewedAt: NOW - 300 },
      // Écartés : autre compte (filtre ignoré par Plex), titre inconnu, morceau de musique, entrée illisible.
      { type: "movie", ratingKey: "12", accountID: 5, viewedAt: NOW - 50 },
      { type: "movie", ratingKey: "99", accountID: 7, viewedAt: NOW - 50 },
      { type: "track", ratingKey: "11", accountID: 7, viewedAt: NOW - 50 },
      { type: "movie", accountID: 7 },
    ];
    await run();
    expect(await historyOf(member)).toEqual([
      { media_type: "movie", tmdb_id: 603, viewed_at: NOW - 100 },
      { media_type: "tv", tmdb_id: 4242, viewed_at: NOW - 200 },
    ]);
    const asked = new URL(callsTo("plex.test").find((c) => c.url.includes("/status/sessions/history/all"))?.url ?? "https://x.test");
    expect(asked.searchParams.get("accountID")).toBe("7");
    expect(asked.searchParams.get("sort")).toBe("viewedAt:desc");
    expect(await historyOf(other)).toEqual([]);
  });

  it("lit l'historique page par page, s'arrête à ce qui est connu, et accepte des nombres en texte", async () => {
    await saveSettings({ plex: PLEX });
    await link(member, 7, "Zoé");
    // 500 épisodes de la même série, puis un film plus ancien sur la page suivante.
    history = Array.from({ length: 500 }, (_, index) => ({ type: "episode", grandparentRatingKey: "21", accountID: "7", viewedAt: String(NOW - 100 - index) }));
    history.push({ type: "movie", ratingKey: "12", accountID: 7, viewedAt: NOW - 10_000 });
    await run();
    expect(await historyOf(member)).toEqual([
      { media_type: "movie", tmdb_id: 604, viewed_at: NOW - 10_000 },
      { media_type: "tv", tmdb_id: 4242, viewed_at: NOW - 100 },
    ]);
    const pages = () => callsTo("plex.test").filter((c) => c.url.includes("/status/sessions/history/all")).length;
    expect(pages()).toBe(2);

    // Passage suivant : tout est connu dès la première page.
    await env.DB.prepare("UPDATE automation SET plex_synced_at = NULL").run();
    await run();
    expect(pages()).toBe(3);
  });

  it("ne lit rien sans compte relié, et un historique illisible n'arrête rien", async () => {
    await saveSettings({ plex: PLEX });
    await run();
    expect(callsTo("plex.test").some((c) => c.url.includes("/status/sessions/history"))).toBe(false);

    await link(member, 7, "Zoé");
    await env.DB.prepare("UPDATE automation SET plex_synced_at = NULL").run();
    history = "illisible" as unknown as Record<string, unknown>[];
    await run();
    expect(await historyOf(member)).toEqual([]);
    const state = await env.DB.prepare("SELECT plex_status FROM automation WHERE id = 1").first<{ plex_status: string }>();
    expect(state?.plex_status).toBe("ok");
  });
});

describe("« Pour toi » avec l'historique, sans IA", () => {
  it("écarte les titres déjà vus et part aussi des derniers titres vus", async () => {
    await link(member, 7, "Zoé");
    await seen(member, "movie", 603, NOW - 10);
    await seen(member, "movie", 2, NOW - 20);
    titles["/3/movie/603"] = { id: 603, recommendations: { results: [rec(1), rec(2), rec(3)] } };
    titles["/3/movie/2"] = { id: 2, recommendations: { results: [rec(603), rec(3)] } };
    expect(await forYou(member)).toEqual({ source: "tmdb", ids: [1, 3] });
    // L'historique d'un invité ne sert qu'à lui.
    expect(await forYou(other)).toEqual({ source: "tmdb", ids: [] });
  });
});

describe("accord et choix de Claude", () => {
  beforeEach(async () => {
    await saveSettings({ plex: PLEX, anthropic_api_key: KEY });
    await env.DB.prepare("UPDATE automation SET plex_synced_at = ?").bind(NOW).run();
    await link(member, 7, "Zoé");
    await seen(member, "movie", 603, NOW - 10);
    titles["/3/movie/603"] = {
      id: 603,
      title: "Film 603",
      release_date: "1999-03-31",
      genres: [{ id: 878, name: "Science-fiction" }],
      recommendations: { results: [rec(1), rec(2), rec(3), rec(603)] },
    };
  });

  it("sans accord, rien ne part chez Claude", async () => {
    await run();
    expect(callsTo("api.anthropic.com")).toHaveLength(0);
    expect(await forYou(member)).toEqual({ source: "tmdb", ids: [1, 2, 3] });
  });

  it("avec l'accord : Claude choisit parmi les candidats, sans rien qui identifie l'invité", async () => {
    expect((await consent(member, true)).status).toBe(200);
    let sent = "";
    claude = (body) => {
      sent = body.messages[0]?.content ?? "";
      // Un identifiant hors liste et un doublon sont écartés.
      return claudePicks(["movie:3", "movie:1", "movie:3", "movie:999"]);
    };
    await run();
    const taste = JSON.parse(sent) as { vus: { id: string; titre: string; genres: string[] }[]; candidats: { id: string }[] };
    expect(taste.vus).toEqual([{ id: "movie:603", type: "film", titre: "Film 603", annee: 1999, genres: ["Science-fiction"] }]);
    expect(taste.candidats.map((c) => c.id)).toEqual(["movie:1", "movie:2", "movie:3"]);
    expect(sent).not.toContain(member.user.id);
    expect(sent).not.toContain("Zoé");
    const request = callsTo("api.anthropic.com")[0];
    expect((JSON.parse(request?.body ?? "{}") as { model: string }).model).toBe(RECOMMEND_MODEL);

    expect(await forYou(member)).toEqual({ source: "assistant", ids: [3, 1] });
    // Un titre vu depuis sort des choix affichés.
    await seen(member, "movie", 3, NOW);
    expect(await forYou(member)).toEqual({ source: "assistant", ids: [1] });
  });

  it("compte libre : Claude choisit d'après sa watchlist et ses titres « Vu »", async () => {
    const response = await signIn("google", { subject: "historique-libre" });
    const free = (await response.json()) as SessionBody;
    expect(free.user.plex_mode).toBe(false);
    titles["/3/movie/4"] = { id: 4, title: "Film 4", recommendations: { results: [rec(5)] } };
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, title, added_at, updated_at, watched_at)
       VALUES (?1, 'movie', 603, 'Film 603', ?2, ?2, NULL), (?1, 'movie', 4, 'Film 4', ?2, ?2, ?2)`,
    )
      .bind(free.user.id, NOW)
      .run();
    await consent(free, true);
    let sent = "";
    claude = (body) => {
      sent = body.messages[0]?.content ?? "";
      return claudePicks(["movie:2", "movie:4"]);
    };
    // Le compte relié de `member` n'a pas donné son accord : seul le compte libre passe.
    await run();
    const taste = JSON.parse(sent) as { vus: { id: string }[]; watchlist: { id: string }[]; candidats: { id: string }[] };
    expect(taste.vus.map((t) => t.id)).toEqual(["movie:4"]);
    expect(taste.watchlist.map((t) => t.id)).toEqual(["movie:603"]);
    expect(taste.candidats.map((t) => t.id)).not.toContain("movie:4");
    expect(await forYou(free)).toEqual({ source: "assistant", ids: [2] });
  });

  it("attend que l'historique soit lu, et garde les anciens choix si TMDB ne répond pas", async () => {
    await consent(member, true);
    await env.DB.prepare("DELETE FROM plex_history").run();
    await run();
    expect(callsTo("api.anthropic.com")).toHaveLength(0);
    const checked = () => env.DB.prepare("SELECT picks_checked_at AS at FROM users WHERE id = ?").bind(member.user.id).first<{ at: number | null }>();
    expect((await checked())?.at).toBeNull();

    await seen(member, "movie", 603, NOW - 10);
    claude = () => claudePicks(["movie:2"]);
    await run();
    expect(await forYou(member)).toEqual({ source: "assistant", ids: [2] });

    delete titles["/3/movie/603"];
    await env.DB.prepare("DELETE FROM tmdb_cache").run();
    const later = NOW + PICKS_INTERVAL + 60;
    await run(later);
    expect(await picksOf(member)).not.toBeNull();
    expect((await checked())?.at).toBe(later - PICKS_INTERVAL + PICKS_RETRY);
  });

  it("une fois par jour ; l'accord retiré efface les choix et revient à TMDB", async () => {
    await consent(member, true);
    claude = () => claudePicks(["movie:2"]);
    await run();
    await run(NOW + 3600);
    await run(NOW + PICKS_INTERVAL - 1);
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
    await run(NOW + PICKS_INTERVAL);
    expect(callsTo("api.anthropic.com")).toHaveLength(2);

    const response = await consent(member, false);
    // Un « non » est une réponse : l'app ne repose plus la question d'elle-même.
    expect(((await response.json()) as { user: Record<string, unknown> }).user).toMatchObject({
      ai_consent: false,
      ai_consent_answered: true,
    });
    expect(await picksOf(member)).toBeNull();
    expect(await forYou(member)).toEqual({ source: "tmdb", ids: [1, 2, 3] });
    expect((await consent(member, "oui" as unknown as boolean)).status).toBe(400);
  });

  it("Claude en panne : les anciens choix restent, nouvel essai 6 h plus tard", async () => {
    await consent(member, true);
    claude = () => claudePicks(["movie:1"]);
    await run();
    claude = () => new Response("{}", { status: 500 });
    await run(NOW + PICKS_INTERVAL);
    expect(JSON.parse((await picksOf(member)) ?? "[]")).toHaveLength(1);
    const before = callsTo("api.anthropic.com").length;
    await run(NOW + PICKS_INTERVAL + PICKS_RETRY - 1);
    expect(callsTo("api.anthropic.com")).toHaveLength(before);
    claude = () => claudePicks(["movie:2", "movie:1"]);
    await run(NOW + PICKS_INTERVAL + PICKS_RETRY);
    expect(JSON.parse((await picksOf(member)) ?? "[]")).toHaveLength(2);
  });

  it(`au plus ${MAX_PICKS_PER_RUN} invités par passage, ${MAX_PICKS} titres par invité, et rien sans clé Anthropic`, async () => {
    const guests = [member, other];
    while (guests.length <= MAX_PICKS_PER_RUN) {
      guests.push(await signInMember("google", { subject: `historique-${guests.length + 1}` }));
    }
    titles["/3/movie/603"] = { id: 603, title: "Film 603", recommendations: { results: Array.from({ length: 20 }, (_, i) => rec(i + 1)) } };
    for (const [index, guest] of guests.entries()) {
      await link(guest, 7 + index, `compte ${index}`);
      if (guest !== member) await seen(guest, "movie", 603, NOW - 10);
      await consent(guest, true);
    }
    claude = () => claudePicks(Array.from({ length: 20 }, (_, i) => `movie:${i + 1}`));
    await run();
    expect(callsTo("api.anthropic.com")).toHaveLength(MAX_PICKS_PER_RUN);
    await run(NOW + 3600);
    expect(callsTo("api.anthropic.com")).toHaveLength(guests.length);
    expect(JSON.parse((await picksOf(member)) ?? "[]")).toHaveLength(MAX_PICKS);

    await saveSettings({ plex: PLEX });
    await run(NOW + 2 * PICKS_INTERVAL);
    expect(callsTo("api.anthropic.com")).toHaveLength(guests.length);
  });

  it("supprimer le compte efface son historique et ses choix", async () => {
    const leaving = await signInMember("google", { subject: "historique-partant" });
    await link(leaving, 42, "partant");
    await seen(leaving, "movie", 603, NOW - 10);
    await env.DB.prepare("INSERT INTO picks (user_id, titles, generated_at) VALUES (?, '[]', ?)").bind(leaving.user.id, NOW).run();
    expect((await call("DELETE", "/v1/me", {}, leaving.access_token)).status).toBe(204);
    expect(await historyOf(leaving)).toEqual([]);
    expect(await picksOf(leaving)).toBeNull();
  });
});
