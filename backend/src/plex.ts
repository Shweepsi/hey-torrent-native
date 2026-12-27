/**
 * Connexion directe à Plex Media Server (adresse HTTPS + jeton de
 * l'administrateur), en plus des webhooks : le Worker lit la bibliothèque
 * toutes les 6 h (puis l'historique des invités reliés, `history.ts`), note ce qui s'y trouve (`library`, les titres retirés de
 * Plex en sortent) et passe « disponible »
 * les demandes déjà servies, par le même chemin qu'une arrivée de webhook
 * (`processArrival` : dédoublonnage, saisons complètes, push). Une série
 * compte par saisons complètes ; les épisodes isolés restent aux webhooks.
 *
 * Ni l'adresse ni le jeton ne sont journalisés.
 */
import type { FetchLike } from "./apple";
import type { PlexConnection } from "./adminsettings";
import { processArrival, type ArrivalOutcome } from "./availability";
import type { Env } from "./env";
import { ApiError } from "./http";
import type { PushSender } from "./push";
import { airedEpisodesOf, unfinishedSeries } from "./seasons";
import { plexTmdbId } from "./webhooks";
import type { MediaType } from "./watchlist";

const TIMEOUT_MS = 15_000;
/** Épisodes lus au plus par série demandée. */
const MAX_EPISODES = 2_000;

export type PlexStatus = "ok" | "unreachable" | "auth_failed" | "invalid_response";

class PlexError extends Error {
  constructor(readonly status: Exclude<PlexStatus, "ok">) {
    super(status);
  }
}

function base(connection: PlexConnection): URL {
  let url: URL;
  try {
    url = new URL(connection.url.trim());
  } catch {
    throw new PlexError("unreachable");
  }
  if (url.protocol !== "https:") throw new PlexError("unreachable");
  return url;
}

