/**
 * Watchlist et demandes. Pour un compte en mode Plex (associé par
 * l'administrateur), ajouter un titre à sa watchlist crée sa demande, ou
 * rattache la personne à la demande existante (une seule par titre). Pour un
 * compte libre, la watchlist est personnelle : aucune demande. Dans les deux
 * modes, un titre marqué « Vu » reste une entrée (`watched_at`), hors de la
 * liste « à voir » ; en mode Plex, il quitte sa demande (une demande que plus
 * personne n'attend disparaît).
 * Le titre, l'affiche et l'année viennent de TMDB par le Worker, jamais de
 * l'app ; ils sont gardés sur l'entrée, pour qu'une association la transforme
 * en demande.
 *
 * Synchronisation : D1 est la source de vérité ; chaque écriture est
 * idempotente (l'app rejoue sa file d'attente hors ligne sans risque) et la
 * dernière reçue par le Worker l'emporte.
 */
import { inPlexMode } from "./accounts";
import type { FetchLike } from "./apple";
import type { Env } from "./env";
import { ApiError, json, noContent, readJson } from "./http";
import { authenticate } from "./sessions";
import { RESET_CANDIDATE, RESET_SEARCH } from "./autosearch";
import { airedEpisodes, airedEpisodesOf, arrivedShows, missingSeasons, seasonProgress, wantedSeasons, type AiredEpisodes, type SeasonProgress, type SentColumns } from "./seasons";
import { cachedTmdb } from "./tmdb";

export const WATCHLIST_PATH = "/v1/watchlist";
/** Paramètre de `GET /v1/watchlist` : `1` ajoute les titres marqués « Vu ». */
export const WATCHED_PARAM = "watched";

/** Entrées renvoyées au plus par `GET /v1/watchlist`. */
const MAX_ITEMS = 1000;
const MAX_SEASON = 99;

export type MediaType = "movie" | "tv";
export type RequestStatus = "requested" | "in_progress" | "available" | "refused";

/** Une entrée de la watchlist, telle que l'API la renvoie. */
export interface WatchlistItem {
  media_type: MediaType;
  tmdb_id: number;
  title: string;
  poster_path: string | null;
  year: number | null;
  /** Saisons voulues d'une série ; `null` : film ou série entière. */
  seasons: number[] | null;
  added_at: number;
  /** `saved` : entrée d'une watchlist personnelle (compte libre), sans demande. */
  status: RequestStatus | "saved";
  refusal_reason: string | null;
  /** Compte libre : marqué « Vu » à cette date ; `null` : à voir. */
  watched_at: number | null;
  /** Série demandée dont les saisons voulues n'en sont pas toutes au même point ; `null` : rien à préciser. */
  season_progress: PersonalProgress | null;
}

/** Le détail par saison, avec ce que cette personne a vu. */
export interface PersonalProgress extends SeasonProgress {
  /** Parmi `on_plex` : les saisons vues (marquées dans l'app, ou lues en entier sur Plex). */
  seen: number[];
}

/** `/v1/watchlist/{movie|tv}/{id}` → type et identifiant ; `null` si le chemin n'est pas de cette forme. */
export function parseItemPath(pathname: string): { mediaType: MediaType; tmdbId: number } | null {
  const match = /^\/v1\/watchlist\/(movie|tv)\/([0-9]{1,10})$/.exec(pathname);
  if (!match?.[1] || !match[2]) return null;
  const tmdbId = Number(match[2]);
  if (tmdbId < 1) return null;
  return { mediaType: match[1] as MediaType, tmdbId };
}

/** Une liste de saisons du corps : non vide, entiers de 0 à 99, triée, sans doublon. */
function seasonList(value: unknown, mediaType: MediaType): number[] {
  if (mediaType === "movie" || !Array.isArray(value) || value.length === 0 || value.length > MAX_SEASON + 1) {
    throw new ApiError("invalid_request");
  }
  for (const season of value) {
    if (typeof season !== "number" || !Number.isInteger(season) || season < 0 || season > MAX_SEASON) {
      throw new ApiError("invalid_request");
    }
  }
  return [...new Set(value as number[])].sort((a, b) => a - b);
}

/** Saisons du corps : absent ou `null` → toutes les saisons de la fiche ([allSeasons]) ; sinon liste non vide d'entiers 0 à 99, triée, sans doublon. */
function parseSeasons(body: Record<string, unknown>, mediaType: MediaType): number[] | null {
  const value = body.seasons;
  if (value === undefined || value === null) return null;
  return seasonList(value, mediaType);
}

/** Saisons que la personne vient de voir (`seen_seasons`) ; absent : aucune de plus. */
function parseSeen(body: Record<string, unknown>, mediaType: MediaType): number[] {
  const value = body.seen_seasons;
  return value === undefined || value === null ? [] : seasonList(value, mediaType);
}

/** « Vu » du corps : absent → inchangé (apps antérieures) ; sinon un booléen. */
function parseWatched(body: Record<string, unknown>): boolean | undefined {
  const value = body.watched;
  if (value === undefined) return undefined;
  if (typeof value !== "boolean") throw new ApiError("invalid_request");
  return value;
}

