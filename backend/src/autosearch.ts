/**
 * Tâches planifiées du Worker (déclencheur `cron`, toutes les heures) :
 *
 * - recherche automatique : chaque demande en attente sans release convenable
 *   est cherchée sur les sources de l'administrateur, toutes les 6 h d'abord,
 *   puis toutes les 24 h, puis tous les 3 jours ; Claude juge les résultats
 *   (un appel par recherche, et aucun si ni les noms trouvés, ni les règles,
 *   ni les saisons voulues n'ont changé depuis un « aucune ne convient ») ;
 *   une recherche qui n'a pas pu se faire laisse la demande « à traiter » ;
 * - envoi automatique (interrupteur de Serveurs, allumé par défaut) : la
 *   release choisie part aussitôt dans qBittorrent et la demande passe « en
 *   cours » ; si qBittorrent refuse ou ne répond pas, elle reste « à
 *   traiter » avec le choix de Claude, à envoyer depuis le téléphone ;
 * - alerte : une demande sans release convenable depuis 3 semaines prévient
 *   l'administrateur, une fois ;
 * - Plex : la bibliothèque est relue toutes les 6 h si une connexion est réglée,
 *   puis l'historique des invités reliés à un compte Plex ;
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
import { MAX_CANDIDATES, recommend, type Candidate, type Wanted } from "./claude";
import { sha256Hex } from "./crypto";
import type { Env } from "./env";
import { ApiError } from "./http";
import { picksDue, syncHistory } from "./history";
import { seenImportDue } from "./seenimport";
import { syncPlex } from "./plex";
import { addTorrent, magnetHash, type QbitResult } from "./qbittorrent";
import { wantedSeasons } from "./seasons";
import type { PushSender } from "./push";
import { cachedTmdb } from "./tmdb";
import { containsWord, searchSource, type FeedItem, type Mode, type SourceFailure } from "./torznab";
import { freezeWholeSeries, type MediaType } from "./watchlist";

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

/**
 * Colonnes remises à zéro quand une demande repart en attente (réouverture,
 * saison manquante) ; `?1` est l'heure courante.
 */
export const RESET_SEARCH = `candidate_title = NULL, candidate_reason = NULL, candidate_found_at = NULL,
  auto_checked_at = NULL, auto_fingerprint = NULL, auto_attempts = 0, auto_failed = 0,
  waiting_since = ?1, stale_notified_at = NULL, sent_seasons = NULL`;

/** Colonnes remises à zéro quand ce qui est cherché change (saisons voulues) : l'attente continue. */
export const RESET_CANDIDATE = `candidate_title = NULL, candidate_reason = NULL, candidate_found_at = NULL,
  auto_checked_at = NULL, auto_fingerprint = NULL, auto_attempts = 0, auto_failed = 0`;

