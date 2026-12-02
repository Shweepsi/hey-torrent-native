/**
 * Découverte personnalisée :
 *
 * - `GET /v1/library` : identifiants TMDB des titres présents sur Plex, pour le
 *   badge « Sur Plex » (le cœur marque lui-même les titres qu'il affiche) ;
 * - `GET /v1/library/recent` : derniers titres ajoutés à Plex ;
 * - `GET /v1/discover/for-you` : titres choisis par Claude (`history.ts`) ou,
 *   à défaut, recommandés par TMDB à partir des derniers ajouts de la
 *   watchlist du compte et de ses derniers titres vus (Plex ou « Vu »).
 *
 * Rien de Plex pour un compte libre (pas en mode Plex) : bibliothèque et
 * « Arrivé récemment » vides, pas de lien vers Plex.
 *
 * Les deux listes ont la forme d'une page TMDB (`{"results": [...]}`, chaque
 * titre avec son `media_type`) : le cœur les décode comme les autres. Tout
 * vient des fiches TMDB déjà relayées (mêmes clés de cache) ; une fiche
 * illisible ou en échec est ignorée, jamais fatale pour la liste.
 */
import { adminIds, inPlexMode } from "./accounts";
import { loadSettings } from "./adminsettings";
import type { FetchLike } from "./apple";
import type { Env } from "./env";
import { ApiError, json } from "./http";
import { machineIdentifier, plexAppLink, plexWebLink } from "./plex";
import { authenticateCatalog } from "./sessions";
import { cachedTmdb, readCache, writeCache } from "./tmdb";
import type { MediaType } from "./watchlist";

export const LIBRARY_PATH = "/v1/library";
export const RECENT_PATH = "/v1/library/recent";
export const FOR_YOU_PATH = "/v1/discover/for-you";
export const PLEX_LINK_PATH = "/v1/library/link";

/** Titres rendus au plus par « Arrivé récemment ». */
export const MAX_RECENT = 20;
/** Derniers ajouts de la watchlist, et derniers titres vus, qui servent de graines à « Pour toi ». */
export const MAX_SEEDS = 5;
/** Titres rendus au plus par « Pour toi ». */
export const MAX_FOR_YOU = 30;
/** En dessous, un titre est trop confidentiel pour être recommandé. */
export const MIN_VOTES = 50;
/** « Arrivé récemment » est recalculé au plus une fois par heure. */
const RECENT_TTL = 3600;
const RECENT_CACHE_KEY = "library/recent";

/** Un titre au format des listes TMDB, avec son type. */
export type Title = Record<string, unknown> & { id: number; media_type: MediaType };