/**
 * Saisons d'une série sans choix (anciennes versions de l'app, fiche sans
 * saisons côté app) : celles de la fiche TMDB, hors spéciaux (saison 0),
 * annoncées comprises. `null` si la fiche n'en donne aucune. Une série ne
 * suit jamais seule une nouvelle saison (choix du propriétaire, 2026-12-15).
 */
export function allSeasons(seasons: Set<number>): number[] | null {
  const list = [...seasons].filter((season) => season > 0).sort((a, b) => a - b);
  return list.length > 0 ? list : null;
}

/** Titres « série entière » figés au plus par passage de la tâche horaire (fiches TMDB). */
export const FREEZE_BATCH = 40;

/**
 * Fige, une fois, les anciennes entrées « série entière » (`seasons = NULL`)
 * sur les saisons de leur fiche ([allSeasons]) : toutes les entrées vivantes
 * d'un titre à la fois, au plus [FREEZE_BATCH] titres, les plus anciens
 * d'abord. Un titre dont la fiche échoue ou n'a aucune saison est retenté au
 * passage suivant. Ne relance pas la recherche : le périmètre ne change pas
 * ce jour-là. Renvoie le nombre de titres figés.
 */
export async function freezeWholeSeries(env: Env, fetcher: FetchLike, now: number): Promise<number> {
  const { results } = await env.DB.prepare(
    `SELECT tmdb_id FROM watchlist_items
     WHERE media_type = 'tv' AND seasons IS NULL AND deleted_at IS NULL
     GROUP BY tmdb_id ORDER BY MIN(added_at), tmdb_id LIMIT ${FREEZE_BATCH}`,
  ).all<{ tmdb_id: number }>();
  let frozen = 0;
  for (const { tmdb_id: tmdbId } of results) {
    let seasons: number[] | null;
    try {
      seasons = allSeasons(readTmdbTitle(await cachedTmdb(env, fetcher, `tv/${tmdbId}`, new URLSearchParams(), now), "tv").seasons);
    } catch {
      continue;
    }
    if (!seasons) continue;
    await env.DB.prepare(
      `UPDATE watchlist_items SET seasons = ?1, updated_at = ?2
       WHERE media_type = 'tv' AND tmdb_id = ?3 AND seasons IS NULL AND deleted_at IS NULL`,
    )
      .bind(JSON.stringify(seasons), now, tmdbId)
      .run();
    frozen += 1;
  }
  return frozen;
}

/** Ce que le Worker garde d'une fiche TMDB. */
interface TmdbTitle {
  title: string;
  posterPath: string | null;
  year: number | null;
  /** Numéros des saisons connues de TMDB (séries). */
  seasons: Set<number>;
  /** Épisodes déjà diffusés par saison (séries). */
  aired: AiredEpisodes;
}

function text(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed.slice(0, 300) : null;
}

/** Fiche TMDB relue par le Worker ; `not_found` si elle est illisible. */
function readTmdbTitle(body: string, mediaType: MediaType): TmdbTitle {
  let root: Record<string, unknown>;
  try {
    root = JSON.parse(body) as Record<string, unknown>;
  } catch {
    throw new ApiError("provider_unavailable");
  }
  const title = mediaType === "movie" ? (text(root.title) ?? text(root.name)) : (text(root.name) ?? text(root.title));
  if (!title) throw new ApiError("not_found");
  const poster = text(root.poster_path);
  const date = text(mediaType === "movie" ? root.release_date : root.first_air_date);
  const yearMatch = date ? /^([0-9]{4})-[0-9]{2}-[0-9]{2}$/.exec(date) : null;
  const seasons = new Set<number>();
  if (Array.isArray(root.seasons)) {
    for (const season of root.seasons as unknown[]) {
      const number = (season as { season_number?: unknown } | null)?.season_number;
      if (typeof number === "number" && Number.isInteger(number)) seasons.add(number);
    }
  }
  return {
    title,
    posterPath: poster && /^\/[A-Za-z0-9._-]+$/.test(poster) && !poster.includes("..") ? poster : null,
    year: yearMatch?.[1] ? Number(yearMatch[1]) : null,
    seasons,
    aired: airedEpisodes(root),
  };
}

interface ItemRow {
  media_type: MediaType;
  tmdb_id: number;
  title: string;
  poster_path: string | null;
  year: number | null;
  seasons: string | null;
  added_at: number;
  status: RequestStatus | "saved";
  refusal_reason: string | null;
  watched_at: number | null;
  seen_seasons: string | null;
}

/**
 * Film déjà sur Plex et que personne n'a demandé : en mode Plex, l'ajouter le
 * garde de côté, sans demande (rien à chercher). `${id}` : son numéro TMDB.
 */
function keptAside(id: string): string {
  return `(EXISTS (SELECT 1 FROM library kl WHERE kl.media_type = 'movie' AND kl.tmdb_id = ${id})
    AND NOT EXISTS (SELECT 1 FROM requests kr WHERE kr.media_type = 'movie' AND kr.tmdb_id = ${id}))`;
}

/**
 * Mode Plex : les entrées et l'état de leur demande, puis les entrées sans
 * demande (`saved`) : titres marqués « Vu », avec leur date, et films déjà sur
 * Plex gardés de côté. Une autre entrée sans demande (association pas finie,
 * demande effacée) reste cachée.
 */
