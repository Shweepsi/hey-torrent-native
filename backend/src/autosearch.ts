/**
 * Tâches planifiées du Worker (déclencheur `cron`, toutes les heures) :
 *
 * - recherche automatique : chaque demande en attente sans release convenable
 *   est cherchée sur les sources de l'administrateur, toutes les 6 h d'abord,
 *   puis toutes les 24 h, puis tous les 3 jours ; Claude juge les résultats
 *   (un appel par recherche, et aucun si ni les noms trouvés, ni les règles,
 *   ni les saisons voulues n'ont changé depuis un « aucune ne convient ») ;
 *   une recherche qui n'a pas pu se faire laisse la demande « à traiter » ;
 * - envoi automatique (interrupteur de Réglages, Claude, allumé par défaut) : la
 *   release choisie part aussitôt dans qBittorrent et la demande passe « en
 *   cours » ; si qBittorrent refuse ou ne répond pas, elle reste « à
 *   traiter » avec le choix de Claude, à envoyer depuis le téléphone ;
 * - saison par saison : faute de pack pour les saisons voulues d'une série,
 *   chaque saison manquante déjà diffusée est cherchée seule (6 au plus),
 *   Claude choisit une release par saison en un appel, et tout part dans
 *   qBittorrent ; les saisons restantes sont cherchées aux passages suivants,
 *   même quand la demande est « en cours », envoyée d'ici ou du téléphone
 *   (`sentSeasons`) ;
 * - alerte : une demande sans release convenable depuis 3 semaines prévient
 *   l'administrateur, une fois ;
 * - Plex : la bibliothèque est relue toutes les 6 h si une connexion est réglée,
 *   puis l'historique des invités reliés à un compte Plex ; une série
 *   « disponible » dont la saison a fini depuis, sans ses derniers épisodes,
 *   repart en recherche ;
 * - envois : les téléchargements des demandes « en cours » sont relus dans
 *   qBittorrent, et un problème prévient l'administrateur (`downloads.ts`) ;
 * - choix de Claude : chaque jour, pour les invités qui ont donné leur
 *   accord, deux au plus par passage (`history.ts`) ;
 * - comptes libres : arrivée en streaming et nouvelle saison des titres de
 *   leur watchlist (`alerts.ts`), même sans réglages de l'administrateur.
 *
 * Rien n'est journalisé qui contienne une adresse, une clé, un lien ou un nom de release.
 */
import { aiMeter } from "./aiusage";
import { alertsDue } from "./alerts";
import { watchServices } from "./monitoring";
import { adminIds } from "./accounts";
import { automationEnabled, loadSettings, type WorkerSettings } from "./adminsettings";
import type { FetchLike } from "./apple";
import { devicesOfUsers, pushTo } from "./availability";
import { MAX_CANDIDATES, recommend, recommendSeasons, type Candidate, type SeasonCandidates, type Wanted } from "./claude";
import { sha256Hex } from "./crypto";
import { trackDownloads } from "./downloads";
import type { Env } from "./env";
import { ApiError } from "./http";
import { picksDue, syncHistory } from "./history";
import { seenImportDue } from "./seenimport";
import { syncPlex } from "./plex";
import { QbitSession, magnetHash, type QbitResult } from "./qbittorrent";
import { TITLE_SEPARATOR } from "./releaseseasons";
import { airedEpisodesOf, missingSeasons, sentSeasons, unfinishedSeries, wantedSeasons, type AiredEpisodes } from "./seasons";
import type { PushSender } from "./push";
import { cachedTmdb } from "./tmdb";
import { containsWord, searchSource, type FeedItem, type Mode, type SourceFailure } from "./torznab";
import { freezeWholeSeries, type MediaType, type RequestStatus } from "./watchlist";

