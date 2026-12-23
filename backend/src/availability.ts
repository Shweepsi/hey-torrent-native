/**
 * Arrivée d'un média sur Plex : mise à jour de `library`, dédoublonnage,
 * passage de la demande en « disponible » et push vers chaque personne qui
 * l'attend (schéma des demandes : migration 0003).
 */
import type { FetchLike } from "./apple";
import type { Env } from "./env";
import type { PushMessage, PushSender, Platform } from "./push";
import { airedEpisodesOf, airedSoFar, missingSeasons, wantedSeasons } from "./seasons";
import type { MediaType, RequestStatus } from "./watchlist";

/** Fenêtre pendant laquelle les arrivées d'une même saison ne font qu'une push. */
export const GROUPING_WINDOW = 6 * 3600;

/** Un média reconnu, en identifiants TMDB : un film, ou une saison (un épisode) d'une série. */
export type Arrival = {
  tmdbId: number;
  /** Titre du film ou de la série donné par Plex ; vide s'il manque. */
  title: string;
} & ({ mediaType: "movie" } | { mediaType: "tv"; season: number; episode?: number });

const seasonOf = (arrival: Arrival): number | null => (arrival.mediaType === "tv" ? arrival.season : null);

export type ArrivalOutcome = "duplicate" | "grouped" | "no_request" | "notified";

export function eventKey(arrival: Arrival): string {
  if (arrival.mediaType === "movie") return `movie:${arrival.tmdbId}`;
  if (arrival.episode === undefined) return `tv:${arrival.tmdbId}:s${arrival.season}`;
  return `tv:${arrival.tmdbId}:s${arrival.season}e${arrival.episode}`;
}

function message(arrival: Arrival, title: string): PushMessage {
  const base = { title, collapseKey: `${arrival.mediaType}-${arrival.tmdbId}`, mediaType: arrival.mediaType, tmdbId: arrival.tmdbId };
  if (arrival.mediaType === "movie") return { ...base, bodyKey: "push_available_movie", bodyArgs: [] };
  if (arrival.episode === undefined) {
    return { ...base, bodyKey: "push_available_season", bodyArgs: [String(arrival.season)] };
  }
  return { ...base, bodyKey: "push_available_episode", bodyArgs: [String(arrival.season), String(arrival.episode)] };
}

/** Personnes qui attendent ce média (et, pour une série, cette saison). */
async function waitingUsers(env: Env, arrival: Arrival): Promise<string[]> {
  const season = seasonOf(arrival);
  const { results } = await env.DB.prepare(
    `SELECT DISTINCT w.user_id AS user_id
     FROM watchlist_items w JOIN requests r ON r.id = w.request_id
     WHERE r.media_type = ?1 AND r.tmdb_id = ?2 AND w.deleted_at IS NULL
       AND (?3 IS NULL OR w.seasons IS NULL OR EXISTS (SELECT 1 FROM json_each(w.seasons) WHERE value = ?3))`,
  )
    .bind(arrival.mediaType, arrival.tmdbId, season)
    .all<{ user_id: string }>();
  return results.map((row) => row.user_id);
}

/** Une push est déjà partie pour cette série (cette saison) il y a peu. */
async function recentlyPushed(env: Env, arrival: Arrival, key: string, now: number): Promise<boolean> {
  if (arrival.mediaType !== "tv") return false;
  const row = await env.DB.prepare(
    `SELECT 1 AS hit FROM notified
     WHERE media_type = 'tv' AND tmdb_id = ?1 AND pushed = 1 AND created_at > ?2 AND event_key <> ?3
       AND (?4 IS NULL OR season IS NULL OR season = ?4)
     LIMIT 1`,
  )
    .bind(arrival.tmdbId, now - GROUPING_WINDOW, key, arrival.season)
    .first<{ hit: number }>();
  return row !== null;
}

interface DeviceRow {
  token: string;
  platform: Platform;
}

/** Appareils des personnes `users` dont l'accès est actif et la session encore valable. */
async function devicesOf(env: Env, users: string[], now: number): Promise<DeviceRow[]> {
  if (users.length === 0) return [];
  const { results } = await env.DB.prepare(
    `SELECT d.token AS token, d.platform AS platform
     FROM devices d JOIN sessions s ON s.id = d.session_id JOIN users u ON u.id = d.user_id
     WHERE d.user_id IN (SELECT value FROM json_each(?1)) AND u.status = 'active'
       AND s.revoked_at IS NULL AND s.expires_at > ?2`,
  )
    .bind(JSON.stringify(users), now)
    .all<DeviceRow>();
  return results;
}

/** Envoie `message` à ces appareils ; oublie ceux dont le jeton est périmé. */
export async function pushTo(env: Env, sender: PushSender, devices: DeviceRow[], push: PushMessage): Promise<number> {
  const outcomes = await Promise.all(devices.map((d) => sender.send(d.platform, d.token, push)));
  const gone = devices.filter((_, index) => outcomes[index] === "gone").map((d) => d.token);
  if (gone.length > 0) {
    await env.DB.prepare("DELETE FROM devices WHERE token IN (SELECT value FROM json_each(?))")
      .bind(JSON.stringify(gone))
      .run();
  }
  return outcomes.filter((outcome) => outcome === "sent").length;
}