const REQUEST_ITEM_SELECT = `SELECT w.media_type, w.tmdb_id, COALESCE(r.title, w.title) AS title,
    COALESCE(r.poster_path, w.poster_path) AS poster_path, COALESCE(r.year, w.year) AS year, w.seasons, w.added_at,
    COALESCE(r.status, 'saved') AS status, r.refusal_reason, w.watched_at, w.seen_seasons
  FROM watchlist_items w LEFT JOIN requests r ON r.id = w.request_id
  WHERE w.user_id = ? AND w.deleted_at IS NULL
    AND (r.id IS NOT NULL OR (w.title IS NOT NULL AND (w.watched_at IS NOT NULL
      OR (w.request_id IS NULL AND w.media_type = 'movie' AND ${keptAside("w.tmdb_id")}))))`;

/** Compte libre : les entrées seules, sans demande. */
const SAVED_ITEM_SELECT = `SELECT w.media_type, w.tmdb_id, w.title, w.poster_path, w.year, w.seasons, w.added_at,
    'saved' AS status, NULL AS refusal_reason, w.watched_at, w.seen_seasons
  FROM watchlist_items w
  WHERE w.user_id = ? AND w.deleted_at IS NULL AND w.title IS NOT NULL`;

function itemSelect(plexMode: boolean): string {
  return plexMode ? REQUEST_ITEM_SELECT : SAVED_ITEM_SELECT;
}

/** Une valeur illisible de `seasons` (jamais écrite par ce Worker) vaut « série entière ». */
function seasonsOf(raw: string | null): number[] | null {
  if (raw === null) return null;
  try {
    const value: unknown = JSON.parse(raw);
    return Array.isArray(value) && value.every((n) => typeof n === "number") ? (value as number[]) : null;
  } catch {
    return null;
  }
}

function item(row: ItemRow): WatchlistItem {
  const { seen_seasons: _seen, ...entry } = row;
  return { ...entry, seasons: seasonsOf(row.seasons), season_progress: null };
}

/** Épisodes lus sur Plex par cette personne, par série puis par saison. */
async function episodesSeen(env: Env, userId: string, tmdbIds: number[]): Promise<Map<number, Map<number, number>>> {
  const { results } = await env.DB.prepare(
    "SELECT tmdb_id, episode_key FROM plex_episode_views WHERE user_id = ? AND tmdb_id IN (SELECT value FROM json_each(?))",
  )
    .bind(userId, JSON.stringify(tmdbIds))
    .all<{ tmdb_id: number; episode_key: string }>();
  const shows = new Map<number, Map<number, number>>();
  for (const { tmdb_id: tmdbId, episode_key: key } of results) {
    const season = Number(/^s([0-9]+)e/.exec(key)?.[1] ?? Number.NaN);
    if (Number.isNaN(season)) continue;
    const seasons = shows.get(tmdbId) ?? new Map<number, number>();
    seasons.set(season, (seasons.get(season) ?? 0) + 1);
    shows.set(tmdbId, seasons);
  }
  return shows;
}

/** Vue : marquée dans l'app, ou tous ses épisodes déjà diffusés lus sur Plex. */
function isSeen(season: number, marked: number[], read: Map<number, number> | undefined, aired: AiredEpisodes | null): boolean {
  if (marked.includes(season)) return true;
  const count = aired?.get(season) ?? 0;
  return count > 0 && (read?.get(season) ?? 0) >= count;
}

/**
 * Précise les séries demandées ou « en cours » : la demande est partagée, mais
 * chacun ne voit que l'état des saisons qu'il a choisies, et ce qu'il en a vu.
 * Toutes sur Plex : disponible, avec un détail seulement si une saison est
 * déjà vue ; aucune envoyée ni arrivée : demandée. Les noms des releases, lus
 * pour savoir ce qui est parti, ne sortent pas d'ici.
 */