/** Intervalle entre deux recherches d'une même demande, pour ses premiers essais. */
export const SEARCH_INTERVAL = 6 * 3600;
/** Essais à l'intervalle court, puis à l'intervalle moyen, avant l'intervalle long. */
export const QUICK_ATTEMPTS = 4;
export const DAILY_ATTEMPTS = 8;
export const DAILY_INTERVAL = 24 * 3600;
export const SLOW_INTERVAL = 3 * 86_400;
/** Échecs de Claude de suite qui arrêtent un passage (panne générale probable). */
const MAX_ASSISTANT_FAILURES = 2;
/** Intervalle entre deux lectures de la bibliothèque Plex. */
export const PLEX_INTERVAL = 6 * 3600;
/** Attente sans release convenable avant l'alerte à l'administrateur. */
export const STALE_AFTER = 21 * 86_400;
/** Demandes cherchées au plus par passage (limite d'appels sortants du Worker). */
export const MAX_PER_RUN = 8;
/** Saisons cherchées une par une au plus, pour une série sans pack, par passage. */
export const MAX_SEASON_SEARCHES = 6;

/**
 * Colonnes remises à zéro quand une demande repart en attente (réouverture,
 * saison manquante) ; `?1` est l'heure courante.
 */
export const RESET_SEARCH = `candidate_title = NULL, candidate_reason = NULL, candidate_found_at = NULL,
  auto_checked_at = NULL, auto_fingerprint = NULL, auto_attempts = 0, auto_failed = 0,
  waiting_since = ?1, stale_notified_at = NULL, sent_seasons = NULL,
  download_state = NULL, download_progress = NULL, download_since = NULL, download_alerted_at = NULL`;

/** Colonnes remises à zéro quand ce qui est cherché change (saisons voulues) : l'attente continue. */
export const RESET_CANDIDATE = `candidate_title = NULL, candidate_reason = NULL, candidate_found_at = NULL,
  auto_checked_at = NULL, auto_fingerprint = NULL, auto_attempts = 0, auto_failed = 0`;

interface DueRequest {
  id: string;
  media_type: MediaType;
  tmdb_id: number;
  title: string;
  year: number | null;
  status: RequestStatus;
  auto_fingerprint: string | null;
  release_title: string | null;
  sent_seasons: string | null;
}

/**
 * Empreinte gardée dans `auto_fingerprint` : celle du pack, puis, après un
 * repli saison par saison, celle des saisons (`pack:saisons`).
 */
function splitFingerprint(raw: string | null): { pack: string | null; seasons: string | null } {
  if (raw === null) return { pack: null, seasons: null };
  const [pack, seasons] = raw.split(":");
  return { pack: pack ?? null, seasons: seasons ?? null };
}

/** Fiche TMDB du titre (cache du Worker) : titre original et date de sortie. */
async function tmdbFacts(env: Env, fetcher: FetchLike, request: DueRequest, now: number) {
  try {
    const raw: unknown = JSON.parse(await cachedTmdb(env, fetcher, `${request.media_type}/${request.tmdb_id}`, new URLSearchParams(), now));
    const root = (typeof raw === "object" && raw !== null ? raw : {}) as Record<string, unknown>;
    const original = root.original_title ?? root.original_name;
    const date = typeof root.release_date === "string" ? Date.parse(root.release_date) : NaN;
    return {
      originalTitle: typeof original === "string" && original.trim() ? original.trim() : undefined,
      releasedAt: Number.isFinite(date) ? Math.floor(date / 1000) : undefined,
    };
  } catch {
    return { originalTitle: undefined, releasedAt: undefined };
  }
}

/** Candidats envoyés à Claude : sans source morte ni terme exclu, sans doublon, les mieux partagés d'abord. */
export function shortlist(items: FeedItem[], excludedTerms: string[]): Candidate[] {
  return toCandidates(shortlistItems(items, excludedTerms));
}

/** Ce que Claude voit d'un élément : ni lien ni empreinte. */
function toCandidates(items: FeedItem[]): Candidate[] {
  return items.map((item, index) => ({
    id: `c${index}`,
    title: item.title,
    size_bytes: item.size_bytes,
    seeders: item.seeders,
    indexer: item.indexer,
  }));
}

