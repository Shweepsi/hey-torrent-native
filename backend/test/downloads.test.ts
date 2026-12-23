import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { PLEX_INTERVAL, runAutomation } from "../src/autosearch";
import { ABSENT_AFTER, STUCK_AFTER } from "../src/downloads";
import { NOW, bootstrapAdmin, call, deps, pushes, replyToFetch, setNow, type SessionBody } from "./fakes";

// qBittorrent, Plex et TMDB sont simulés : adresses en `.test`, jetons factices.

const HOUR = 3600;
const DAY = 24 * HOUR;
const SHOW = 909;
let admin: SessionBody;
let torrents: Record<string, unknown>[] | Response;
let aired: number;
let onPlex: number;

const torrent = (request: string, fields: Record<string, unknown> = {}) => ({
  name: "Le.Film.2024.1080p", state: "downloading", progress: 0.5, size: 100, added_on: 1, tags: `heywatchlist, hw-${request}`, ...fields,
});

beforeAll(async () => {
  admin = await bootstrapAdmin();
  const device = { platform: "android", token: "fcm-token_ABCDEFGHIJKLMNOPQRSTUVWXYZ:0123456789" };
  expect((await call("PUT", "/v1/devices", device, admin.access_token)).status).toBe(204);
  const settings = {
    sources: [],
    qbittorrent: { url: "https://qbit.test", auth: { kind: "bearer", token: "jeton-qbit" } },
    plex: { url: "https://plex.test", token: "jeton-plex" },
  };
  expect((await call("PUT", "/v1/admin/settings", { settings: JSON.stringify(settings) }, admin.access_token)).status).toBe(200);
});

beforeEach(async () => {
  pushes.length = 0;
  setNow(NOW);
  torrents = [];
  aired = 2;
  onPlex = 2;
  await env.DB.batch(["watchlist_items", "requests", "tmdb_cache", "library", "notified"].map((table) => env.DB.prepare(`DELETE FROM ${table}`)));
  await env.DB.prepare("UPDATE automation SET plex_synced_at = NULL").run();
  replyToFetch((raw) => {
    const url = new URL(raw);
    if (url.pathname === "/api/v2/torrents/info") {
      expect(url.searchParams.get("tag")).toBe("heywatchlist");
      return torrents instanceof Response ? torrents.clone() : Response.json(torrents);
    }
    if (url.hostname === "api.themoviedb.org") {
      return Response.json({
        id: SHOW, name: "La Série",
        last_episode_to_air: { season_number: 1, episode_number: aired },
        seasons: [{ season_number: 1, episode_count: 4 }],
      });
    }
    if (url.pathname === "/library/sections") return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "show" }] } });
    if (url.pathname === "/library/sections/1/all") {
      return Response.json({ MediaContainer: { totalSize: 1, Metadata: [{ type: "show", ratingKey: "9", title: "La Série", Guid: [{ id: `tmdb://${SHOW}` }] }] } });
    }
    if (url.pathname === "/library/metadata/9/allLeaves") {
      return Response.json({ MediaContainer: { Metadata: Array.from({ length: onPlex }, (_, i) => ({ parentIndex: 1, index: i + 1 })) } });
    }
    return new Response("{}", { status: 404 });
  });
});

const run = async (now = NOW) => {
  setNow(now);
  await runAutomation(env, deps.fetch, deps.push(env), now);
};

async function request(id: string, mediaType: "movie" | "tv" = "movie", status = "in_progress") {
  await env.DB.prepare(
    `INSERT INTO requests (id, media_type, tmdb_id, title, year, status, created_at, updated_at, release_title)
     VALUES (?1, ?2, ?3, 'Titre', 2024, ?4, ?5, ?5, 'Titre.2024')`,
  )
    .bind(id, mediaType, SHOW, status, NOW)
    .run();
}

const download = (id: string) =>
  env.DB.prepare("SELECT download_state AS state, download_progress AS progress, download_since AS since FROM requests WHERE id = ?").bind(id).first();

/** Ce que voit l'administrateur. */
async function problem(id: string) {
  setNow(NOW); // Le jeton de session ne vaut que quelques minutes.
  const response = await call("GET", "/v1/admin/requests?status=all", undefined, admin.access_token);
  return ((await response.json()) as { requests: { id: string; problem: unknown }[] }).requests.find((r) => r.id === id)?.problem;
}
const alerts = () => pushes.filter((p) => p.message.bodyKey === "push_downloads_stuck").map((p) => p.message.bodyArgs);