/** `GET` d'un chemin de l'API Plex, en JSON ; rend `MediaContainer`. */
async function get(fetcher: FetchLike, connection: PlexConnection, path: string, query: Record<string, string> = {}) {
  const url = base(connection);
  url.pathname = `${url.pathname.replace(/\/+$/, "")}${path}`;
  for (const [key, value] of Object.entries(query)) url.searchParams.set(key, value);
  let response: Response;
  try {
    response = await fetcher(url.toString(), {
      headers: { accept: "application/json", "x-plex-token": connection.token.trim() },
      // Jamais de redirection, comme dans le cœur : le jeton ne part pas ailleurs.
      redirect: "manual",
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch {
    throw new PlexError("unreachable");
  }
  if (response.status === 401 || response.status === 403) throw new PlexError("auth_failed");
  if (!response.ok) throw new PlexError("unreachable");
  let body: unknown;
  try {
    body = await response.json();
  } catch {
    throw new PlexError("invalid_response");
  }
  const container = (body as { MediaContainer?: unknown } | null)?.MediaContainer;
  if (typeof container !== "object" || container === null) throw new PlexError("invalid_response");
  return container as Record<string, unknown>;
}

const list = (container: Record<string, unknown>, key: string): Record<string, unknown>[] =>
  Array.isArray(container[key])
    ? (container[key] as unknown[]).filter((v): v is Record<string, unknown> => typeof v === "object" && v !== null)
    : [];

interface Section {
  key: string;
  mediaType: MediaType;
}

async function sections(fetcher: FetchLike, connection: PlexConnection): Promise<Section[]> {
  const container = await get(fetcher, connection, "/library/sections");
  return list(container, "Directory").flatMap((dir): Section[] => {
    const key = typeof dir.key === "string" || typeof dir.key === "number" ? String(dir.key) : "";
    if (!/^[0-9]+$/.test(key)) return [];
    if (dir.type === "movie") return [{ key, mediaType: "movie" }];
    if (dir.type === "show") return [{ key, mediaType: "tv" }];
    return [];
  });
}

export interface PlexAccount {
  id: number;
  name: string;
}

/**
 * Comptes connus du serveur (`/accounts`) : le propriétaire et les personnes
 * avec qui il partage. Le compte 0 (sans nom, interne à Plex) est écarté.
 */
export async function plexAccounts(connection: PlexConnection, fetcher: FetchLike): Promise<PlexAccount[]> {
  let container: Record<string, unknown>;
  try {
    container = await get(fetcher, connection, "/accounts");
  } catch (error) {
    if (error instanceof PlexError && error.status === "auth_failed") throw new ApiError("plex_auth_failed");
    throw new ApiError("plex_unreachable");
  }
  return list(container, "Account")
    .flatMap((account): PlexAccount[] => {
      const id = integerOf(account.id);
      const name = typeof account.name === "string" ? account.name.trim().slice(0, 100) : "";
      return id !== undefined && id > 0 && name ? [{ id, name }] : [];
    })
    .sort((a, b) => a.name.localeCompare(b.name, "fr"));
}

/** Lectures rendues au plus par appel à l'historique. */
const HISTORY_PAGE = 500;
/** Pages lues au plus pour un compte : 5 000 lectures, de quoi couvrir la première lecture. */
const HISTORY_MAX_PAGES = 10;

/** Entier donné en nombre ou en texte, selon les versions de Plex. */
const integerOf = (value: unknown): number | undefined => {
  const number = typeof value === "number" ? value : typeof value === "string" && /^[0-9]+$/.test(value) ? Number(value) : Number.NaN;
  return Number.isInteger(number) ? number : undefined;
};

export interface PlexView {
  /** Identifiant Plex du film, ou de la série d'un épisode. */
  ratingKey: string;
  viewedAt: number;
  /**
   * Épisode lu : `s<saison>e<épisode>`, ou `k<clé Plex>` quand Plex ne donne
   * pas les numéros. Absent pour un film et pour un épisode spécial (saison 0),
   * qui ne compte pas pour dire qu'une série est vue en entier.
   */
  episode?: string;
}

const ratingKeyOf = (value: unknown): string | undefined => {
  const key = typeof value === "number" ? String(value) : typeof value === "string" ? value : "";
  return /^[0-9]+$/.test(key) ? key : undefined;
};

/** Épisode d'une entrée de l'historique ; `undefined` pour un épisode spécial (saison 0) ou sans clé. */
function episodeOf(entry: Record<string, unknown>): string | undefined {
  const season = integerOf(entry.parentIndex);
  const number = integerOf(entry.index);
  if (season === 0) return undefined;
  if (season !== undefined && number !== undefined) return `s${season}e${number}`;
  const key = ratingKeyOf(entry.ratingKey);
  return key ? `k${key}` : undefined;
}

/**
 * Dernières lectures d'un compte Plex (`/status/sessions/history/all`), de la
 * plus récente à la plus ancienne, après `since`, page par page
 * (`HISTORY_MAX_PAGES` au plus). Un épisode compte pour sa
 * série. Plex note une lecture dès qu'elle commence : l'historique dit « vu
 * ou commencé », pas « vu en entier ». Une entrée d'un autre compte est
 * écartée même si Plex ignore le filtre.
 */
export async function plexHistory(fetcher: FetchLike, connection: PlexConnection, accountId: number, since: number): Promise<PlexView[]> {
  const views: PlexView[] = [];
  for (let page = 0; page < HISTORY_MAX_PAGES; page += 1) {
    const container = await get(fetcher, connection, "/status/sessions/history/all", {
      accountID: String(accountId),
      sort: "viewedAt:desc",
      "X-Plex-Container-Start": String(page * HISTORY_PAGE),
      "X-Plex-Container-Size": String(HISTORY_PAGE),
    });
    const entries = list(container, "Metadata");
    let reachedKnown = false;
    for (const entry of entries) {
      const viewedAt = integerOf(entry.viewedAt);
      if (viewedAt === undefined) continue;
      if (viewedAt <= since) {
        // Tri du plus récent au plus ancien : la suite est déjà connue.
        reachedKnown = true;
        continue;
      }
      if (integerOf(entry.accountID) !== accountId) continue;
      let ratingKey: string | undefined;
      let episode: string | undefined;
      if (entry.type === "movie") {
        ratingKey = ratingKeyOf(entry.ratingKey);
      } else if (entry.type === "episode") {
        const fromKey = typeof entry.grandparentKey === "string" ? /^\/library\/metadata\/([0-9]+)$/.exec(entry.grandparentKey)?.[1] : undefined;
        ratingKey = ratingKeyOf(entry.grandparentRatingKey) ?? fromKey;
        episode = episodeOf(entry);
      }
      if (ratingKey) views.push(episode ? { ratingKey, viewedAt, episode } : { ratingKey, viewedAt });
    }
    if (reachedKnown || entries.length < HISTORY_PAGE) break;
  }
  return views;
}

/**
 * Nombre d'épisodes d'une série sur Plex, saison par saison (`/children`),
 * hors épisodes spéciaux (saison 0). `null` si Plex ne le dit pas.
 */
export async function plexShowEpisodes(fetcher: FetchLike, connection: PlexConnection, showKey: string): Promise<number | null> {
  if (!/^[0-9]+$/.test(showKey)) return null;
  const container = await get(fetcher, connection, `/library/metadata/${showKey}/children`);
  let total = 0;
  let known = false;
  for (const season of list(container, "Metadata")) {
    if (integerOf(season.index) === 0) continue;
    const count = integerOf(season.leafCount);
    if (count === undefined) continue;
    total += count;
    known = true;
  }
  return known ? total : null;
}

/** Test depuis Réglages (espace admin) : nombre de bibliothèques films et séries. */
export async function testPlex(connection: PlexConnection, fetcher: FetchLike): Promise<number> {
  try {
    return (await sections(fetcher, connection)).length;
  } catch (error) {
    if (error instanceof PlexError && error.status === "auth_failed") throw new ApiError("plex_auth_failed");
    throw new ApiError("plex_unreachable");
  }
}

interface LibraryItem {
  mediaType: MediaType;
  tmdbId: number;
  /** Identifiant Plex, pour lire les épisodes d'une série. */
  ratingKey: string;
  title: string;
  /** Date d'ajout dans Plex (secondes Unix), si Plex la donne. */
  addedAt: number | null;
}

async function libraryItems(fetcher: FetchLike, connection: PlexConnection): Promise<LibraryItem[]> {
  const items: LibraryItem[] = [];
  for (const section of await sections(fetcher, connection)) {
    const container = await get(fetcher, connection, `/library/sections/${section.key}/all`, { includeGuids: "1" });
    for (const metadata of list(container, "Metadata")) {
      // Tolérant : un élément sans identifiant TMDB est ignoré.
      const tmdbId = plexTmdbId(metadata);
      const ratingKey = typeof metadata.ratingKey === "string" || typeof metadata.ratingKey === "number" ? String(metadata.ratingKey) : "";
      if (tmdbId === undefined || !/^[0-9]+$/.test(ratingKey)) continue;
      items.push({
        mediaType: section.mediaType,
        tmdbId,
        ratingKey,
        title: typeof metadata.title === "string" ? metadata.title : "",
        addedAt: typeof metadata.addedAt === "number" && Number.isInteger(metadata.addedAt) && metadata.addedAt > 0 ? metadata.addedAt : null,
      });
    }
  }
  return items;
}

/** Identifiant du serveur (`/identity`) ; `null` s'il ne se lit pas (la lecture continue sans). */
export async function machineIdentifier(fetcher: FetchLike, connection: PlexConnection): Promise<string | null> {
  try {
    const id = (await get(fetcher, connection, "/identity")).machineIdentifier;
    return typeof id === "string" && /^[A-Za-z0-9-]{1,128}$/.test(id) ? id : null;
  } catch {
    return null;
  }
}

/**
 * Lien qui ouvre un titre de la bibliothèque dans Plex (app Plex si elle prend
 * ce lien, sinon Plex dans le navigateur). Aucun jeton : la personne ouvre le
 * titre avec son propre compte Plex.
 */
export function plexWebLink(machineId: string, ratingKey: string): string {
  const key = encodeURIComponent(`/library/metadata/${ratingKey}`);
  return `https://app.plex.tv/desktop/#!/server/${encodeURIComponent(machineId)}/details?key=${key}`;
}

/**
 * Lien qui ouvre la fiche du titre dans l'app Plex pour Android (schéma
 * `plex:`, à ouvrir avec le paquet de l'app) ; une série passe par `tv/`.
 * Format relevé par des utilisateurs de Plex pour Android 2026.20, pas
 * documenté par Plex : l'app retombe sur le lien web si elle ne l'ouvre pas.
 */
export function plexAppLink(machineId: string, ratingKey: string, mediaType: "movie" | "tv"): string {
  const key = encodeURIComponent(`/library/metadata/${ratingKey}`);
  const kind = mediaType === "tv" ? "tv/" : "";
  return `plex://libraries/${encodeURIComponent(machineId)}/unmatched/${kind}${key}`;
}

/**
 * Arrivées d'une série, une par saison complète sur Plex (épisodes déjà
 * diffusés, d'après TMDB) : peu d'écritures, et une push par saison au plus.
 * Rend le résultat de chacune ; `null` si TMDB ne répond pas.
 */
async function showArrivals(
  env: Env,
  fetcher: FetchLike,
  sender: PushSender,
  connection: PlexConnection,
  item: LibraryItem,
  now: number,
  origin: "hook" | "library",
): Promise<ArrivalOutcome[] | null> {
  const aired = await airedEpisodesOf(env, fetcher, item.tmdbId, now);
  if (!aired) return null;
  const present = new Map<number, Set<number>>();
  for (const { season, episode } of await episodesOf(fetcher, connection, item.ratingKey)) {
    const set = present.get(season) ?? new Set<number>();
    set.add(episode);
    present.set(season, set);
  }
  const outcomes: ArrivalOutcome[] = [];
  for (const [season, episodes] of present) {
    const count = aired.get(season) ?? 0;
    if (count === 0 || episodes.size < count) continue;
    outcomes.push(await processArrival(env, fetcher, sender, { mediaType: "tv", tmdbId: item.tmdbId, season, title: item.title }, now, origin));
  }
  return outcomes;
}

/**
 * Série annoncée par un webhook sans dire quelle saison (Plex le fait quand
 * plusieurs épisodes arrivent d'un coup) : ses saisons complètes sont lues sur
 * Plex. Si la lecture échoue, rien n'est deviné : la bibliothèque est relue au
 * prochain passage horaire. Sans connexion Plex, l'annonce reste sans effet.
 */
export async function verifyShow(
  env: Env,
  fetcher: FetchLike,
  sender: PushSender,
  connection: PlexConnection | null,
  tmdbId: number,
  now: number,
): Promise<ArrivalOutcome | "unverified"> {
  if (!connection) return "unverified";
  try {
    const outcomes: ArrivalOutcome[] = [];
    // La même série peut être dans deux bibliothèques (HD et 4K, par exemple).
    const items = (await libraryItems(fetcher, connection)).filter((item) => item.mediaType === "tv" && item.tmdbId === tmdbId);
    await noteLibrary(env, items, now);
    let verified = items.length > 0;
    for (const item of items) {
      const arrivals = await showArrivals(env, fetcher, sender, connection, item, now, "hook");
      if (arrivals) outcomes.push(...arrivals);
      else verified = false;
    }
    if (verified) return outcomes.find((outcome) => outcome === "notified") ?? outcomes[0] ?? "no_request";
  } catch (error) {
    console.warn("hook: show not verified", error instanceof Error ? error.name : typeof error);
  }
  await env.DB.prepare("UPDATE automation SET plex_synced_at = NULL WHERE id = 1").run();
  return "unverified";
}

async function episodesOf(fetcher: FetchLike, connection: PlexConnection, ratingKey: string): Promise<{ season: number; episode: number }[]> {
  const container = await get(fetcher, connection, `/library/metadata/${ratingKey}/allLeaves`);
  const nonNegative = (v: unknown) => (typeof v === "number" && Number.isInteger(v) && v >= 0 ? v : undefined);
  return list(container, "Metadata")
    .slice(0, MAX_EPISODES)
    .flatMap((m) => {
      const season = nonNegative(m.parentIndex);
      const episode = nonNegative(m.index);
      return season === undefined || episode === undefined ? [] : [{ season, episode }];
    });
}

/**
 * Efface de `library` les titres que cette lecture complète n'a pas revus :
 * ils ont été retirés de Plex. Par prudence, rien n'est effacé si la lecture
 * rend moins de la moitié de ce qui était connu (bibliothèque débranchée,
 * réponse partielle) : mieux vaut un badge de trop qu'une bibliothèque vidée.
 */
async function forgetRemoved(env: Env, seen: number, now: number): Promise<void> {
  const row = await env.DB.prepare("SELECT COUNT(*) AS known FROM library").first<{ known: number }>();
  if (seen === 0 || seen * 2 < (row?.known ?? 0)) return;
  await env.DB.prepare("DELETE FROM library WHERE last_seen_at < ?").bind(now).run();
}

/** Note dans `library` ces titres, vus sur Plex à `now`. */
async function noteLibrary(env: Env, items: LibraryItem[], now: number): Promise<void> {
  for (let start = 0; start < items.length; start += 100) {
    await env.DB.batch(
      items.slice(start, start + 100).map((item) =>
        env.DB.prepare(
          `INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at, added_at, rating_key) VALUES (?1, ?2, ?3, ?3, COALESCE(?4, ?3), ?5)
           ON CONFLICT (media_type, tmdb_id) DO UPDATE SET last_seen_at = ?3, added_at = COALESCE(?4, library.added_at, ?3), rating_key = ?5`,
        ).bind(item.mediaType, item.tmdbId, now, item.addedAt, item.ratingKey),
      ),
    );
  }
}

export interface PlexSync {
  status: PlexStatus;
  /** Films et séries reconnus dans la bibliothèque. */
  items: number;
}

/**
 * Lit la bibliothèque : `library` à jour, puis chaque demande en attente ou en
 * cours déjà présente sur Plex suit le chemin d'une arrivée de webhook.
 */
export async function syncPlex(
  env: Env,
  fetcher: FetchLike,
  sender: PushSender,
  connection: PlexConnection,
  now: number,
): Promise<PlexSync> {
  let items: LibraryItem[];
  try {
    items = await libraryItems(fetcher, connection);
  } catch (error) {
    return { status: error instanceof PlexError ? error.status : "invalid_response", items: 0 };
  }
  await noteLibrary(env, items, now);
  await forgetRemoved(env, items.length, now);
  const machineId = await machineIdentifier(fetcher, connection);
  if (machineId) await env.DB.prepare("UPDATE automation SET plex_machine_id = ? WHERE id = 1").bind(machineId).run();
  const { results: open } = await env.DB.prepare(
    "SELECT media_type, tmdb_id FROM requests WHERE status IN ('requested', 'in_progress')",
  ).all<{ media_type: MediaType; tmdb_id: number }>();
  // Séries « disponibles » dont la saison vient de finir : peut-être déjà complètes sur Plex.
  for (const { tmdb_id } of await unfinishedSeries(env, fetcher, now)) open.push({ media_type: "tv", tmdb_id });
  const wanted = new Set(open.map((r) => `${r.media_type}:${r.tmdb_id}`));
  for (const item of items) {
    if (!wanted.has(`${item.mediaType}:${item.tmdbId}`)) continue;
    try {
      if (item.mediaType === "movie") {
        await processArrival(env, fetcher, sender, { mediaType: "movie", tmdbId: item.tmdbId, title: item.title }, now, "library");
        continue;
      }
      await showArrivals(env, fetcher, sender, connection, item, now, "library");
    } catch (error) {
      // Une série illisible n'arrête pas les autres.
      console.warn("plex item failed", error instanceof Error ? error.name : typeof error);
    }
  }
  return { status: "ok", items: items.length };
}