async function withProgress(env: Env, fetcher: FetchLike, userId: string, rows: ItemRow[], now: number): Promise<WatchlistItem[]> {
  const items = rows.map(item);
  const wanted = items.filter((i) => i.media_type === "tv" && i.seasons !== null && i.status !== "saved" && i.status !== "refused");
  if (wanted.length === 0) return items;
  const marked = new Map(rows.filter((r) => r.media_type === "tv").map((r) => [r.tmdb_id, seasonsOf(r.seen_seasons) ?? []]));
  const read = await episodesSeen(env, userId, wanted.map((i) => i.tmdb_id));
  const seenAmong = async (tmdbId: number, seasons: number[]): Promise<number[]> => {
    const mine = marked.get(tmdbId) ?? [];
    const views = read.get(tmdbId);
    if (mine.length === 0 && !views) return [];
    // La fiche TMDB (en cache) ne sert qu'à juger les lectures sur Plex.
    const aired = views ? await airedEpisodesOf(env, fetcher, tmdbId, now) : null;
    return seasons.filter((season) => isSeen(season, mine, views, aired));
  };
  /** Tout est sur Plex : l'état suffit, sauf si une saison est déjà vue. */
  const available = async (entry: WatchlistItem, seasons: number[]): Promise<WatchlistItem> => {
    const seen = await seenAmong(entry.tmdb_id, seasons);
    const progress = { on_plex: seasons, seen, downloading: [], waiting: [], airing: [], announced: [] };
    return { ...entry, status: "available", season_progress: seen.length > 0 ? progress : null };
  };
  const open = (i: WatchlistItem) => i.media_type === "tv" && i.seasons !== null && (i.status === "in_progress" || i.status === "requested");
  const series = items.filter(open).map((i) => i.tmdb_id);
  const { results } = await env.DB.prepare(
    `SELECT tmdb_id, status, release_title, sent_seasons, reopened_at FROM requests
     WHERE media_type = 'tv' AND status IN ('requested', 'in_progress') AND tmdb_id IN (SELECT value FROM json_each(?))`,
  )
    .bind(JSON.stringify(series))
    .all<SentColumns & { tmdb_id: number; reopened_at: number | null }>();
  const arrived = await arrivedShows(env, series);
  // Demandée et rien d'arrivé : rien à préciser.
  const requests = new Map(results.filter((r) => r.status === "in_progress" || arrived.has(r.tmdb_id)).map((r) => [r.tmdb_id, r]));
  return Promise.all(
    items.map(async (entry) => {
      if (entry.media_type === "tv" && entry.status === "available" && entry.seasons !== null) return available(entry, entry.seasons);
      const request = open(entry) ? requests.get(entry.tmdb_id) : undefined;
      if (!request || entry.seasons === null) return entry;
      const progress = await seasonProgress(env, fetcher, entry.tmdb_id, request, entry.seasons, now);
      if (!progress || progress.downloading.length === entry.seasons.length) return entry;
      if (progress.on_plex.length === entry.seasons.length) {
        // Remise en attente à la main par l'administrateur : elle le reste.
        return request.reopened_at === null ? available(entry, entry.seasons) : entry;
      }
      if (progress.downloading.length + progress.on_plex.length > 0) {
        return { ...entry, season_progress: { ...progress, seen: await seenAmong(entry.tmdb_id, progress.on_plex) } };
      }
      return { ...entry, status: "requested" as const, season_progress: entry.status === "in_progress" ? { ...progress, seen: [] } : null };
    }),
  );
}

/**
 * `GET /v1/watchlist` : la watchlist du compte, la plus récente d'abord. Les
 * titres marqués « Vu » seulement avec `?watched=1` : les apps antérieures,
 * qui ne les connaissent pas, ne les montrent pas comme « à voir ».
 */
async function list(request: Request, env: Env, fetcher: FetchLike, now: number): Promise<Response> {
  const claims = await authenticate(request, env, now);
  const plexMode = await inPlexMode(env, claims.userId);
  const withWatched = new URL(request.url).searchParams.get(WATCHED_PARAM) === "1";
  const filter = withWatched ? "" : "AND w.watched_at IS NULL";
  const rows = await env.DB.prepare(`${itemSelect(plexMode)} ${filter} ORDER BY w.added_at DESC, w.tmdb_id LIMIT ${MAX_ITEMS}`)
    .bind(claims.userId)
    .all<ItemRow>();
  return json({ items: await withProgress(env, fetcher, claims.userId, rows.results, now) });
}

/**
 * Écrit l'entrée (ajout, saisons, « Vu », titre relu chez TMDB) ; `request_id`
 * est posé à part. `watched` absent : « Vu » inchangé (remis à zéro si
 * l'entrée avait été retirée) ; une entrée déjà vue garde sa date. `seen` :
 * saisons vues d'une série dont la personne attend la suite ([seenAfter]).
 */
function itemUpsert(
  env: Env,
  userId: string,
  mediaType: MediaType,
  tmdbId: number,
  seasons: number[] | null,
  watched: boolean | undefined,
  seen: number[] | null,
  tmdb: TmdbTitle,
  now: number,
): D1PreparedStatement {
  return env.DB.prepare(
    `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, title, poster_path, year, added_at, updated_at, deleted_at, watched_at, seen_seasons)
     VALUES (?1, ?2, ?3, NULL, ?4, ?5, ?6, ?7, ?8, ?8, NULL, CASE WHEN ?9 = 1 THEN ?8 END, ?10)
     ON CONFLICT (user_id, media_type, tmdb_id) DO UPDATE SET
       seasons = excluded.seasons, seen_seasons = excluded.seen_seasons,
       title = excluded.title, poster_path = excluded.poster_path, year = excluded.year,
       added_at = CASE WHEN watchlist_items.deleted_at IS NULL THEN watchlist_items.added_at ELSE excluded.added_at END,
       watched_at = CASE
         WHEN ?9 = 0 OR watchlist_items.deleted_at IS NOT NULL THEN excluded.watched_at
         WHEN ?9 = 1 THEN COALESCE(watchlist_items.watched_at, excluded.watched_at)
         ELSE watchlist_items.watched_at END,
       watched_source = CASE WHEN watchlist_items.deleted_at IS NULL THEN watchlist_items.watched_source END,
       updated_at = excluded.updated_at,
       deleted_at = NULL`,
  ).bind(
    userId,
    mediaType,
    tmdbId,
    seasons ? JSON.stringify(seasons) : null,
    tmdb.title,
    tmdb.posterPath,
    tmdb.year,
    now,
    watched === undefined ? null : watched ? 1 : 0,
    seen && seen.length > 0 ? JSON.stringify(seen) : null,
  );
}