/** Appareils encore valables de ces personnes (accès, demandes d'accès). */
export function devicesOfUsers(env: Env, userIds: string[], now: number): Promise<DeviceRow[]> {
  return devicesOf(env, userIds, now);
}

/**
 * Passe la demande en « disponible » : un film dès son arrivée, une série
 * quand chaque saison voulue est sur Plex en entier. Si TMDB ne répond pas,
 * l'état ne change pas : la prochaine arrivée réessaiera.
 */
async function markAvailable(
  env: Env,
  fetcher: FetchLike,
  arrival: Arrival,
  request: { id: string; status: RequestStatus },
  now: number,
): Promise<void> {
  if (request.status === "available") return;
  if (arrival.mediaType === "tv") {
    const aired = await airedEpisodesOf(env, fetcher, arrival.tmdbId, now);
    if (!aired) return;
    const missing = await missingSeasons(env, arrival.tmdbId, await wantedSeasons(env, request.id), aired);
    if (missing.length > 0) return;
  }
  await env.DB.prepare(
    "UPDATE requests SET status = 'available', reopened_at = NULL, updated_at = ?1, available_at = ?1 WHERE id = ?2 AND status <> 'available'",
  )
    .bind(now, request.id)
    .run();
}

/**
 * Saison annoncée : note combien d'épisodes étaient diffusés si la diffusion
 * continue. Rend vrai quand une saison notée ainsi est maintenant complète :
 * c'est une nouvelle arrivée.
 */
async function noteAiredSoFar(env: Env, fetcher: FetchLike, arrival: Arrival, key: string, now: number): Promise<boolean> {
  if (arrival.mediaType !== "tv" || arrival.season === undefined || arrival.episode !== undefined) return false;
  const soFar = await airedSoFar(env, fetcher, arrival.tmdbId, arrival.season, now);
  if (soFar === undefined) return false;
  if (soFar !== null) {
    // Une annonce toute neuve, ou déjà notée : une saison finie ne redevient pas incomplète.
    await env.DB.prepare("UPDATE notified SET episodes = ?1 WHERE event_key = ?2 AND (episodes IS NOT NULL OR created_at = ?3)")
      .bind(soFar, key, now)
      .run();
    return false;
  }
  const result = await env.DB.prepare("UPDATE notified SET episodes = NULL, created_at = ?1 WHERE event_key = ?2 AND episodes IS NOT NULL")
    .bind(now, key)
    .run();
  return result.meta.changes === 1;
}

/**
 * `origin` : `"hook"` pour une arrivée annoncée par un webhook, `"library"`
 * pour un titre lu dans la bibliothèque Plex. Une arrivée déjà notée ne
 * prévient personne une seconde fois, mais l'état de la demande est quand
 * même mis à jour : un titre arrivé avant d'être demandé est « disponible ».
 * La lecture de la bibliothèque laisse en attente une demande que
 * l'administrateur a remise en attente à la main.
 */
export async function processArrival(
  env: Env,
  fetcher: FetchLike,
  sender: PushSender,
  arrival: Arrival,
  now: number,
  origin: "hook" | "library" = "hook",
): Promise<ArrivalOutcome> {
  const key = eventKey(arrival);
  const [, inserted] = await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at, added_at) VALUES (?1, ?2, ?3, ?3, ?3)
       ON CONFLICT (media_type, tmdb_id) DO UPDATE SET last_seen_at = ?3, added_at = COALESCE(library.added_at, ?3)`,
    ).bind(arrival.mediaType, arrival.tmdbId, now),
    env.DB.prepare(
      "INSERT OR IGNORE INTO notified (event_key, media_type, tmdb_id, season, created_at) VALUES (?, ?, ?, ?, ?)",
    ).bind(key, arrival.mediaType, arrival.tmdbId, seasonOf(arrival), now),
  ]);
  const completed = await noteAiredSoFar(env, fetcher, arrival, key, now);
  const duplicate = (!inserted || inserted.meta.changes !== 1) && !completed;

  const request = await env.DB.prepare("SELECT id, title, status, reopened_at FROM requests WHERE media_type = ? AND tmdb_id = ?")
    .bind(arrival.mediaType, arrival.tmdbId)
    .first<{ id: string; title: string; status: RequestStatus; reopened_at: number | null }>();
  if (request && !(origin === "library" && request.reopened_at !== null)) {
    await markAvailable(env, fetcher, arrival, request, now);
  }
  if (duplicate) return "duplicate";
  if (!request) return "no_request";

  if (await recentlyPushed(env, arrival, key, now)) return "grouped";
  const devices = await devicesOf(env, await waitingUsers(env, arrival), now);
  if (devices.length === 0) return "notified";
  await env.DB.prepare("UPDATE notified SET pushed = 1 WHERE event_key = ?").bind(key).run();
  await pushTo(env, sender, devices, message(arrival, arrival.title || request.title));
  return "notified";
}
