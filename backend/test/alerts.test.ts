import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { ALERT_INTERVAL, MAX_ALERTS_PER_RUN, STREAMING_REPEAT, titleState } from "../src/alerts";
import { runAutomation } from "../src/autosearch";
import { NOW, call, deps, fetchCalls, pushes, replyToFetch, setNow, signIn, signInMember, type SessionBody } from "./fakes";

// TMDB est simulé : chaque fiche est servie selon son chemin, et peut changer
// entre deux passages (le cache du relais est vidé à chaque fois).

const MATRIX = 603;
const SEVERANCE = 95396;

function provider(name: string, priority: number) {
  return { provider_id: priority, provider_name: name, logo_path: "/logo.png", display_priority: priority };
}

/** Fiches servies par le faux TMDB ; `null` : TMDB en panne. */
let fiches: Record<string, Record<string, unknown> | null>;

function movie(france?: Record<string, unknown>) {
  return { id: MATRIX, title: "Matrix", release_date: "1999-03-30", "watch/providers": { results: france ? { FR: france } : {} } };
}

function series(lastSeason: number | null, france?: Record<string, unknown>) {
  return {
    id: SEVERANCE,
    name: "Severance",
    first_air_date: "2022-02-17",
    seasons: [{ season_number: 1 }, { season_number: 2 }, { season_number: 3 }],
    last_episode_to_air: lastSeason === null ? null : { season_number: lastSeason, episode_number: 1 },
    "watch/providers": { results: france ? { FR: france } : {} },
  };
}

beforeEach(async () => {
  setNow(NOW);
  fetchCalls.length = 0;
  pushes.length = 0;
  fiches = { [`/3/movie/${MATRIX}`]: movie(), [`/3/tv/${SEVERANCE}`]: series(1) };
  replyToFetch((url) => {
    const fiche = fiches[new URL(url).pathname];
    if (fiche === null) return new Response("{}", { status: 503 });
    return fiche ? Response.json(fiche) : new Response('{"status_code":34}', { status: 404 });
  });
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items"),
    env.DB.prepare("DELETE FROM requests"),
    env.DB.prepare("DELETE FROM title_alerts"),
    env.DB.prepare("DELETE FROM tmdb_cache"),
  ]);
});

let counter = 0;

/** Compte libre avec un appareil Android ; son jeton sert à retrouver ses push. */
async function freeAccount(): Promise<{ session: SessionBody; token: string }> {
  counter += 1;
  const session = (await (await signIn("google", { subject: `alerte-${counter}` })).json()) as SessionBody;
  const token = `fcm-alerte-${counter}_ABCDEFGHIJKLMNOPQRSTUVWXYZ:0123456789`;
  expect((await call("PUT", "/v1/devices", { platform: "android", token }, session.access_token)).status).toBe(204);
  return { session, token };
}

async function add(session: SessionBody, path: string, body: unknown = {}) {
  expect((await call("PUT", `/v1/watchlist/${path}`, body, session.access_token)).status).toBe(200);
}

/** Un passage horaire, avec des fiches TMDB fraîches. */
async function run(now: number) {
  setNow(now);
  await env.DB.prepare("DELETE FROM tmdb_cache").run();
  await runAutomation(env, deps.fetch, deps.push(env), now);
}

const sentTo = (token: string) => pushes.filter((p) => p.token === token).map((p) => [p.message.bodyKey, p.message.bodyArgs]);