/** Éléments retenus, dans l'ordre des candidats (`c0`, `c1`…) : le lien n'est pas dans le candidat. */
function shortlistItems(items: FeedItem[], excludedTerms: string[]): FeedItem[] {
  const seen = new Set<string>();
  return items
    .filter((item) => item.seeders === undefined || item.seeders > 0)
    .filter((item) => !excludedTerms.some((term) => containsWord(item.title, term)))
    .filter((item) => {
      const key = item.title.toLowerCase();
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    })
    .sort((a, b) => (b.seeders ?? 0) - (a.seeders ?? 0))
    .slice(0, MAX_CANDIDATES);
}

type AssistantStatus = "ok" | "auth_failed" | "unavailable";

interface SearchRun {
  reports: Map<string, SourceFailure | null>;
  assistant: AssistantStatus | null;
  /** Échecs de Claude de suite dans ce passage. */
  assistantFailures: number;
  /** Premier échec de qBittorrent du passage : plus d'envoi automatique jusqu'au suivant. */
  qbitFailure: Exclude<QbitResult, "ok"> | null;
  /** Connexion à qBittorrent du passage, ouverte au premier besoin. */
  qbit?: QbitSession;
  /** Catégories de qBittorrent, lues une fois par passage (`undefined` : pas encore lues). */
  categories?: string[];
}

function sessionOf(fetcher: FetchLike, settings: WorkerSettings, run: SearchRun): QbitSession | null {
  if (!settings.qbit) return null;
  run.qbit ??= new QbitSession(fetcher, settings.qbit);
  return run.qbit;
}

/**
 * Catégories proposées à Claude, seulement si l'envoi automatique peut se
 * faire. Un échec de lecture compte comme un échec de qBittorrent.
 */
async function qbitCategories(fetcher: FetchLike, settings: WorkerSettings, run: SearchRun): Promise<string[]> {
  const session = sessionOf(fetcher, settings, run);
  if (!canAutoSend(settings, run) || !session) return [];
  if (run.categories === undefined) {
    const result = await session.categories();
    if (typeof result === "string") {
      run.qbitFailure = result;
      run.categories = [];
    } else {
      run.categories = result;
    }
  }
  return run.categories;
}

/** Catégorie de l'envoi : celle de Claude, sinon celle des réglages pour ce type. */
function categoryFor(settings: WorkerSettings, mediaType: MediaType, chosen: string | undefined): string {
  return chosen ?? (mediaType === "movie" ? settings.movieCategory : settings.seriesCategory);
}

/** Issue d'une recherche sans release retenue. */
interface Checked {
  fingerprint: string | null;
  /** La recherche n'a pas pu se faire : la demande reste « à traiter ». */
  failed?: boolean;
  /** Compte comme un essai (les suivants s'espacent). */
  attempt?: boolean;
}