function parse(body: string): Record<string, unknown> | null {
  try {
    const value: unknown = JSON.parse(body);
    return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

/** Un titre désigné par son type et son identifiant TMDB. */
export interface TitleRef {
  media_type: MediaType;
  tmdb_id: number;
}

export const refKey = (ref: TitleRef): string => `${ref.media_type}:${ref.tmdb_id}`;

/**
 * Goûts d'un compte. `seen` : ses titres vus (historique Plex et titres marqués
 * « Vu »), du plus récent au plus ancien, sans doublon ; `wanted` : sa
 * watchlist à voir, du dernier ajout au premier.
 */
export async function tasteOf(env: Env, userId: string): Promise<{ seen: TitleRef[]; wanted: TitleRef[] }> {
  const [{ results: seen }, { results: wanted }] = await Promise.all([
    env.DB.prepare(
      `SELECT media_type, tmdb_id FROM (
         SELECT media_type, tmdb_id, viewed_at AS at FROM plex_history WHERE user_id = ?1
         UNION ALL
         SELECT media_type, tmdb_id, watched_at FROM watchlist_items
         WHERE user_id = ?1 AND deleted_at IS NULL AND watched_at IS NOT NULL)
       ORDER BY at DESC, tmdb_id DESC`,
    )
      .bind(userId)
      .all<TitleRef>(),
    env.DB.prepare(
      `SELECT media_type, tmdb_id FROM watchlist_items WHERE user_id = ? AND deleted_at IS NULL AND watched_at IS NULL
       ORDER BY added_at DESC, tmdb_id DESC`,
    )
      .bind(userId)
      .all<TitleRef>(),
  ]);
  // Un titre vu sur Plex et marqué « Vu » ne compte qu'une fois, à sa place la plus récente.
  return { seen: [...new Map(seen.map((ref) => [refKey(ref), ref])).values()], wanted };
}

/** Fiche TMDB d'un titre, `null` si elle est introuvable, en échec ou illisible. */
export async function tmdbDetail(env: Env, fetcher: FetchLike, mediaType: MediaType, tmdbId: number, now: number): Promise<Record<string, unknown> | null> {
  try {
    return parse(await cachedTmdb(env, fetcher, `${mediaType}/${tmdbId}`, new URLSearchParams(), now));
  } catch {
    return null;
  }
}

function hasPoster(title: Record<string, unknown>): boolean {
  return typeof title.poster_path === "string" && title.poster_path.length > 1;
}

/** Une fiche ramenée aux champs d'une entrée de liste TMDB. */
function summaryOf(root: Record<string, unknown>, mediaType: MediaType, tmdbId: number): Title {
  const genres = Array.isArray(root.genres) ? (root.genres as unknown[]) : [];
  return {
    id: tmdbId,
    media_type: mediaType,
    title: root.title,
    name: root.name,
    release_date: root.release_date,
    first_air_date: root.first_air_date,
    overview: root.overview,
    poster_path: root.poster_path,
    backdrop_path: root.backdrop_path,
    vote_average: root.vote_average,
    vote_count: root.vote_count,
    original_language: root.original_language,
    genre_ids: genres.flatMap((genre) => {
      const id = (genre as { id?: unknown } | null)?.id;
      return typeof id === "number" && Number.isInteger(id) ? [id] : [];
    }),
  };
}

/** Compte connecté en mode Plex (`authenticateCatalog` d'abord). */
async function plexModeCaller(request: Request, env: Env, now: number): Promise<boolean> {
  const claims = await authenticateCatalog(request, env, now);
  return inPlexMode(env, claims.userId);
}

/** `GET /v1/library` : `{"movie": [id…], "tv": [id…]}`, identifiants croissants ; vide pour un compte libre. */
export async function library(request: Request, env: Env, now: number): Promise<Response> {
  if (!(await plexModeCaller(request, env, now))) return json({ movie: [], tv: [] });
  const { results } = await env.DB.prepare("SELECT media_type, tmdb_id FROM library ORDER BY tmdb_id").all<{
    media_type: MediaType;
    tmdb_id: number;
  }>();
  const ids: Record<MediaType, number[]> = { movie: [], tv: [] };
  for (const row of results) ids[row.media_type]?.push(row.tmdb_id);
  return json(ids);
}

/**
 * `GET /v1/library/link?media_type=movie&id=603` : `{url, app_url}`, les liens
 * qui ouvrent ce titre dans Plex (web, et app Plex pour Android) ; `not_found` s'il n'est pas sur Plex ou si l'identifiant
 * du serveur ne se lit pas. Sans identifiant gardé (lecture de la bibliothèque
 * pas encore passée), il est lu tout de suite chez Plex, puis gardé.
 */
export async function plexLink(request: Request, env: Env, fetcher: FetchLike, now: number): Promise<Response> {
  if (!(await plexModeCaller(request, env, now))) throw new ApiError("not_found");
  const params = new URL(request.url).searchParams;
  const mediaType = params.get("media_type");
  const id = Number(params.get("id"));
  if ((mediaType !== "movie" && mediaType !== "tv") || !Number.isInteger(id) || id <= 0) throw new ApiError("invalid_request");
  const row = await env.DB.prepare(
    `SELECT l.rating_key, a.plex_machine_id FROM library l, automation a
     WHERE l.media_type = ? AND l.tmdb_id = ? AND a.id = 1`,
  )
    .bind(mediaType, id)
    .first<{ rating_key: string | null; plex_machine_id: string | null }>();
  if (!row?.rating_key) throw new ApiError("not_found");
  const machineId = row.plex_machine_id ?? (await readMachineId(env, fetcher));
  if (!machineId) throw new ApiError("not_found");
  return json({ url: plexWebLink(machineId, row.rating_key), app_url: plexAppLink(machineId, row.rating_key, mediaType) });
}

/** Identifiant du serveur lu chez Plex avec la connexion de l'administrateur, gardé pour la suite. */
async function readMachineId(env: Env, fetcher: FetchLike): Promise<string | null> {
  const [adminId] = await adminIds(env);
  const settings = adminId ? await loadSettings(env, adminId) : null;
  if (!settings?.plex) return null;
  const machineId = await machineIdentifier(fetcher, settings.plex);
  if (machineId) await env.DB.prepare("UPDATE automation SET plex_machine_id = ? WHERE id = 1").bind(machineId).run();
  return machineId;
}

/**
 * `GET /v1/library/recent` : derniers titres ajoutés à Plex, du plus récent au
 * plus ancien. La liste est la même pour tout le monde : gardée une heure.
 */
export async function recentlyAdded(request: Request, env: Env, fetcher: FetchLike, now: number): Promise<Response> {
  if (!(await plexModeCaller(request, env, now))) return json({ results: [] });
  const cached = await readCache(env, RECENT_CACHE_KEY, now);
  const known = cached === null ? null : parse(cached);
  if (known) return json(known);

  const { results: rows } = await env.DB.prepare(
    `SELECT media_type, tmdb_id FROM library WHERE added_at IS NOT NULL
     ORDER BY added_at DESC, tmdb_id DESC LIMIT ?`,
  )
    .bind(MAX_RECENT)
    .all<{ media_type: MediaType; tmdb_id: number }>();
  const details = await Promise.all(rows.map((row) => tmdbDetail(env, fetcher, row.media_type, row.tmdb_id, now)));
  const results: Title[] = [];
  rows.forEach((row, index) => {
    const root = details[index];
    if (root && hasPoster(root)) results.push(summaryOf(root, row.media_type, row.tmdb_id));
  });
  const page = { results };
  // Une liste incomplète (TMDB en échec) n'est pas gardée : elle se complétera.
  if (rows.length > 0 && results.length === rows.length) {
    await writeCache(env, RECENT_CACHE_KEY, JSON.stringify(page), RECENT_TTL, now);
  }
  return json(page);
}

/**
 * Recommandations TMDB d'une fiche (`recommendations.results`), dans l'ordre
 * de TMDB. Une entrée sans identifiant, sans affiche ou trop confidentielle est
 * écartée. `mediaType` complète une entrée sans `media_type`.
 */
export function recommendationsOf(root: Record<string, unknown>, mediaType: MediaType): Title[] {
  const list = (root.recommendations as { results?: unknown } | null | undefined)?.results;
  if (!Array.isArray(list)) return [];
  const titles: Title[] = [];
  for (const entry of list as unknown[]) {
    if (typeof entry !== "object" || entry === null) continue;
    const title = entry as Record<string, unknown>;
    const id = title.id;
    const kind = title.media_type === "movie" || title.media_type === "tv" ? title.media_type : mediaType;
    const votes = typeof title.vote_count === "number" ? title.vote_count : 0;
    if (typeof id !== "number" || !Number.isInteger(id) || id < 1 || !hasPoster(title) || votes < MIN_VOTES) continue;
    titles.push({ ...title, id, media_type: kind });
  }
  return titles;
}

/**
 * Classe les recommandations de plusieurs graines. Chaque graine donne à ses
 * recommandations un score qui décroît avec le rang (1, 1/2, 1/3…) ; un titre
 * recommandé par plusieurs graines additionne ses scores et passe devant. À
 * score égal, l'ordre de première apparition est gardé.
 */
export function rankRecommendations(lists: Title[][], excluded: Set<string>, limit: number): Title[] {
  const scores = new Map<string, { title: Title; score: number; order: number }>();
  let order = 0;
  for (const list of lists) {
    list.forEach((title, rank) => {
      const key = `${title.media_type}:${title.id}`;
      if (excluded.has(key)) return;
      const entry = scores.get(key);
      if (entry) entry.score += 1 / (rank + 1);
      else scores.set(key, { title, score: 1 / (rank + 1), order: order++ });
    });
  }
  return [...scores.values()]
    .sort((a, b) => b.score - a.score || a.order - b.order)
    .slice(0, limit)
    .map((entry) => entry.title);
}

/** Mêle deux listes en alternant leurs éléments, la première d'abord. */
function interleave<T>(first: T[], second: T[]): T[] {
  const mixed: T[] = [];
  for (let index = 0; index < Math.max(first.length, second.length); index += 1) {
    const a = first[index];
    const b = second[index];
    if (a !== undefined) mixed.push(a);
    if (b !== undefined) mixed.push(b);
  }
  return mixed;
}

/** Choix de Claude gardés pour ce compte, s'il a donné son accord ; sinon `[]`. */
async function assistantPicks(env: Env, userId: string): Promise<Title[]> {
  const row = await env.DB.prepare(
    `SELECT p.titles FROM picks p JOIN users u ON u.id = p.user_id
     WHERE p.user_id = ? AND u.ai_consent_at IS NOT NULL`,
  )
    .bind(userId)
    .first<{ titles: string }>();
  if (!row) return [];
  try {
    const titles: unknown = JSON.parse(row.titles);
    return Array.isArray(titles)
      ? titles.filter(
          (t): t is Title =>
            typeof t === "object" && t !== null && Number.isInteger((t as Title).id) && ((t as Title).media_type === "movie" || (t as Title).media_type === "tv"),
        )
      : [];
  } catch {
    return [];
  }
}

/**
 * `GET /v1/discover/for-you` : `{source, results}` pour le compte. Jamais un
 * titre déjà dans sa watchlist, marqué « Vu » ni vu sur Plex (compte relié).
 *
 * - `source: "assistant"` : les titres choisis par Claude (accord donné, choix
 *   gardés), dans son ordre ;
 * - `source: "tmdb"` : sinon, les recommandations de TMDB à partir de ses
 *   derniers ajouts à la watchlist et de ses derniers titres vus. Rien à
 *   proposer, ou TMDB en échec pour toutes les graines : liste vide.
 */
export async function forYou(request: Request, env: Env, fetcher: FetchLike, now: number): Promise<Response> {
  const claims = await authenticateCatalog(request, env, now);
  const { seen, wanted: items } = await tasteOf(env, claims.userId);
  const excluded = new Set([...items, ...seen].map(refKey));
  const picks = (await assistantPicks(env, claims.userId)).filter((title) => !excluded.has(`${title.media_type}:${title.id}`));
  if (picks.length > 0) return json({ source: "assistant", results: picks });

  const seeds = interleave(items.slice(0, MAX_SEEDS), seen.slice(0, MAX_SEEDS));
  const details = await Promise.all(seeds.map((seed) => tmdbDetail(env, fetcher, seed.media_type, seed.tmdb_id, now)));
  const lists = details.map((root, index) => {
    const seed = seeds[index];
    return root && seed ? recommendationsOf(root, seed.media_type) : [];
  });
  return json({ source: "tmdb", results: rankRecommendations(lists, excluded, MAX_FOR_YOU) });
}