/**
 * Saisons vues à garder après un changement, `added` comprises. Rien si le
 * titre passe en « Vu » (tout l'est) ou revient après un retrait. Un titre
 * « Vu » à qui l'on ajoute une saison garde les précédentes comme vues ; remis
 * à voir tel quel, il se revoit depuis le début. Un « Vu » importé de Plex ne
 * dit rien ici : ses lectures le disent.
 */
async function seenAfter(
  env: Env,
  userId: string,
  mediaType: MediaType,
  tmdbId: number,
  seasons: number[] | null,
  watched: boolean | undefined,
  added: number[],
): Promise<number[] | null> {
  if (mediaType === "movie" || watched === true) return null;
  const known = await env.DB.prepare(
    `SELECT seasons, seen_seasons, watched_at, watched_source FROM watchlist_items
     WHERE user_id = ? AND media_type = 'tv' AND tmdb_id = ? AND deleted_at IS NULL`,
  )
    .bind(userId, tmdbId)
    .first<{ seasons: string | null; seen_seasons: string | null; watched_at: number | null; watched_source: string | null }>();
  let before = seasonsOf(known?.seen_seasons ?? null) ?? [];
  if (known && known.watched_at !== null) {
    const last = known.watched_source === null ? (seasonsOf(known.seasons) ?? []) : [];
    before = watched === false && last.length > 0 && seasons?.some((season) => !last.includes(season)) ? last : [];
  }
  return [...new Set([...before, ...added])].sort((a, b) => a - b);
}

/**
 * Import de l'historique Plex (`seenimport.ts`) : le titre, vu sur Plex à
 * `viewedAt`, passe en « Vu » dans la watchlist de ce compte, comme s'il
 * l'avait marqué lui-même : il quitte sa demande (une demande que plus
 * personne n'attend disparaît). Une entrée déjà « Vu », ou retirée par la
 * personne, n'est pas touchée. Une entrée créée par l'import porte
 * `watched_source = 'plex'` ; un titre déjà dans la watchlist devient « Vu » sans
 * cette marque. `not_found` si TMDB ne connaît pas le titre.
 */