describe("suivi des envois", () => {
  it("note l'avancement ; sans avancer pendant 24 h, prévient une seule fois", async () => {
    await request("r1");
    torrents = [torrent("r1", { progress: 0.2 }), { illisible: true }];
    await run();
    expect(await download("r1")).toEqual({ state: "downloading", progress: 0.2, since: NOW });
    torrents = [torrent("r1", { progress: 0.4, state: "stalledDL" })];
    await run(NOW + HOUR);
    await run(NOW + STUCK_AFTER);
    expect(alerts()).toEqual([]);
    await run(NOW + HOUR + STUCK_AFTER);
    await run(NOW + 2 * HOUR + STUCK_AFTER);
    expect(await download("r1")).toMatchObject({ state: "stuck", progress: 0.4 });
    expect(await problem("r1")).toBe("stuck");
    expect(alerts()).toEqual([["1"]]);
    torrents = [torrent("r1", { progress: 0.5 })];
    await run(NOW + 3 * HOUR + STUCK_AFTER);
    expect(await download("r1")).toMatchObject({ state: "downloading" });
    expect(await problem("r1")).toBeNull();
  });

  it("en pause : n'est pas bloqué ; en erreur : l'est tout de suite", async () => {
    await request("r1");
    torrents = [torrent("r1", { state: "pausedDL" })];
    await run();
    await run(NOW + 2 * DAY);
    expect(await download("r1")).toMatchObject({ state: "downloading" });
    torrents = [torrent("r1", { state: "missingFiles" })];
    await run(NOW + 2 * DAY + HOUR);
    expect(await download("r1")).toMatchObject({ state: "stuck" });
    expect(alerts()).toEqual([["1"]]);
  });

  it("supprimé avant la fin : signalé ; jamais vu, ou retiré une fois fini : rien", async () => {
    await request("r1");
    await run();
    expect(await download("r1")).toMatchObject({ state: null });
    torrents = [torrent("r1")];
    await run(NOW + HOUR);
    torrents = [];
    await run(NOW + 2 * HOUR);
    expect(await download("r1")).toMatchObject({ state: "gone" });
    expect(await problem("r1")).toBe("gone");
    expect(alerts()).toEqual([["1"]]);
    torrents = [torrent("r1", { progress: 1, state: "stalledUP" })];
    await run(NOW + 3 * HOUR);
    torrents = [];
    await run(NOW + 4 * HOUR);
    expect(await download("r1")).toMatchObject({ state: "done" });
    expect(alerts()).toHaveLength(1);
  });

  it("fini depuis 12 h sans arriver sur Plex : signalé", async () => {
    await request("r1");
    torrents = [torrent("r1", { progress: 1, state: "uploading" })];
    await run();
    await run(NOW + ABSENT_AFTER - 1);
    expect(alerts()).toEqual([]);
    await run(NOW + ABSENT_AFTER);
    expect(alerts()).toEqual([["1"]]);
    expect(await problem("r1")).toBe("absent");
  });

  it("saison arrivée après l'alerte, suite attendue : il n'y a plus rien à vérifier", async () => {
    aired = 4;
    onPlex = 0;
    await request("s2", "tv");
    await env.DB.batch([
      env.DB.prepare("UPDATE requests SET sent_seasons = '[1]' WHERE id = 's2'"),
      env.DB.prepare(
        `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at) VALUES (?1, 'tv', ?2, 's2', '[1,2]', ?3, ?3)`,
      ).bind(admin.user.id, SHOW, NOW),
    ]);
    torrents = [torrent("s2", { progress: 1, state: "uploading" })];
    await run();
    await run(NOW + ABSENT_AFTER);
    expect(await problem("s2")).toBe("absent");
    onPlex = 4;
    await run(NOW + ABSENT_AFTER + PLEX_INTERVAL);
    expect(await problem("s2")).toBeNull();
    expect(alerts()).toEqual([["1"]]);
  });

  it("nouvel envoi depuis le téléphone : le problème disparaît aussitôt", async () => {
    const id = "11111111-2222-4333-8444-555555555555";
    await request(id);
    torrents = [torrent(id, { state: "error" })];
    await run();
    expect(await problem(id)).toBe("stuck");
    const response = await call("POST", `/v1/admin/requests/${id}/start`, { release_title: "Le.Film.2024.720p" }, admin.access_token);
    expect(((await response.json()) as { request: unknown }).request).toMatchObject({ status: "in_progress", problem: null });
  });

  it("une autre version envoyée remplace celle qui est bloquée", async () => {
    await request("r1");
    torrents = [torrent("r1", { state: "error" }), torrent("r1", { name: "Le.Film.2024.720p", added_on: 2, progress: 0.1 })];
    await run();
    expect(await download("r1")).toMatchObject({ state: "downloading", progress: 0.1 });
  });

  it("qBittorrent ne répond pas : le dernier état reste, sans alerte", async () => {
    await request("r1");
    torrents = [torrent("r1")];
    await run();
    torrents = new Response("", { status: 502 });
    await run(NOW + HOUR);
    expect(await download("r1")).toMatchObject({ state: "downloading", progress: 0.5 });
    expect(alerts()).toEqual([]);
  });
});

describe("saison en cours de diffusion", () => {
  const status = async () => (await env.DB.prepare("SELECT status FROM requests WHERE id = 's1'").first<{ status: string }>())?.status;
  async function wanted() {
    await request("s1", "tv", "requested");
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at) VALUES (?1, 'tv', ?2, 's1', '[1]', ?3, ?3)`,
    )
      .bind(admin.user.id, SHOW, NOW)
      .run();
    await run();
    expect(await status()).toBe("available");
  }
  const FINISHED = NOW + 30 * DAY;

  it("reste disponible pendant la diffusion, repart en recherche à la fin s'il manque des épisodes", async () => {
    await wanted();
    aired = 3;
    await run(NOW + 7 * DAY);
    expect(await status()).toBe("available");
    aired = 4;
    await run(FINISHED);
    expect(await status()).toBe("requested");
    onPlex = 4;
    pushes.length = 0;
    await run(FINISHED + PLEX_INTERVAL);
    expect(await status()).toBe("available");
    expect(pushes.map((p) => p.message.bodyKey)).toEqual(["push_available_season"]);
  });

  it("les derniers épisodes sont déjà sur Plex à la fin : rien n'est rouvert", async () => {
    await wanted();
    aired = 4;
    onPlex = 4;
    await run(FINISHED);
    expect(await status()).toBe("available");
  });
});