/** Cherche une demande ; rend faux quand le passage doit s'arrêter (clé refusée, Claude en panne). */
async function searchOne(env: Env, fetcher: FetchLike, settings: WorkerSettings, request: DueRequest, run: SearchRun, now: number): Promise<boolean> {
  const facts = await tmdbFacts(env, fetcher, request, now);
  const checked = ({ fingerprint, failed = false, attempt = true }: Checked) =>
    env.DB.prepare(
      "UPDATE requests SET auto_checked_at = ?1, auto_fingerprint = ?2, auto_failed = ?3, auto_attempts = auto_attempts + ?4 WHERE id = ?5",
    )
      .bind(now, fingerprint, failed ? 1 : 0, attempt ? 1 : 0, request.id)
      .run();
  // Film pas encore sorti : rien à chercher avant sa date, et aucune source n'est appelée.
  if (request.media_type === "movie" && facts.releasedAt !== undefined && facts.releasedAt > now) {
    await checked({ fingerprint: request.auto_fingerprint, attempt: false });
    return true;
  }
  // Série : seules les saisons qui manquent encore et déjà diffusées sont
  // cherchées ; une saison à venir attend sa sortie.
  const series = request.media_type === "tv" ? await seriesState(env, fetcher, request, now) : null;
  if (series?.toSearch?.length === 0) {
    await checked({ fingerprint: request.auto_fingerprint, attempt: false });
    return true;
  }
  const seasons = series ? series.toSearch : undefined;
  const season = seasons?.length === 1 ? seasons[0] : undefined;
  const mode: Mode = request.media_type === "movie" ? { kind: "movie" } : { kind: "tv", season };
  const texts = [request.title];
  if (facts.originalTitle && facts.originalTitle.toLowerCase() !== request.title.toLowerCase()) texts.push(facts.originalTitle);
  const search = await searchSources(fetcher, settings, mode, texts, run);
  const kept = shortlistItems(search.items, settings.excludedTerms);
  const candidates = toCandidates(kept);
  if (candidates.length === 0 && search.allFailed) {
    // Aucune source n'a répondu : ce n'est pas « rien trouvé ».
    await checked({ fingerprint: null, failed: true });
    return true;
  }
  // Mêmes noms, mêmes règles, mêmes saisons voulues : même réponse de Claude.
  const fingerprint =
    candidates.length === 0
      ? null
      : await sha256Hex(JSON.stringify({ rules: settings.rules, seasons: seasons ?? null, titles: candidates.map((c) => c.title).sort() }));
  const known = splitFingerprint(request.auto_fingerprint);
  let chosen: FeedItem | undefined;
  if (fingerprint !== null && fingerprint !== known.pack) {
    const wanted: Wanted = {
      media_type: request.media_type,
      title: request.title,
      original_title: facts.originalTitle,
      year: request.year ?? undefined,
      season,
      seasons: request.media_type === "tv" ? (seasons ?? "all") : undefined,
    };
    let choice;
    try {
      const categories = await qbitCategories(fetcher, settings, run);
      choice = await recommend(settings.anthropicKey ?? "", settings.rules, wanted, candidates, fetcher, aiMeter(env, "recommend", now), categories);
    } catch (error) {
      return assistantFailed(error, run, checked);
    }
    run.assistant = "ok";
    run.assistantFailures = 0;
    const index = candidates.findIndex((c) => c.id === choice.release_id);
    chosen = index < 0 ? undefined : kept[index];
    if (chosen && request.status === "requested") {
      await env.DB.prepare(
        `UPDATE requests SET candidate_title = ?1, candidate_reason = ?2, candidate_found_at = ?3, auto_checked_at = ?3,
           auto_fingerprint = ?4, auto_failed = 0
         WHERE id = ?5 AND status = 'requested'`,
      )
        .bind(chosen.title, choice.reason, now, fingerprint, request.id)
        .run();
      await autoSend(env, fetcher, settings, request, chosen, seasons ?? null, categoryFor(settings, request.media_type, choice.category), run, now);
      return true;
    }
    if (chosen && seasons) {
      // Série « en cours » incomplète : la release des saisons manquantes part aussitôt.
      await sendSeasons(env, fetcher, settings, request, [{ item: chosen, seasons }], choice.reason, categoryFor(settings, "tv", choice.category), fingerprint, run, now);
      return true;
    }
  }
  // Aucun pack : saison par saison, si l'envoi automatique est possible.
  if (series?.aired && canAutoSend(settings, run)) {
    const aired = series.aired;
    const targets = series.missing.filter((n) => (aired.get(n) ?? 0) > 0).slice(0, MAX_SEASON_SEARCHES);
    if (targets.length >= 2) return searchSeasons(env, fetcher, settings, request, facts, texts, targets, fingerprint, run, now, checked);
  }
  await checked({ fingerprint });
  return true;
}

/**
 * Ce qui reste à chercher d'une série. `missing` : saisons voulues ni sur Plex,
 * ni parties. `toSearch` : celles déjà diffusées ; vide, il n'y a rien à
 * chercher pour l'instant ; `null`, la série entière.
 */