describe("arrivée en streaming", () => {
  it("note l'état au premier passage, puis prévient qui n'a pas vu le film", async () => {
    const alex = await freeAccount();
    const sam = await freeAccount();
    await add(alex.session, `movie/${MATRIX}`);
    await add(sam.session, `movie/${MATRIX}`, { watched: true });
    await run(NOW);
    expect(pushes).toEqual([]);

    fiches[`/3/movie/${MATRIX}`] = movie({ flatrate: [provider("Plateforme B", 5), provider("Plateforme A", 1)] });
    await run(NOW + ALERT_INTERVAL);
    expect(sentTo(alex.token)).toEqual([["push_streaming", ["Plateforme A"]]]);
    expect(pushes[0]?.message).toMatchObject({ title: "Matrix", collapseKey: `movie-${MATRIX}`, mediaType: "movie", tmdbId: MATRIX });
    expect(sentTo(sam.token)).toEqual([]);

    // Toujours en streaming : rien de plus.
    await run(NOW + 2 * ALERT_INTERVAL);
    expect(pushes).toHaveLength(1);
  });

  it("ne prévient pas d'un titre déjà en streaming à l'ajout", async () => {
    const alex = await freeAccount();
    fiches[`/3/movie/${MATRIX}`] = movie({ ads: [provider("Plateforme gratuite", 1)] });
    await add(alex.session, `movie/${MATRIX}`);
    await run(NOW);
    await run(NOW + ALERT_INTERVAL);
    expect(pushes).toEqual([]);
  });

  it("n'annonce un retour en streaming qu'une fois par mois", async () => {
    const alex = await freeAccount();
    await add(alex.session, `movie/${MATRIX}`);
    await run(NOW);
    const streaming = movie({ flatrate: [provider("Plateforme A", 1)] });
    fiches[`/3/movie/${MATRIX}`] = streaming;
    await run(NOW + ALERT_INTERVAL);
    fiches[`/3/movie/${MATRIX}`] = movie();
    await run(NOW + 2 * ALERT_INTERVAL);
    fiches[`/3/movie/${MATRIX}`] = streaming;
    await run(NOW + 3 * ALERT_INTERVAL);
    expect(pushes).toHaveLength(1);

    fiches[`/3/movie/${MATRIX}`] = movie();
    await run(NOW + STREAMING_REPEAT);
    fiches[`/3/movie/${MATRIX}`] = streaming;
    await run(NOW + STREAMING_REPEAT + ALERT_INTERVAL + 1);
    expect(pushes).toHaveLength(2);
  });

  it("ne relit pas un titre avant 12 heures", async () => {
    const alex = await freeAccount();
    await add(alex.session, `movie/${MATRIX}`);
    await run(NOW);
    fetchCalls.length = 0;
    await run(NOW + 3600);
    expect(fetchCalls).toEqual([]);
  });
});

describe("nouvelle saison", () => {
  it("prévient tous ceux qui suivent la série, « Vu » compris", async () => {
    const alex = await freeAccount();
    const sam = await freeAccount();
    await add(alex.session, `tv/${SEVERANCE}`);
    await add(sam.session, `tv/${SEVERANCE}`, { watched: true });
    await run(NOW);
    fiches[`/3/tv/${SEVERANCE}`] = series(2);
    await run(NOW + ALERT_INTERVAL);
    expect(sentTo(alex.token)).toEqual([["push_new_season", ["2"]]]);
    expect(sentTo(sam.token)).toEqual([["push_new_season", ["2"]]]);
    expect(pushes[0]?.message.title).toBe("Severance");
  });

  it("annonce la première saison d'une série pas encore diffusée", async () => {
    const alex = await freeAccount();
    fiches[`/3/tv/${SEVERANCE}`] = series(null);
    await add(alex.session, `tv/${SEVERANCE}`);
    await run(NOW);
    fiches[`/3/tv/${SEVERANCE}`] = series(1);
    await run(NOW + ALERT_INTERVAL);
    expect(sentTo(alex.token)).toEqual([["push_new_season", ["1"]]]);
  });

  it("n'envoie qu'une push par personne quand tout arrive en même temps", async () => {
    const alex = await freeAccount();
    const sam = await freeAccount();
    await add(alex.session, `tv/${SEVERANCE}`);
    await add(sam.session, `tv/${SEVERANCE}`, { watched: true });
    await run(NOW);
    fiches[`/3/tv/${SEVERANCE}`] = series(2, { flatrate: [provider("Plateforme A", 1)] });
    await run(NOW + ALERT_INTERVAL);
    expect(sentTo(alex.token)).toEqual([["push_streaming", ["Plateforme A"]]]);
    expect(sentTo(sam.token)).toEqual([["push_new_season", ["2"]]]);
  });

  it("ne réannonce pas une saison après une fiche corrigée à la baisse", async () => {
    const alex = await freeAccount();
    await add(alex.session, `tv/${SEVERANCE}`);
    await run(NOW);
    fiches[`/3/tv/${SEVERANCE}`] = series(2);
    await run(NOW + ALERT_INTERVAL);
    fiches[`/3/tv/${SEVERANCE}`] = series(1);
    await run(NOW + 2 * ALERT_INTERVAL);
    fiches[`/3/tv/${SEVERANCE}`] = series(2);
    await run(NOW + 3 * ALERT_INTERVAL);
    expect(sentTo(alex.token)).toEqual([["push_new_season", ["2"]]]);
  });
});

