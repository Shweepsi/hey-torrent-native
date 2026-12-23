/**
 * Saisons d'une série déjà sur Plex : une demande de série ne passe
 * « disponible » que quand chaque saison voulue y est en entier (épisodes déjà
 * diffusés), et se rouvre quand quelqu'un veut une saison qui n'y est pas.
 *
 * Ce qui est arrivé vient des arrivées notées par les webhooks (`notified`) ;
 * ce qui a été diffusé, de la fiche TMDB de la série. Les saisons spéciales
 * (saison 0) ne comptent que si quelqu'un les a choisies.
 */
import type { FetchLike } from "./apple";
import type { Env } from "./env";
import { releaseSeasons } from "./releaseseasons";
import { cachedTmdb } from "./tmdb";

/** Épisodes déjà diffusés de chaque saison, d'après la fiche TMDB de la série. */
export type AiredEpisodes = Map<number, number>;

function nonNegative(value: unknown): number | undefined {
  return typeof value === "number" && Number.isInteger(value) && value >= 0 ? value : undefined;
}

/** Épisodes prévus de chaque saison, d'après la fiche TMDB ; saisons illisibles ignorées. */
function plannedEpisodes(root: Record<string, unknown>): Map<number, number> {
  const planned = new Map<number, number>();
  if (!Array.isArray(root.seasons)) return planned;
  for (const entry of root.seasons as unknown[]) {
    const season = entry as { season_number?: unknown; episode_count?: unknown } | null;
    const number = nonNegative(season?.season_number);
    const count = nonNegative(season?.episode_count);
    if (number !== undefined && count !== undefined) planned.set(number, count);
  }
  return planned;
}

/** Épisodes déjà diffusés de chaque saison (`tv/{id}`). */
export function airedEpisodes(root: Record<string, unknown>): AiredEpisodes {
  const last = root.last_episode_to_air as { season_number?: unknown; episode_number?: unknown } | null | undefined;
  const lastSeason = nonNegative(last?.season_number);
  const lastEpisode = nonNegative(last?.episode_number);
  const aired: AiredEpisodes = new Map();
  for (const [number, count] of plannedEpisodes(root)) {
    // Sans dernier épisode diffusé connu : le nombre d'épisodes de la fiche.
    if (lastSeason === undefined || lastEpisode === undefined || number === 0) aired.set(number, count);
    else if (number < lastSeason) aired.set(number, count);
    else if (number === lastSeason) aired.set(number, Math.min(count, lastEpisode));
    else aired.set(number, 0);
  }
  return aired;
}