async function seriesState(
  env: Env,
  fetcher: FetchLike,
  request: DueRequest,
  now: number,
): Promise<{ toSearch: number[] | null; missing: number[]; aired: AiredEpisodes | null }> {
  const wanted = await wantedSeasons(env, request.id);
  const aired = await airedEpisodesOf(env, fetcher, request.tmdb_id, now);
  const sent = sentSeasons(request, wanted ?? []);
  const absent = aired ? await missingSeasons(env, request.tmdb_id, wanted, aired) : (wanted ?? []);
  const missing = absent.filter((n) => !sent.has(n));
  // Rien ne manque mais la demande attend : l'administrateur l'a remise en
  // attente pour une autre release, tout est cherché de nouveau.
  if (request.status === "requested" && missing.length === 0) return { toSearch: wanted, missing, aired };
  if (wanted === null && sent.size === 0) return { toSearch: request.status === "requested" ? null : [], missing, aired };
  return { toSearch: missing.filter((n) => aired?.get(n) !== 0), missing, aired };
}

/** Interroge chaque source active ; note les échecs du passage. */
async function searchSources(
  fetcher: FetchLike,
  settings: WorkerSettings,
  mode: Mode,
  texts: string[],
  run: SearchRun,
): Promise<{ items: FeedItem[]; allFailed: boolean }> {
  const results = await Promise.all(settings.sources.filter((s) => s.enabled).map((source) => searchSource(fetcher, source, mode, texts)));
  const items: FeedItem[] = [];
  for (const result of results) {
    // Une source qui répond une fois efface son échec du passage.
    if (result.failure === null || !run.reports.has(result.source.id)) run.reports.set(result.source.id, result.failure);
    items.push(...result.items);
  }
  return { items, allFailed: results.every((result) => result.failure !== null) };
}

/** Claude n'a pas pu répondre : rend faux quand le passage doit s'arrêter. */
async function assistantFailed(error: unknown, run: SearchRun, checked: (c: Checked) => Promise<unknown>): Promise<boolean> {
  if (error instanceof ApiError && error.code === "assistant_auth_failed") {
    // Clé refusée : tout s'arrête, et la file montre toutes les demandes.
    run.assistant = "auth_failed";
    return false;
  }
  // Échec propre à cette demande ou panne passagère : elle reste « à
  // traiter » et les suivantes sont cherchées, sauf panne générale.
  run.assistant = "unavailable";
  run.assistantFailures += 1;
  await checked({ fingerprint: null, failed: true });
  return run.assistantFailures < MAX_ASSISTANT_FAILURES;
}

/**
 * Repli sans pack : une recherche par saison manquante déjà diffusée, un seul
 * appel à Claude pour toutes, puis l'envoi de chaque release retenue.
 */
async function searchSeasons(
  env: Env,
  fetcher: FetchLike,
  settings: WorkerSettings,
  request: DueRequest,
  facts: { originalTitle: string | undefined },
  texts: string[],
  targets: number[],
  packFingerprint: string | null,
  run: SearchRun,
  now: number,
  checked: (c: Checked) => Promise<unknown>,
): Promise<boolean> {
  const found = await Promise.all(
    targets.map(async (season) => {
      const search = await searchSources(fetcher, settings, { kind: "tv", season }, texts, run);
      return { season, items: shortlistItems(search.items, settings.excludedTerms) };
    }),
  );
  const offered: SeasonCandidates[] = found.map(({ season, items }) => ({
    season,
    candidates: toCandidates(items).map((c) => ({ ...c, id: `s${season}${c.id}` })),
  }));
  const titles = offered.map((entry) => ({ season: entry.season, titles: entry.candidates.map((c) => c.title).sort() }));
  const seasonsFingerprint = await sha256Hex(JSON.stringify({ rules: settings.rules, titles }));
  const fingerprint = `${packFingerprint ?? ""}:${seasonsFingerprint}`;
  if (offered.every((entry) => entry.candidates.length === 0) || seasonsFingerprint === splitFingerprint(request.auto_fingerprint).seasons) {
    await checked({ fingerprint });
    return true;
  }
  const wanted: Wanted = { media_type: "tv", title: request.title, original_title: facts.originalTitle, year: request.year ?? undefined, seasons: targets };
  let recommendation;
  try {
    const categories = await qbitCategories(fetcher, settings, run);
    recommendation = await recommendSeasons(settings.anthropicKey ?? "", settings.rules, wanted, offered, fetcher, aiMeter(env, "recommend", now), categories);
  } catch (error) {
    return assistantFailed(error, run, checked);
  }
  run.assistant = "ok";
  run.assistantFailures = 0;
  // Une release par identifiant, avec toutes les saisons pour lesquelles Claude l'a retenue.
  const byId = new Map<string, { item: FeedItem; seasons: number[] }>();
  for (const pick of recommendation.picks) {
    const entry = found.find((f) => f.season === Number(/^s([0-9]+)c/.exec(pick.release_id)?.[1]));
    const index = Number(/c([0-9]+)$/.exec(pick.release_id)?.[1]);
    const item = entry?.items[index];
    if (!item) continue;
    const group = byId.get(pick.release_id) ?? { item, seasons: [] };
    group.seasons.push(pick.season);
    byId.set(pick.release_id, group);
  }
  if (byId.size === 0) {
    await checked({ fingerprint });
    return true;
  }
  await sendSeasons(env, fetcher, settings, request, [...byId.values()], recommendation.reason, categoryFor(settings, "tv", recommendation.category), fingerprint, run, now);
  return true;
}