describe("passage", () => {
  it("ignore les comptes en mode Plex", async () => {
    const circle = await signInMember("google", { subject: "alerte-cercle" });
    await add(circle, `movie/${MATRIX}`);
    fetchCalls.length = 0;
    await run(NOW);
    expect(fetchCalls).toEqual([]);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM title_alerts").first<{ n: number }>()).toEqual({ n: 0 });
  });

  it("ne relit plus un film vu de tous", async () => {
    const alex = await freeAccount();
    await add(alex.session, `movie/${MATRIX}`, { watched: true });
    fetchCalls.length = 0;
    await run(NOW);
    expect(fetchCalls).toEqual([]);
  });

  it("repart d'un état relu quand un film vu redevient à voir", async () => {
    const alex = await freeAccount();
    await add(alex.session, `movie/${MATRIX}`);
    await run(NOW);
    await add(alex.session, `movie/${MATRIX}`, { watched: true });
    await run(NOW + ALERT_INTERVAL);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM title_alerts").first<{ n: number }>()).toEqual({ n: 0 });
    // Arrivé en streaming pendant qu'il était « Vu » : pas une nouvelle.
    fiches[`/3/movie/${MATRIX}`] = movie({ flatrate: [provider("Plateforme A", 1)] });
    setNow(NOW); // Session encore valable.
    await add(alex.session, `movie/${MATRIX}`, { watched: false });
    await run(NOW + 2 * ALERT_INTERVAL);
    expect(pushes).toEqual([]);
  });

  it("garde l'état connu quand TMDB est en panne, et n'envoie rien", async () => {
    const alex = await freeAccount();
    await add(alex.session, `movie/${MATRIX}`);
    await run(NOW);
    fiches[`/3/movie/${MATRIX}`] = null;
    await run(NOW + ALERT_INTERVAL);
    fiches[`/3/movie/${MATRIX}`] = movie({ flatrate: [provider("Plateforme A", 1)] });
    await run(NOW + 2 * ALERT_INTERVAL);
    expect(sentTo(alex.token)).toEqual([["push_streaming", ["Plateforme A"]]]);
  });

  it("oublie un titre que plus personne ne suit : un nouvel ajout repart de zéro", async () => {
    const alex = await freeAccount();
    await add(alex.session, `tv/${SEVERANCE}`);
    await run(NOW);
    expect((await call("DELETE", `/v1/watchlist/tv/${SEVERANCE}`, undefined, alex.session.access_token)).status).toBe(204);
    await run(NOW + ALERT_INTERVAL);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM title_alerts").first<{ n: number }>()).toEqual({ n: 0 });
    fiches[`/3/tv/${SEVERANCE}`] = series(3);
    setNow(NOW); // Session encore valable.
    await add(alex.session, `tv/${SEVERANCE}`);
    await run(NOW + 2 * ALERT_INTERVAL);
    expect(pushes).toEqual([]);
  });

  it(`relit au plus ${MAX_ALERTS_PER_RUN} titres par passage`, async () => {
    const alex = await freeAccount();
    const rows = Array.from({ length: MAX_ALERTS_PER_RUN + 5 }, (_, index) =>
      env.DB.prepare(
        `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, title, added_at, updated_at)
         VALUES (?, 'movie', ?, 'Film', ?, ?)`,
      ).bind(alex.session.user.id, 1000 + index, NOW, NOW),
    );
    await env.DB.batch(rows);
    fetchCalls.length = 0;
    await run(NOW);
    expect(fetchCalls).toHaveLength(MAX_ALERTS_PER_RUN);
  });
});

describe("état d'une fiche", () => {
  it("préfère l'abonnement, puis la plus haute priorité d'affichage", () => {
    const france = {
      free: [provider("Gratuite", 0)],
      flatrate: [provider("Deuxième", 4), provider("Première", 2), { provider_name: "" }, null],
    };
    expect(titleState(movie(france), "movie")).toEqual({ provider: "Première", lastSeason: null });
    expect(titleState(movie({ rent: [provider("Location", 1)], free: [provider("Gratuite", 3)] }), "movie").provider).toBe("Gratuite");
    expect(titleState(movie({ rent: [provider("Location", 1)], buy: [provider("Achat", 1)] }), "movie").provider).toBeNull();
  });

  it("ignore une fiche sans offre, des saisons illisibles ou la saison 0", () => {
    expect(titleState({}, "tv")).toEqual({ provider: null, lastSeason: null });
    expect(titleState({ "watch/providers": "illisible", last_episode_to_air: { season_number: 0 } }, "tv").lastSeason).toBeNull();
    expect(titleState({ last_episode_to_air: { season_number: "2" } }, "tv").lastSeason).toBeNull();
    expect(titleState(series(3), "tv").lastSeason).toBe(3);
    expect(titleState(series(3), "movie").lastSeason).toBeNull();
  });
});