interface DueRequest {
  id: string;
  media_type: MediaType;
  tmdb_id: number;
  title: string;
  year: number | null;
  auto_fingerprint: string | null;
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
  // Série : `null` quand quelqu'un la veut entière.
  const seasons = request.media_type === "tv" ? await wantedSeasons(env, request.id) : undefined;
  const season = seasons?.length === 1 ? seasons[0] : undefined;
  const mode: Mode = request.media_type === "movie" ? { kind: "movie" } : { kind: "tv", season };
  const texts = [request.title];
  if (facts.originalTitle && facts.originalTitle.toLowerCase() !== request.title.toLowerCase()) texts.push(facts.originalTitle);
  const results = await Promise.all(settings.sources.filter((s) => s.enabled).map((source) => searchSource(fetcher, source, mode, texts)));
  const items: FeedItem[] = [];
  for (const result of results) {
    // Une source qui répond une fois efface son échec du passage.
    if (result.failure === null || !run.reports.has(result.source.id)) run.reports.set(result.source.id, result.failure);
    items.push(...result.items);
  }
  const kept = shortlistItems(items, settings.excludedTerms);
  const candidates = toCandidates(kept);
  if (candidates.length === 0) {
    // Aucune source n'a répondu : ce n'est pas « rien trouvé ».
    await checked({ fingerprint: null, failed: results.every((result) => result.failure !== null) });
    return true;
  }
  // Mêmes noms, mêmes règles, mêmes saisons voulues : même réponse de Claude.
  const fingerprint = await sha256Hex(
    JSON.stringify({ rules: settings.rules, seasons: seasons ?? null, titles: candidates.map((c) => c.title).sort() }),
  );
  if (fingerprint === request.auto_fingerprint) {
    await checked({ fingerprint });
    return true;
  }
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
    choice = await recommend(settings.anthropicKey ?? "", settings.rules, wanted, candidates, fetcher, aiMeter(env, "recommend", now));
  } catch (error) {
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
  run.assistant = "ok";
  run.assistantFailures = 0;
  const index = candidates.findIndex((c) => c.id === choice.release_id);
  const chosen = kept[index];
  if (index < 0 || !chosen) {
    await checked({ fingerprint });
    return true;
  }
  await env.DB.prepare(
    `UPDATE requests SET candidate_title = ?1, candidate_reason = ?2, candidate_found_at = ?3, auto_checked_at = ?3,
       auto_fingerprint = ?4, auto_failed = 0
     WHERE id = ?5 AND status = 'requested'`,
  )
    .bind(chosen.title, choice.reason, now, fingerprint, request.id)
    .run();
  await autoSend(env, fetcher, settings, request, chosen, run, now);
  return true;
}

/**
 * Envoi automatique de la release choisie, puis « en cours », comme l'envoi
 * depuis le téléphone (`POST …/start`). Un échec laisse la demande « à
 * traiter » avec le choix de Claude.
 */
async function autoSend(
  env: Env,
  fetcher: FetchLike,
  settings: WorkerSettings,
  request: DueRequest,
  chosen: FeedItem,
  run: SearchRun,
  now: number,
): Promise<void> {
  if (!settings.autoSend || !settings.qbit || !chosen.link || run.qbitFailure) return;
  const result = await addTorrent(fetcher, settings.qbit, {
    link: chosen.link,
    category: request.media_type === "movie" ? settings.movieCategory : settings.seriesCategory,
    requestId: request.id,
  });
  if (result !== "ok") {
    run.qbitFailure = result;
    return;
  }
  await env.DB.prepare(
    `UPDATE requests SET status = 'in_progress', refusal_reason = NULL, release_title = ?1, torrent_hash = ?2,
       handled_at = ?3, updated_at = ?3
     WHERE id = ?4 AND status = 'requested'`,
  )
    .bind(chosen.title, chosen.infohash ?? magnetHash(chosen.link) ?? null, now, request.id)
    .run();
}

async function searchDue(env: Env, fetcher: FetchLike, settings: WorkerSettings, now: number): Promise<void> {
  // Clé Anthropic refusée : ni les sources ni Claude ne sont rappelés tant
  // que les réglages n'ont pas été enregistrés de nouveau (`putSettings`).
  const state = await env.DB.prepare("SELECT assistant_status FROM automation WHERE id = 1").first<{ assistant_status: string | null }>();
  if (state?.assistant_status === "auth_failed") return;
  const { results } = await env.DB.prepare(
    `SELECT id, media_type, tmdb_id, title, year, auto_fingerprint FROM requests
     WHERE status = 'requested' AND candidate_title IS NULL
       AND (auto_checked_at IS NULL OR auto_checked_at <= ?1 - CASE
         WHEN auto_attempts < ${QUICK_ATTEMPTS} THEN ${SEARCH_INTERVAL}
         WHEN auto_attempts < ${DAILY_ATTEMPTS} THEN ${DAILY_INTERVAL}
         ELSE ${SLOW_INTERVAL} END)
     ORDER BY auto_checked_at IS NOT NULL, auto_checked_at, created_at LIMIT ${MAX_PER_RUN}`,
  )
    .bind(now)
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
  if (sync.status === "ok") await syncHistory(env, fetcher, settings.plex, now);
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