/** L'envoi automatique est réglé, et qBittorrent n'a pas encore échoué dans ce passage. */
function canAutoSend(settings: WorkerSettings, run: SearchRun): boolean {
  return settings.autoSend && settings.qbit !== null && run.qbitFailure === null;
}

/**
 * Envoie chaque release (arrêt au premier refus), puis note les saisons
 * parties : la demande passe « en cours », `release_title` garde les noms
 * envoyés, séparés par « + ». Sans envoi, seule l'empreinte est notée.
 */
async function sendSeasons(
  env: Env,
  fetcher: FetchLike,
  settings: WorkerSettings,
  request: DueRequest,
  releases: { item: FeedItem; seasons: number[] }[],
  reason: string,
  category: string,
  fingerprint: string,
  run: SearchRun,
  now: number,
): Promise<void> {
  const sentNow: { item: FeedItem; seasons: number[] }[] = [];
  for (const release of releases) {
    const session = sessionOf(fetcher, settings, run);
    if (!canAutoSend(settings, run) || !session || !release.item.link) break;
    const result = await session.add({ link: release.item.link, category, requestId: request.id });
    if (result !== "ok") {
      run.qbitFailure = result;
      break;
    }
    sentNow.push(release);
  }
  if (sentNow.length === 0) {
    await env.DB.prepare("UPDATE requests SET auto_checked_at = ?1, auto_fingerprint = ?2, auto_attempts = auto_attempts + 1, auto_failed = 0 WHERE id = ?3")
      .bind(now, fingerprint, request.id)
      .run();
    return;
  }
  const seasons = sentSeasons(request, []);
  for (const release of sentNow) for (const n of release.seasons) seasons.add(n);
  const titles = [...(request.status === "in_progress" && request.release_title ? [request.release_title] : []), ...sentNow.map((r) => r.item.title)];
  const first = sentNow[0]?.item;
  const hash = first ? (first.infohash ?? (first.link ? magnetHash(first.link) : undefined) ?? null) : null;
  await env.DB.prepare(
    `UPDATE requests SET status = 'in_progress', refusal_reason = NULL, sent_seasons = ?1, release_title = ?2,
       torrent_hash = COALESCE(torrent_hash, ?3), candidate_reason = ?4, handled_at = ?5, updated_at = ?5,
       auto_checked_at = ?5, auto_fingerprint = ?6, auto_attempts = auto_attempts + 1, auto_failed = 0
     WHERE id = ?7 AND status IN ('requested', 'in_progress')`,
  )
    .bind(JSON.stringify([...seasons].sort((a, b) => a - b)), titles.join(TITLE_SEPARATOR), hash, reason, now, fingerprint, request.id)
    .run();
}