export async function importSeen(
  env: Env,
  fetcher: FetchLike,
  userId: string,
  mediaType: MediaType,
  tmdbId: number,
  viewedAt: number,
  now: number,
): Promise<boolean> {
  const body = await cachedTmdb(env, fetcher, `${mediaType}/${tmdbId}`, new URLSearchParams(), now);
  const tmdb = readTmdbTitle(body, mediaType);
  if (mediaType === "tv" && !(await wantedSeasonsSeen(env, userId, tmdbId, airedEpisodes(JSON.parse(body) as Record<string, unknown>)))) return false;
  const scopeBefore = mediaType === "tv" ? await seriesScope(env, tmdbId) : null;
  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, title, poster_path, year, added_at, updated_at, deleted_at, watched_at, watched_source)
       VALUES (?1, ?2, ?3, NULL, NULL, ?4, ?5, ?6, ?7, ?8, NULL, ?7, 'plex')
       ON CONFLICT (user_id, media_type, tmdb_id) DO UPDATE SET
         request_id = NULL,
         title = excluded.title, poster_path = excluded.poster_path, year = excluded.year,
         watched_at = excluded.watched_at, seen_seasons = NULL,
         updated_at = excluded.updated_at
       WHERE watchlist_items.deleted_at IS NULL AND watchlist_items.watched_at IS NULL`,
    ).bind(userId, mediaType, tmdbId, tmdb.title, tmdb.posterPath, tmdb.year, viewedAt, now),
    orphanRequestsDelete(env, mediaType, tmdbId),
  ]);
  if (mediaType === "tv") await researchIfScopeChanged(env, tmdbId, scopeBefore);
  return true;
}

/**
 * Vrai si la personne a vu ([isSeen]) chaque saison qu'elle veut encore voir : une saison 2 demandée n'est pas « vue »
 * parce que la saison 1, seule sur Plex, l'est. Vrai aussi sans saison voulue
 * (série absente de la watchlist, ou entrée sans saisons).
 */
async function wantedSeasonsSeen(env: Env, userId: string, tmdbId: number, aired: AiredEpisodes): Promise<boolean> {
  const entry = await env.DB.prepare(
    `SELECT seasons, seen_seasons FROM watchlist_items
     WHERE user_id = ? AND media_type = 'tv' AND tmdb_id = ? AND deleted_at IS NULL AND watched_at IS NULL`,
  )
    .bind(userId, tmdbId)
    .first<{ seasons: string | null; seen_seasons: string | null }>();
  const wanted = seasonsOf(entry?.seasons ?? null);
  if (wanted === null) return true;
  const marked = seasonsOf(entry?.seen_seasons ?? null) ?? [];
  const read = (await episodesSeen(env, userId, [tmdbId])).get(tmdbId);
  return wanted.every((season) => isSeen(season, marked, read, aired));
}

/** Crée la demande du titre s'il n'y en a pas (sinon rafraîchit son titre, son affiche et son année). */
function requestUpsert(env: Env, mediaType: MediaType, tmdbId: number, title: string, posterPath: string | null, year: number | null, now: number): D1PreparedStatement {
  return env.DB.prepare(
    `INSERT INTO requests (id, media_type, tmdb_id, title, poster_path, year, status, created_at, updated_at, waiting_since)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, 'requested', ?7, ?7, ?7)
     ON CONFLICT (media_type, tmdb_id) DO UPDATE SET
       title = excluded.title, poster_path = excluded.poster_path, year = excluded.year`,
  ).bind(crypto.randomUUID(), mediaType, tmdbId, title, posterPath, year, now);
}

/** Rattache l'entrée de ce compte à la demande de son titre. */
function itemAttach(env: Env, userId: string, mediaType: MediaType, tmdbId: number): D1PreparedStatement {
  return env.DB.prepare(
    `UPDATE watchlist_items SET request_id = (SELECT id FROM requests WHERE media_type = ?2 AND tmdb_id = ?3)
     WHERE user_id = ?1 AND media_type = ?2 AND tmdb_id = ?3`,
  ).bind(userId, mediaType, tmdbId);
}

/**
 * `PUT /v1/watchlist/{type}/{id}` `{seasons?, watched?, seen_seasons?}` :
 * ajoute le titre (ou change ses saisons, ou le marque « Vu », en entier ou
 * pour ces saisons seulement : la suite reste alors demandée). En mode Plex, l'entrée est
 * rattachée à sa demande, créée s'il n'y en a pas ; « Vu » la détache (et
 * supprime la demande que plus personne n'attend), « à voir » la rattache de
 * nouveau. Un film déjà sur Plex que personne n'a demandé est gardé de côté,
 * sans demande.
 */
async function put(
  request: Request,
  env: Env,
  fetcher: FetchLike,
  now: number,
  mediaType: MediaType,
  tmdbId: number,
): Promise<Response> {
  const claims = await authenticate(request, env, now);
  const body = await readJson(request);
  const chosen = parseSeasons(body, mediaType);
  const watched = parseWatched(body);
  const justSeen = parseSeen(body, mediaType);
  const tmdb = readTmdbTitle(await cachedTmdb(env, fetcher, `${mediaType}/${tmdbId}`, new URLSearchParams(), now), mediaType);
  if (chosen && chosen.some((season) => !tmdb.seasons.has(season))) throw new ApiError("invalid_request");
  const seasons = mediaType === "tv" ? (chosen ?? allSeasons(tmdb.seasons)) : null;
  const seen = await seenAfter(env, claims.userId, mediaType, tmdbId, seasons, watched, justSeen);

  if (!(await inPlexMode(env, claims.userId))) {
    await itemUpsert(env, claims.userId, mediaType, tmdbId, seasons, watched, seen, tmdb, now).run();
    // Associé entre la lecture du mode et l'écriture : une entrée « à voir »
    // serait restée sans demande, donc invisible. Elle rejoint les autres,
    // rattachées à leur demande ; un titre « Vu » reste tel quel.
    if (!(await inPlexMode(env, claims.userId))) {
      return json({ item: await oneItem(env, fetcher, now, claims.userId, false, mediaType, tmdbId) });
    }
    if (watched === true) return json({ item: await oneItem(env, fetcher, now, claims.userId, true, mediaType, tmdbId) });
    await env.DB.prepare("UPDATE watchlist_items SET watched_at = NULL WHERE user_id = ? AND media_type = ? AND tmdb_id = ?")
      .bind(claims.userId, mediaType, tmdbId)
      .run();
    await attachWatchlist(env, fetcher, claims.userId, now);
    return json({ item: await oneItem(env, fetcher, now, claims.userId, true, mediaType, tmdbId) });
  }

  if (mediaType === "movie" && watched !== true) {
    const aside = await env.DB.prepare(`SELECT ${keptAside("?1")} AS aside`).bind(tmdbId).first<{ aside: number }>();
    if (aside?.aside) {
      await env.DB.batch([
        itemUpsert(env, claims.userId, mediaType, tmdbId, seasons, watched, seen, tmdb, now),
        env.DB.prepare("UPDATE watchlist_items SET request_id = NULL WHERE user_id = ? AND media_type = 'movie' AND tmdb_id = ?").bind(
          claims.userId,
          tmdbId,
        ),
      ]);
      return json({ item: await oneItem(env, fetcher, now, claims.userId, true, mediaType, tmdbId) });
    }
  }

  const scopeBefore = mediaType === "tv" ? await seriesScope(env, tmdbId) : null;
  if (watched === true) {
    // Vu : le titre quitte la file (sa demande disparaît si personne d'autre ne l'attend).
    await env.DB.batch([
      itemUpsert(env, claims.userId, mediaType, tmdbId, seasons, true, null, tmdb, now),
      env.DB.prepare("UPDATE watchlist_items SET request_id = NULL WHERE user_id = ? AND media_type = ? AND tmdb_id = ?").bind(
        claims.userId,
        mediaType,
        tmdbId,
      ),
      orphanRequestsDelete(env, mediaType, tmdbId),
    ]);
    if (mediaType === "tv") await researchIfScopeChanged(env, tmdbId, scopeBefore);
    return json({ item: await oneItem(env, fetcher, now, claims.userId, true, mediaType, tmdbId) });
  }
  // Un seul lot, donc une transaction : la demande existe forcément quand
  // l'entrée la désigne, même si quelqu'un retire le titre au même moment.
  await env.DB.batch([
    requestUpsert(env, mediaType, tmdbId, tmdb.title, tmdb.posterPath, tmdb.year, now),
    itemUpsert(env, claims.userId, mediaType, tmdbId, seasons, false, seen, tmdb, now),
    itemAttach(env, claims.userId, mediaType, tmdbId),
  ]);

  if (mediaType === "tv") {
    await reopenIfMissing(env, tmdbId, seasons, tmdb.aired, now);
    await researchIfScopeChanged(env, tmdbId, scopeBefore);
  }

  return json({ item: await oneItem(env, fetcher, now, claims.userId, true, mediaType, tmdbId) });
}

async function oneItem(env: Env, fetcher: FetchLike, now: number, userId: string, plexMode: boolean, mediaType: MediaType, tmdbId: number): Promise<WatchlistItem> {
  const row = await env.DB.prepare(`${itemSelect(plexMode)} AND w.media_type = ? AND w.tmdb_id = ?`)
    .bind(userId, mediaType, tmdbId)
    .first<ItemRow>();
  if (!row) throw new ApiError("internal");
  const [detailed] = await withProgress(env, fetcher, userId, [row], now);
  return detailed ?? item(row);
}

/** Saisons cherchées pour une série (JSON ; `"null"` : la série entière) ; `null` sans demande. */
async function seriesScope(env: Env, tmdbId: number): Promise<string | null> {
  const request = await env.DB.prepare("SELECT id FROM requests WHERE media_type = 'tv' AND tmdb_id = ?")
    .bind(tmdbId)
    .first<{ id: string }>();
  return request ? JSON.stringify(await wantedSeasons(env, request.id)) : null;
}

/**
 * Les saisons voulues d'une série ont changé (quelqu'un en ajoute ou en
 * retire) : la release trouvée ne vaut plus, la recherche automatique reprend
 * au prochain passage, pour ce qui manque si la demande est « en cours ».
 * Sans effet sur une demande nouvelle, disponible ou refusée.
 */
async function researchIfScopeChanged(env: Env, tmdbId: number, before: string | null): Promise<void> {
  if (before === null || before === (await seriesScope(env, tmdbId))) return;
  await env.DB.prepare(`UPDATE requests SET ${RESET_CANDIDATE} WHERE media_type = 'tv' AND tmdb_id = ? AND status IN ('requested', 'in_progress')`)
    .bind(tmdbId)
    .run();
}

/**
 * Série déjà « disponible » dont la personne veut une saison pas encore sur
 * Plex (nouvelle saison, saison oubliée) : la demande revient dans la file de
 * l'administrateur, comme après une réouverture.
 */
async function reopenIfMissing(
  env: Env,
  tmdbId: number,
  seasons: number[] | null,
  aired: AiredEpisodes,
  now: number,
): Promise<void> {
  const request = await env.DB.prepare("SELECT status FROM requests WHERE media_type = 'tv' AND tmdb_id = ?")
    .bind(tmdbId)
    .first<{ status: RequestStatus }>();
  if (request?.status !== "available") return;
  if ((await missingSeasons(env, tmdbId, seasons, aired)).length === 0) return;
  await env.DB.prepare(
    `UPDATE requests SET status = 'requested', release_title = NULL, torrent_hash = NULL, updated_at = ?1,
       ${RESET_SEARCH}
     WHERE media_type = 'tv' AND tmdb_id = ?2 AND status = 'available'`,
  )
    .bind(now, tmdbId)
    .run();
}

/**
 * Demande que personne n'attend plus et que l'administrateur n'a pas encore
 * lancée : elle disparaît. Une demande refusée part aussi, pour qu'un nouvel
 * ajout la reformule.
 */
function orphanRequestsDelete(env: Env, mediaType?: MediaType, tmdbId?: number): D1PreparedStatement {
  const scope = mediaType === undefined ? "" : "AND media_type = ? AND tmdb_id = ?";
  const statement = env.DB.prepare(
    `DELETE FROM requests WHERE status IN ('requested', 'refused') ${scope}
     AND NOT EXISTS (SELECT 1 FROM watchlist_items w WHERE w.request_id = requests.id AND w.deleted_at IS NULL)`,
  );
  return mediaType === undefined ? statement : statement.bind(mediaType, tmdbId);
}

/** `DELETE /v1/watchlist/{type}/{id}` : retire le titre ; sans effet s'il n'y était pas. */
async function remove(request: Request, env: Env, now: number, mediaType: MediaType, tmdbId: number): Promise<Response> {
  const claims = await authenticate(request, env, now);
  const scopeBefore = mediaType === "tv" ? await seriesScope(env, tmdbId) : null;
  await env.DB.batch([
    env.DB.prepare(
      `UPDATE watchlist_items SET deleted_at = ?, updated_at = ?
       WHERE user_id = ? AND media_type = ? AND tmdb_id = ? AND deleted_at IS NULL`,
    ).bind(now, now, claims.userId, mediaType, tmdbId),
    orphanRequestsDelete(env, mediaType, tmdbId),
  ]);
  if (mediaType === "tv") await researchIfScopeChanged(env, tmdbId, scopeBefore);
  return noContent();
}

/** Entrées vivantes, au plus, transformées en demandes par une association. */
const MAX_ATTACHED = MAX_ITEMS;
/** Entrées rattachées par lot : une association interrompue reprend où elle s'est arrêtée. */
const ATTACH_BATCH = 40;

/** Saisons cherchées de chaque série, avant un changement. */
async function scopesOf(env: Env, tmdbIds: number[]): Promise<Map<number, string | null>> {
  const scopes = new Map<number, string | null>();
  for (const tmdbId of tmdbIds) scopes.set(tmdbId, await seriesScope(env, tmdbId));
  return scopes;
}

/**
 * Association d'un compte (mode Plex) : toute sa watchlist « à voir » devient
 * des demandes, rattachées aux demandes existantes du même titre ; les titres
 * marqués « Vu » et les films déjà sur Plex que personne n'a demandés restent
 * à part, sans demande. Renvoie le nombre
 * d'entrées rattachées. Sans effet sur les entrées déjà rattachées : on peut
 * la relancer après une interruption.
 */
export async function attachWatchlist(env: Env, fetcher: FetchLike, userId: string, now: number): Promise<number> {
  const { results: rows } = await env.DB.prepare(
    `SELECT media_type, tmdb_id, title, poster_path, year, seasons FROM watchlist_items
     WHERE user_id = ? AND deleted_at IS NULL AND request_id IS NULL AND title IS NOT NULL AND watched_at IS NULL
       AND NOT (media_type = 'movie' AND ${keptAside("watchlist_items.tmdb_id")})
     ORDER BY added_at LIMIT ${MAX_ATTACHED}`,
  )
    .bind(userId)
    .all<{
      media_type: MediaType;
      tmdb_id: number;
      title: string;
      poster_path: string | null;
      year: number | null;
      seasons: string | null;
    }>();
  if (rows.length === 0) return 0;
  const series = rows.filter((row) => row.media_type === "tv");
  const scopes = await scopesOf(env, series.map((row) => row.tmdb_id));
  for (let start = 0; start < rows.length; start += ATTACH_BATCH) {
    await env.DB.batch(
      rows.slice(start, start + ATTACH_BATCH).flatMap((row) => [
        requestUpsert(env, row.media_type, row.tmdb_id, row.title, row.poster_path, row.year, now),
        itemAttach(env, userId, row.media_type, row.tmdb_id),
      ]),
    );
  }
  // Comme un ajout en mode Plex : une série « disponible » dont il manque une
  // saison voulue revient dans la file, et la recherche reprend si les saisons
  // cherchées ont changé.
  for (const row of series) {
    const before = scopes.get(row.tmdb_id) ?? null;
    if (before === null) continue;
    const request = await env.DB.prepare("SELECT status FROM requests WHERE media_type = 'tv' AND tmdb_id = ?")
      .bind(row.tmdb_id)
      .first<{ status: RequestStatus }>();
    // La fiche TMDB (en cache) ne sert que pour une série déjà disponible.
    const aired = request?.status === "available" ? await airedEpisodesOf(env, fetcher, row.tmdb_id, now) : null;
    if (aired) await reopenIfMissing(env, row.tmdb_id, seasonsOf(row.seasons), aired, now);
    await researchIfScopeChanged(env, row.tmdb_id, before);
  }
  return rows.length;
}

/**
 * Dissociation d'un compte : sa watchlist redevient personnelle. Ses demandes
 * que plus personne n'attend (et pas encore lancées) disparaissent ; les
 * séries dont les saisons cherchées changent sont recherchées de nouveau.
 */
export async function detachWatchlist(env: Env, userId: string, now: number): Promise<void> {
  const { results: series } = await env.DB.prepare(
    "SELECT tmdb_id FROM watchlist_items WHERE user_id = ? AND request_id IS NOT NULL AND media_type = 'tv' AND deleted_at IS NULL",
  )
    .bind(userId)
    .all<{ tmdb_id: number }>();
  const scopes = await scopesOf(env, series.map((row) => row.tmdb_id));
  await env.DB.batch([
    env.DB.prepare("UPDATE watchlist_items SET request_id = NULL, updated_at = ? WHERE user_id = ? AND request_id IS NOT NULL").bind(
      now,
      userId,
    ),
    orphanRequestsDelete(env),
  ]);
  for (const [tmdbId, before] of scopes) await researchIfScopeChanged(env, tmdbId, before);
}

/** Après la suppression d'un compte : ses demandes que plus personne n'attend. */
export async function deleteOrphanRequests(env: Env): Promise<void> {
  await orphanRequestsDelete(env).run();
}

/** Routes `/v1/watchlist…` ; `undefined` si la méthode ou le chemin n'existe pas. */
export function watchlistHandler(
  method: string,
  pathname: string,
): ((request: Request, env: Env, fetcher: FetchLike, now: number) => Promise<Response>) | undefined {
  if (pathname === WATCHLIST_PATH) {
    return method === "GET" ? list : undefined;
  }
  const target = parseItemPath(pathname);
  if (!target) return undefined;
  if (method === "PUT") {
    return (request, env, fetcher, now) => put(request, env, fetcher, now, target.mediaType, target.tmdbId);
  }
  if (method === "DELETE") {
    return (request, env, _fetcher, now) => remove(request, env, now, target.mediaType, target.tmdbId);
  }
  return undefined;
}