/** Fiche TMDB de la série, lue dans le cache du Worker ; `null` si TMDB ne répond pas. */
async function showOf(env: Env, fetcher: FetchLike, tmdbId: number, now: number): Promise<Record<string, unknown> | null> {
  try {
    const root: unknown = JSON.parse(await cachedTmdb(env, fetcher, `tv/${tmdbId}`, new URLSearchParams(), now));
    return typeof root === "object" && root !== null ? (root as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

/** Épisodes déjà diffusés de la série ; `null` si TMDB ne répond pas. */
export async function airedEpisodesOf(env: Env, fetcher: FetchLike, tmdbId: number, now: number): Promise<AiredEpisodes | null> {
  const show = await showOf(env, fetcher, tmdbId, now);
  return show ? airedEpisodes(show) : null;
}

/**
 * Épisodes diffusés d'une saison dont la diffusion continue ; `null` : saison
 * finie ; `undefined` : TMDB ne répond pas ou ne connaît pas la saison.
 */
export async function airedSoFar(env: Env, fetcher: FetchLike, tmdbId: number, season: number, now: number): Promise<number | null | undefined> {
  const show = await showOf(env, fetcher, tmdbId, now);
  const aired = show ? airedEpisodes(show).get(season) : undefined;
  if (!show || aired === undefined) return undefined;
  return aired < (plannedEpisodes(show).get(season) ?? 0) ? aired : null;
}

/** Ce que les webhooks ont vu arriver d'une série. */
interface Arrived {
  /** Saisons annoncées en entier ; avant la fin de leur diffusion, le nombre d'épisodes alors diffusés. */
  seasons: Map<number, number | null>;
  /** Épisodes vus, par saison. */
  episodes: Map<number, Set<number>>;
}

/** `tv:<id>` seul (ancienne annonce de la série, sans saison) ne dit rien des saisons : ignoré. */
const EVENT = /^tv:[0-9]+:s([0-9]+)(?:e([0-9]+))?$/;

async function arrivedOf(env: Env, tmdbId: number): Promise<Arrived> {
  const { results } = await env.DB.prepare("SELECT event_key, episodes FROM notified WHERE media_type = 'tv' AND tmdb_id = ?")
    .bind(tmdbId)
    .all<{ event_key: string; episodes: number | null }>();
  const arrived: Arrived = { seasons: new Map(), episodes: new Map() };
  for (const { event_key: key, episodes: soFar } of results) {
    const match = EVENT.exec(key);
    if (!match) continue;
    const season = Number(match[1]);
    if (match[2] === undefined) {
      arrived.seasons.set(season, soFar);
      continue;
    }
    const episodes = arrived.episodes.get(season) ?? new Set<number>();
    episodes.add(Number(match[2]));
    arrived.episodes.set(season, episodes);
  }
  return arrived;
}

/**
 * Saisons voulues qui ne sont pas encore en entier sur Plex. `wanted` :
 * `null` pour toute la série (chaque saison déjà commencée, spéciaux exclus).
 * Une saison choisie mais pas encore diffusée manque.
 */
export async function missingSeasons(
  env: Env,
  tmdbId: number,
  wanted: number[] | null,
  aired: AiredEpisodes,
): Promise<number[]> {
  const arrived = await arrivedOf(env, tmdbId);
  const seasons =
    wanted ??
    [...aired.entries()].filter(([season, count]) => season > 0 && count > 0).map(([season]) => season);
  return seasons.filter((season) => {
    const soFar = arrived.seasons.get(season);
    if (soFar === null) return false;
    // Saison annoncée pendant sa diffusion : ses premiers épisodes, plus ceux arrivés depuis.
    const later = [...(arrived.episodes.get(season) ?? [])].filter((episode) => episode > (soFar ?? 0));
    const count = aired.get(season) ?? 0;
    return count === 0 || (soFar ?? 0) + later.length < count;
  });
}

/** Saisons voulues par les suiveurs vivants d'une demande ; `null` : toute la série. */
export async function wantedSeasons(env: Env, requestId: string): Promise<number[] | null> {
  const { results } = await env.DB.prepare(
    "SELECT seasons FROM watchlist_items WHERE request_id = ? AND deleted_at IS NULL",
  )
    .bind(requestId)
    .all<{ seasons: string | null }>();
  if (results.length === 0) return null;
  const union = new Set<number>();
  for (const { seasons } of results) {
    if (seasons === null) return null;
    let value: unknown;
    try {
      value = JSON.parse(seasons);
    } catch {
      return null;
    }
    if (!Array.isArray(value)) return null;
    for (const season of value) if (typeof season === "number" && Number.isInteger(season)) union.add(season);
  }
  return [...union].sort((a, b) => a - b);
}

/**
 * Séries « disponibles » dont une saison voulue a fini sa diffusion après avoir
 * été annoncée sur Plex, et dont des épisodes manquent : le reste est à chercher.
 */
export async function unfinishedSeries(env: Env, fetcher: FetchLike, now: number): Promise<{ id: string; tmdb_id: number }[]> {
  const { results } = await env.DB.prepare(
    `SELECT DISTINCT r.id, r.tmdb_id, n.season FROM requests r JOIN notified n ON n.media_type = 'tv' AND n.tmdb_id = r.tmdb_id
     WHERE r.media_type = 'tv' AND r.status = 'available' AND n.episodes IS NOT NULL`,
  ).all<{ id: string; tmdb_id: number; season: number }>();
  const unfinished = new Map<string, { id: string; tmdb_id: number }>();
  for (const { id, tmdb_id, season } of results) {
    if ((await airedSoFar(env, fetcher, tmdb_id, season, now)) !== null) continue;
    const wanted = await wantedSeasons(env, id);
    const aired = await airedEpisodesOf(env, fetcher, tmdb_id, now);
    if (!aired || (wanted && !wanted.includes(season))) continue;
    if ((await missingSeasons(env, tmdb_id, [season], aired)).length > 0) unfinished.set(id, { id, tmdb_id });
  }
  return [...unfinished.values()];
}

/** Colonnes d'une demande qui disent ce qui est parti dans qBittorrent. */
export interface SentColumns {
  status: string;
  release_title: string | null;
  sent_seasons: string | null;
}

/**
 * Saisons déjà parties, parmi `wanted`. Un envoi du Worker les a notées
 * (`sent_seasons`) ; sinon (envoi d'avant cette note), le nom de la release les
 * dit, et un nom qui ne dit rien vaut pour toute la demande.
 */
export function sentSeasons(request: SentColumns, wanted: number[]): Set<number> {
  if (request.status !== "in_progress") return new Set();
  if (request.sent_seasons !== null) {
    try {
      const value: unknown = JSON.parse(request.sent_seasons);
      return new Set(Array.isArray(value) ? value.filter((v): v is number => typeof v === "number" && Number.isInteger(v)) : []);
    } catch {
      return new Set();
    }
  }
  return new Set(request.release_title === null ? [] : (releaseSeasons(request.release_title) ?? wanted));
}

/** Séries, parmi `tmdbIds`, dont au moins un épisode est arrivé : les seules demandes en attente à détailler. */
export async function arrivedShows(env: Env, tmdbIds: number[]): Promise<Set<number>> {
  if (tmdbIds.length === 0) return new Set();
  const { results } = await env.DB.prepare(
    "SELECT DISTINCT tmdb_id FROM notified WHERE media_type = 'tv' AND tmdb_id IN (SELECT value FROM json_each(?))",
  )
    .bind(JSON.stringify(tmdbIds))
    .all<{ tmdb_id: number }>();
  return new Set(results.map((r) => r.tmdb_id));
}

/** Où en est chaque saison voulue d'une série demandée ou « en cours ». */
export interface SeasonProgress {
  /** En entier sur Plex (épisodes déjà diffusés). */
  on_plex: number[];
  /** Parties dans qBittorrent, pas encore sur Plex. */
  downloading: number[];
  /** Sorties en entier, pas encore envoyées. */
  waiting: number[];
  /** Pas envoyées : la diffusion n'est pas finie. */
  airing: number[];
  /** Pas envoyées : aucun épisode diffusé. */
  announced: number[];
}

/**
 * État de chaque saison de `wanted` ; `null` si TMDB ne répond pas (l'app
 * montre alors l'état de la demande, sans détail).
 */
export async function seasonProgress(
  env: Env,
  fetcher: FetchLike,
  tmdbId: number,
  request: SentColumns,
  wanted: number[],
  now: number,
): Promise<SeasonProgress | null> {
  const show = await showOf(env, fetcher, tmdbId, now);
  if (!show) return null;
  const aired = airedEpisodes(show);
  const planned = plannedEpisodes(show);
  const missing = new Set(await missingSeasons(env, tmdbId, wanted, aired));
  const sent = sentSeasons(request, wanted);
  const progress: SeasonProgress = { on_plex: [], downloading: [], waiting: [], airing: [], announced: [] };
  for (const season of wanted) {
    const count = aired.get(season);
    if (!missing.has(season)) progress.on_plex.push(season);
    else if (sent.has(season)) progress.downloading.push(season);
    else if (count === 0) progress.announced.push(season);
    else if (count !== undefined && count < (planned.get(season) ?? 0)) progress.airing.push(season);
    else progress.waiting.push(season);
  }
  return progress;
}