/**
 * Envoi automatique de la release choisie, puis « en cours », comme l'envoi
 * depuis le téléphone (`POST …/start`). `seasons` : saisons qu'elle couvre. Un échec laisse la demande « à
 * traiter » avec le choix de Claude.
 */
async function autoSend(
  env: Env,
  fetcher: FetchLike,
  settings: WorkerSettings,
  request: DueRequest,
  chosen: FeedItem,
  seasons: number[] | null,
  category: string,
  run: SearchRun,
  now: number,
): Promise<void> {
  const session = sessionOf(fetcher, settings, run);
  if (!canAutoSend(settings, run) || !session || !chosen.link) return;
  const result = await session.add({ link: chosen.link, category, requestId: request.id });
  if (result !== "ok") {
    run.qbitFailure = result;
    return;
  }
  await env.DB.prepare(
    `UPDATE requests SET status = 'in_progress', refusal_reason = NULL, release_title = ?1, torrent_hash = ?2,
       handled_at = ?3, updated_at = ?3, sent_seasons = ?4
     WHERE id = ?5 AND status = 'requested'`,
  )
    .bind(chosen.title, chosen.infohash ?? magnetHash(chosen.link) ?? null, now, seasons ? JSON.stringify(seasons) : null, request.id)
    .run();
}

async function searchDue(env: Env, fetcher: FetchLike, settings: WorkerSettings, now: number): Promise<void> {
  // Clé Anthropic refusée : ni les sources ni Claude ne sont rappelés tant
  // que les réglages n'ont pas été enregistrés de nouveau (`putSettings`).
  const state = await env.DB.prepare("SELECT assistant_status FROM automation WHERE id = 1").first<{ assistant_status: string | null }>();
  if (state?.assistant_status === "auth_failed") return;
  const { results } = await env.DB.prepare(
    `SELECT id, media_type, tmdb_id, title, year, status, auto_fingerprint, release_title, sent_seasons FROM requests
     WHERE ((status = 'requested' AND candidate_title IS NULL)
         OR (?2 = 1 AND status = 'in_progress' AND media_type = 'tv'))
       AND (auto_checked_at IS NULL OR auto_checked_at <= ?1 - CASE
         WHEN auto_attempts < ${QUICK_ATTEMPTS} THEN ${SEARCH_INTERVAL}
         WHEN auto_attempts < ${DAILY_ATTEMPTS} THEN ${DAILY_INTERVAL}
         ELSE ${SLOW_INTERVAL} END)
     ORDER BY auto_checked_at IS NOT NULL, auto_checked_at, created_at LIMIT ${MAX_PER_RUN}`,
  )
    .bind(now, settings.autoSend && settings.qbit ? 1 : 0)
    .all<DueRequest>();
  if (results.length === 0) return;
  const run: SearchRun = { reports: new Map(), assistant: null, assistantFailures: 0, qbitFailure: null };
  for (const request of results) {
    if (!(await searchOne(env, fetcher, settings, request, run, now))) break;
  }
  const reports = [...run.reports].map(([id, failure]) => ({ id, failure }));
  await env.DB.prepare(
    "UPDATE automation SET searched_at = ?1, source_reports = ?2, assistant_status = COALESCE(?3, assistant_status) WHERE id = 1",
  )
    .bind(now, JSON.stringify(reports), run.assistant)
    .run();
}

/** Prévient l'administrateur, une fois, des demandes qui attendent depuis trop longtemps. */
async function alertStale(env: Env, sender: PushSender, now: number): Promise<void> {
  const { results } = await env.DB.prepare(
    `SELECT id FROM requests WHERE status = 'requested' AND candidate_title IS NULL
       AND stale_notified_at IS NULL AND COALESCE(waiting_since, created_at) <= ?`,
  )
    .bind(now - STALE_AFTER)
    .all<{ id: string }>();
  if (results.length === 0) return;
  const ids = results.map((r) => r.id);
  for (let start = 0; start < ids.length; start += 90) {
    const chunk = ids.slice(start, start + 90);
    await env.DB.prepare(`UPDATE requests SET stale_notified_at = ? WHERE id IN (${chunk.map(() => "?").join(", ")})`)
      .bind(now, ...chunk)
      .run();
  }
  const devices = await devicesOfUsers(env, await adminIds(env), now);
  await pushTo(env, sender, devices, {
    title: "HeyWatchlist",
    bodyKey: "push_requests_stale",
    bodyArgs: [String(ids.length)],
    collapseKey: "requests-stale",
    mediaType: "movie",
    tmdbId: 0,
  });
}

async function plexDue(env: Env, fetcher: FetchLike, sender: PushSender, settings: WorkerSettings, now: number): Promise<void> {
  if (!settings.plex) return;
  const row = await env.DB.prepare("SELECT plex_synced_at FROM automation WHERE id = 1").first<{ plex_synced_at: number | null }>();
  if (row?.plex_synced_at && row.plex_synced_at > now - PLEX_INTERVAL) return;
  const sync = await syncPlex(env, fetcher, sender, settings.plex, now);
  await env.DB.prepare("UPDATE automation SET plex_synced_at = ?, plex_status = ?, plex_items = ? WHERE id = 1")
    .bind(now, sync.status, sync.items)
    .run();
  // L'historique se ramène à TMDB par `library` : lu juste après elle.
  if (sync.status !== "ok") return;
  await reopenUnfinished(env, fetcher, now);
  await syncHistory(env, fetcher, settings.plex, now);
}

/** Saison finie depuis son arrivée sur Plex, derniers épisodes absents : la demande repart en recherche. */
async function reopenUnfinished(env: Env, fetcher: FetchLike, now: number): Promise<void> {
  for (const { id } of await unfinishedSeries(env, fetcher, now)) {
    await env.DB.prepare(
      `UPDATE requests SET status = 'requested', release_title = NULL, torrent_hash = NULL, updated_at = ?1, ${RESET_SEARCH}
       WHERE id = ?2 AND status = 'available'`,
    )
      .bind(now, id)
      .run();
  }
}

/** Un passage planifié. Chaque partie est indépendante : l'échec de l'une n'arrête pas les autres. */
export async function runAutomation(env: Env, fetcher: FetchLike, sender: PushSender, now: number): Promise<void> {
  // Preuve de vie de la tâche horaire, lue par l'écran Statistiques.
  await env.DB.prepare("UPDATE automation SET ran_at = ? WHERE id = 1").bind(now).run();
  // Notifications des comptes libres : ne dépendent d'aucun réglage de l'administrateur.
  try {
    await alertsDue(env, fetcher, sender, now);
  } catch (error) {
    console.error("automation alerts failed", error instanceof Error ? error.name : typeof error);
  }
  // Anciennes séries « entières » figées sur leurs saisons (une fois, par lots).
  try {
    await freezeWholeSeries(env, fetcher, now);
  } catch (error) {
    console.error("automation freeze failed", error instanceof Error ? error.name : typeof error);
  }
  const [adminId] = await adminIds(env);
  if (!adminId) return;
  const settings = await loadSettings(env, adminId);
  if (!settings) return;
  const parts: [string, () => Promise<void>][] = [
    ["plex", () => plexDue(env, fetcher, sender, settings, now)],
    ["downloads", () => trackDownloads(env, fetcher, sender, settings, now)],
    ["seen", () => seenImportDue(env, fetcher, now)],
    ["picks", () => picksDue(env, fetcher, settings, now)],
  ];
  if (automationEnabled(settings)) {
    parts.push(["search", () => searchDue(env, fetcher, settings, now)], ["stale", () => alertStale(env, sender, now)]);
  }
  // En dernier : les états viennent d'être mis à jour par les parties précédentes.
  parts.push(["services", () => watchServices(env, sender, settings, now)]);
  for (const [name, part] of parts) {
    try {
      await part();
    } catch (error) {
      console.error(`automation ${name} failed`, error instanceof Error ? error.name : typeof error);
    }
  }
}
