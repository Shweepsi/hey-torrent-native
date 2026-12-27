/**
 * Routes d'administration (`/v1/admin/…`), réservées au compte
 * administrateur : file des demandes et leur traitement, réglages des
 * serveurs chiffrés, accès des comptes. Le rôle est relu dans D1 à chaque appel,
 * pas seulement dans le jeton.
 *
 * Rien de ce qui passe ici n'est journalisé : ni les réglages (adresses,
 * clés), ni les noms de releases.
 */
import { aiMeter } from "./aiusage";
import { adminStats } from "./stats";
import { findUser, type AccessStatus, type User } from "./accounts";
import type { FetchLike } from "./apple";
import { automationEnabled, loadSettings, settingsAad } from "./adminsettings";
import { RESET_SEARCH } from "./autosearch";
import { MAX_CANDIDATES, recommend, type Candidate, type Wanted } from "./claude";
import { DEMO_USER_ID } from "./demo";
import { forgetHistory, linkPlexAccount, listPlexAccounts, unlinkPlexAccount } from "./history";
import { testPlex } from "./plex";
import { decryptText, encryptText } from "./crypto";
import type { DownloadState } from "./downloads";
import type { Env } from "./env";
import { ApiError, json, noContent, optionalString, readJson, requiredString } from "./http";
import type { PushSender } from "./push";
import { attachWatchlist, detachWatchlist } from "./watchlist";
import { TITLE_SEPARATOR, releaseSeasons } from "./releaseseasons";
import { arrivedShows, seasonProgress, sentSeasons, wantedSeasons, type SeasonProgress } from "./seasons";
import { authenticate } from "./sessions";
import type { MediaType, RequestStatus } from "./watchlist";

export const ADMIN_PREFIX = "/v1/admin/";

/** Taille maximale des réglages chiffrés (texte JSON produit par le cœur). */
const MAX_SETTINGS = 12_000;
const MAX_REASON = 200;
const MAX_RELEASE_TITLE = 300;
/** Demandes renvoyées au plus par la file. */
const MAX_REQUESTS = 500;
/** Comptes renvoyés au plus par la liste des accès. */
const MAX_MEMBERS = 300;
/** Longueur maximale d'une recherche de comptes. */
const MAX_MEMBER_QUERY = 100;
const MAX_ALLOWED_EMAILS = 200;

const STATUSES: readonly RequestStatus[] = ["requested", "in_progress", "available", "refused"];

/** Compte de la requête, s'il est administrateur ; `forbidden` sinon. */
async function requireAdmin(request: Request, env: Env, now: number): Promise<User> {
  const claims = await authenticate(request, env, now);
  const user = await findUser(env, claims.userId);
  if (!user) throw new ApiError("unauthorized");
  if (user.role !== "admin") throw new ApiError("forbidden");
  return user;
}

// ── Demandes ─────────────────────────────────────────────────────

interface RequestRow {
  id: string;
  media_type: MediaType;
  tmdb_id: number;
  title: string;
  poster_path: string | null;
  year: number | null;
  status: RequestStatus;
  refusal_reason: string | null;
  release_title: string | null;
  torrent_hash: string | null;
  created_at: number;
  updated_at: number;
  handled_at: number | null;
  /** Release trouvée par la recherche automatique et jugée convenable par Claude. */
  candidate_title: string | null;
  candidate_reason: string | null;
  candidate_found_at: number | null;
  /** Dernière recherche automatique ; `null` : pas encore cherchée. */
  auto_checked_at: number | null;
  /** Saisons parties dans qBittorrent (JSON) ; voir `sentSeasons`. */
  sent_seasons: string | null;
}

interface DownloadRow extends RequestRow {
  download_state: DownloadState | null;
  download_alerted_at: number | null;
}

interface FollowerRow {
  request_id: string;
  display_name: string | null;
  seasons: string | null;
  added_at: number;
}

export interface AdminFollower {
  display_name: string | null;
  /** Saisons voulues ; `null` : film ou série entière. */
  seasons: number[] | null;
  added_at: number;
}

/** Téléchargement bloqué, supprimé avant la fin, ou fini sans arriver sur Plex. */
export type RequestProblem = "stuck" | "gone" | "absent";

export interface AdminRequest extends Omit<RequestRow, "sent_seasons"> {
  followers: AdminFollower[];
  /** Saisons à chercher : `null` si quelqu'un veut toute la série (ou un film). */
  seasons: number[] | null;
  /** Série dont les saisons voulues n'en sont pas toutes au même point ; sinon `null`. */
  season_progress: SeasonProgress | null;
  /** Envoi à vérifier (l'administrateur en a été prévenu) ; `null` : tout va bien. */
  problem: RequestProblem | null;
}

const REQUEST_COLUMNS = `id, media_type, tmdb_id, title, poster_path, year, status, refusal_reason,
  release_title, torrent_hash, created_at, updated_at, handled_at,
  candidate_title, candidate_reason, candidate_found_at, auto_checked_at, sent_seasons,
  download_state, download_alerted_at`;

function seasonsOf(raw: string | null): number[] | null {
  if (raw === null) return null;
  try {
    const value: unknown = JSON.parse(raw);
    return Array.isArray(value) && value.every((n) => typeof n === "number" && Number.isInteger(n))
      ? (value as number[])
      : null;
  } catch {
    return null;
  }
}

/** Périmètre d'une demande de série : toute la série si un suiveur la veut entière, sinon l'union des saisons. */
function scope(row: RequestRow, followers: AdminFollower[]): number[] | null {
  if (row.media_type === "movie" || followers.length === 0) return null;
  const union = new Set<number>();
  for (const follower of followers) {
    if (follower.seasons === null) return null;
    for (const season of follower.seasons) union.add(season);
  }
  return [...union].sort((a, b) => a - b);
}

/** État des saisons d'une série, quand elles n'en sont pas toutes au même point que la demande. */
async function progressOf(env: Env, fetcher: FetchLike, row: RequestRow, seasons: number[] | null, now: number): Promise<SeasonProgress | null> {
  if (!seasons) return null;
  const progress = await seasonProgress(env, fetcher, row.tmdb_id, row, seasons, now);
  if (!progress) return null;
  if (row.status === "in_progress") return progress.downloading.length < seasons.length ? progress : null;
  // En attente : rien d'arrivé, ou tout (remise en attente à la main), « Demandé » suffit.
  return progress.on_plex.length > 0 && progress.on_plex.length < seasons.length ? progress : null;
}

function problemOf(row: DownloadRow): RequestProblem | null {
  if (row.status !== "in_progress" || row.download_alerted_at === null) return null;
  return row.download_state === "stuck" || row.download_state === "gone" ? row.download_state : "absent";
}

/** Les demandes données, avec leurs suiveurs vivants (watchlists non retirées) et l'état de leurs saisons. */
async function withFollowers(env: Env, fetcher: FetchLike, rows: DownloadRow[], now: number): Promise<AdminRequest[]> {
  if (rows.length === 0) return [];
  const followers = new Map<string, AdminFollower[]>();
  // Par paquets : D1 limite le nombre de paramètres d'une requête.
  for (let start = 0; start < rows.length; start += 90) {
    const ids = rows.slice(start, start + 90).map((row) => row.id);
    const result = await env.DB.prepare(
      `SELECT w.request_id, u.display_name, w.seasons, w.added_at
       FROM watchlist_items w JOIN users u ON u.id = w.user_id
       WHERE w.deleted_at IS NULL AND w.request_id IN (${ids.map(() => "?").join(", ")})
       ORDER BY w.added_at`,
    )
      .bind(...ids)
      .all<FollowerRow>();
    for (const follower of result.results) {
      const list = followers.get(follower.request_id) ?? [];
      list.push({ display_name: follower.display_name, seasons: seasonsOf(follower.seasons), added_at: follower.added_at });
      followers.set(follower.request_id, list);
    }
  }
  const waiting = rows.filter((row) => row.media_type === "tv" && row.status === "requested").map((row) => row.tmdb_id);
  const arrived = await arrivedShows(env, waiting);
  return Promise.all(
    rows.map(async (row) => {
      const detailed = row.media_type === "tv" && (row.status === "in_progress" || (row.status === "requested" && arrived.has(row.tmdb_id)));
      const list = followers.get(row.id) ?? [];
      const seasons = scope(row, list);
      const { sent_seasons: _sent, download_state: _state, download_alerted_at: _alerted, ...shown } = row;
      return { ...shown, followers: list, seasons, season_progress: detailed ? await progressOf(env, fetcher, row, seasons, now) : null, problem: problemOf(row) };
    }),
  );
}

/**
 * `GET /v1/admin/requests?status=…` : la file. Sans paramètre, les demandes à
 * traiter (demandées puis en cours), les plus anciennes d'abord ; `status=all`
 * pour tout voir, les plus récemment changées d'abord. Quand la recherche
 * automatique tourne, une demande n'est « à traiter » qu'une fois qu'une
 * release convenable a été trouvée, ou quand sa recherche n'a pas pu se faire
 * (Claude ou toutes les sources en échec).
 */
async function listRequests(request: Request, env: Env, now: number, _push: PushSender, fetcher: FetchLike): Promise<Response> {
  const admin = await requireAdmin(request, env, now);
  const filter = new URL(request.url).searchParams.get("status");
  let statement: D1PreparedStatement;
  if (filter === null || filter === "open") {
    // Clé Anthropic refusée : la recherche automatique est arrêtée, rien n'attend plus de release.
    const automation = await env.DB.prepare("SELECT assistant_status FROM automation WHERE id = 1").first<{ assistant_status: string | null }>();
    const running = automation?.assistant_status !== "auth_failed" && automationEnabled(await loadSettings(env, admin.id));
    const waitForCandidate = running ? 1 : 0;
    statement = env.DB.prepare(
      `SELECT ${REQUEST_COLUMNS} FROM requests
       WHERE status = 'in_progress'
         OR (status = 'requested' AND (?1 = 0 OR candidate_title IS NOT NULL OR auto_failed = 1))
       ORDER BY CASE status WHEN 'requested' THEN 0 ELSE 1 END, created_at LIMIT ${MAX_REQUESTS}`,
    ).bind(waitForCandidate);
  } else if (filter === "all") {
    statement = env.DB.prepare(`SELECT ${REQUEST_COLUMNS} FROM requests ORDER BY updated_at DESC LIMIT ${MAX_REQUESTS}`);
  } else if ((STATUSES as readonly string[]).includes(filter)) {
    statement = env.DB.prepare(
      `SELECT ${REQUEST_COLUMNS} FROM requests WHERE status = ? ORDER BY updated_at DESC LIMIT ${MAX_REQUESTS}`,
    ).bind(filter);
  } else {
    throw new ApiError("invalid_request");
  }
  const rows = await statement.all<DownloadRow>();
  return json({ requests: await withFollowers(env, fetcher, rows.results, now) });
}

async function oneRequest(env: Env, fetcher: FetchLike, id: string, now: number): Promise<AdminRequest> {
  const row = await env.DB.prepare(`SELECT ${REQUEST_COLUMNS} FROM requests WHERE id = ?`).bind(id).first<DownloadRow>();
  if (!row) throw new ApiError("not_found");
  const [withList] = await withFollowers(env, fetcher, [row], now);
  if (!withList) throw new ApiError("internal");
  return withList;
}

/**
 * Change l'état d'une demande si elle est dans un des états `from` ; sinon
 * `not_found` (disparue) ou `conflict` (changée entre-temps, par exemple
 * déjà disponible sur Plex).
 */
async function transition(
  env: Env,
  fetcher: FetchLike,
  id: string,
  from: readonly RequestStatus[],
  set: { status: RequestStatus; refusal_reason: string | null; release_title: string | null; torrent_hash: string | null; sent_seasons: string | null },
  now: number,
): Promise<Response> {
  const result = await env.DB.prepare(
    `UPDATE requests SET status = ?, refusal_reason = ?, release_title = ?, torrent_hash = ?, sent_seasons = ?, handled_at = ?, updated_at = ?,
       download_state = NULL, download_progress = NULL, download_since = NULL, download_alerted_at = NULL
     WHERE id = ? AND status IN (${from.map(() => "?").join(", ")})`,
  )
    .bind(set.status, set.refusal_reason, set.release_title, set.torrent_hash, set.sent_seasons, now, now, id, ...from)
    .run();
  if (result.meta.changes !== 1) {
    const exists = await env.DB.prepare("SELECT 1 FROM requests WHERE id = ?").bind(id).first();
    throw new ApiError(exists ? "conflict" : "not_found");
  }
  return json({ request: await oneRequest(env, fetcher, id, now) });
}

/**
 * Ce qui est parti, après l'envoi de `releaseTitle` : les saisons de son nom
 * (toutes celles de la demande si le nom ne dit rien), en plus de celles déjà
 * parties. Le nom s'ajoute aux précédents s'il ne les remplace pas.
 */
async function sentWith(env: Env, id: string, releaseTitle: string): Promise<{ release_title: string; sent_seasons: string | null }> {
  const row = await env.DB.prepare("SELECT media_type, status, release_title, sent_seasons FROM requests WHERE id = ?")
    .bind(id)
    .first<Pick<RequestRow, "media_type" | "status" | "release_title" | "sent_seasons">>();
  const wanted = row?.media_type === "tv" ? await wantedSeasons(env, id) : null;
  if (!row || !wanted) return { release_title: releaseTitle, sent_seasons: null };
  const before = sentSeasons(row, wanted);
  const added = releaseSeasons(releaseTitle) ?? wanted;
  const replaces = [...before].every((season) => added.includes(season));
  return {
    release_title: replaces || !row.release_title ? releaseTitle : `${row.release_title}${TITLE_SEPARATOR}${releaseTitle}`,
    sent_seasons: JSON.stringify([...new Set([...before, ...added])].sort((a, b) => a - b)),
  };
}

/** `POST …/start` `{release_title, torrent_hash?}` : envoyée à qBittorrent, donc « en cours ». */
async function start(request: Request, env: Env, fetcher: FetchLike, now: number, id: string): Promise<Response> {
  await requireAdmin(request, env, now);
  const body = await readJson(request);
  const releaseTitle = requiredString(body, "release_title", MAX_RELEASE_TITLE);
  const hash = optionalString(body, "torrent_hash", 40)?.toLowerCase();
  if (hash !== undefined && !/^[0-9a-f]{40}$/.test(hash)) throw new ApiError("invalid_request");
  // Renvoyer une autre release d'une demande en cours est permis (la
  // première ne venait pas, par exemple).
  return transition(
    env,
    fetcher,
    id,
    ["requested", "in_progress", "refused"],
    { status: "in_progress", refusal_reason: null, torrent_hash: hash ?? null, ...(await sentWith(env, id, releaseTitle)) },
    now,
  );
}

/** `POST …/refuse` `{reason?}` : refusée, avec un motif court facultatif, montré aux suiveurs. */
async function refuse(request: Request, env: Env, fetcher: FetchLike, now: number, id: string): Promise<Response> {
  await requireAdmin(request, env, now);
  const reason = optionalString(await readJson(request), "reason", MAX_REASON) ?? null;
  return transition(
    env,
    fetcher,
    id,
    ["requested", "in_progress"],
    { status: "refused", refusal_reason: reason, release_title: null, torrent_hash: null, sent_seasons: null },
    now,
  );
}

/**
 * `POST …/available` : déjà sur Plex (arrivé avant les webhooks, ou saison que
 * les webhooks n'ont pas vue). Personne n'est prévenu ; la release envoyée,
 * s'il y en a une, est gardée.
 */
async function available(request: Request, env: Env, fetcher: FetchLike, now: number, id: string): Promise<Response> {
  await requireAdmin(request, env, now);
  const result = await env.DB.prepare(
    `UPDATE requests SET status = 'available', refusal_reason = NULL, reopened_at = NULL, handled_at = ?1, updated_at = ?1, available_at = ?1
     WHERE id = ?2 AND status IN ('requested', 'in_progress', 'refused')`,
  )
    .bind(now, id)
    .run();
  if (result.meta.changes !== 1) {
    const exists = await env.DB.prepare("SELECT 1 FROM requests WHERE id = ?").bind(id).first();
    throw new ApiError(exists ? "conflict" : "not_found");
  }
  return json({ request: await oneRequest(env, fetcher, id, now) });
}

/** Entrées de watchlist qui font des demandes (les titres « Vu » n'en font pas). */
const PLEX_ITEMS = "(request_id IS NOT NULL OR (watched_at IS NULL AND user_id IN (SELECT id FROM users WHERE plex_mode = 1)))";

/**
 * `POST /v1/admin/requests/clear` `{confirm: true}` : vide la file (essais de
 * l'administrateur). Toutes les demandes partent, avec les watchlists des
 * comptes en mode Plex et les traces de notification. Les watchlists
 * personnelles des comptes libres, les titres marqués « Vu », les comptes, les
 * réglages et la bibliothèque Plex restent.
 * Rend `{requests, people}` : demandes supprimées, personnes concernées.
 */
async function clearRequests(request: Request, env: Env, now: number): Promise<Response> {
  await requireAdmin(request, env, now);
  if ((await readJson(request)).confirm !== true) throw new ApiError("invalid_request");
  const counts = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM requests) AS requests,
            (SELECT COUNT(DISTINCT user_id) FROM watchlist_items WHERE deleted_at IS NULL AND ${PLEX_ITEMS}) AS people`,
  ).first<{ requests: number; people: number }>();
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM watchlist_items WHERE ${PLEX_ITEMS}`),
    env.DB.prepare("DELETE FROM notified"),
    env.DB.prepare("DELETE FROM requests"),
  ]);
  return json({ requests: counts?.requests ?? 0, people: counts?.people ?? 0 });
}

/**
 * `POST …/reopen` : retour à « demandée » (annuler un refus, un envoi ou un
 * « disponible » posé par erreur). Personne n'est prévenu.
 */
async function reopen(request: Request, env: Env, fetcher: FetchLike, now: number, id: string): Promise<Response> {
  await requireAdmin(request, env, now);
  // La recherche automatique repart de zéro. Depuis « disponible », la lecture
  // de la bibliothèque Plex ne repasse pas la demande « disponible » d'elle-même.
  const result = await env.DB.prepare(
    `UPDATE requests SET reopened_at = CASE WHEN status = 'available' THEN ?1 ELSE reopened_at END,
       status = 'requested', refusal_reason = NULL, release_title = NULL, torrent_hash = NULL,
       handled_at = ?1, updated_at = ?1, ${RESET_SEARCH}
     WHERE id = ?2 AND status IN ('in_progress', 'refused', 'available')`,
  )
    .bind(now, id)
    .run();
  if (result.meta.changes !== 1) {
    const exists = await env.DB.prepare("SELECT 1 FROM requests WHERE id = ?").bind(id).first();
    throw new ApiError(exists ? "conflict" : "not_found");
  }
  return json({ request: await oneRequest(env, fetcher, id, now) });
}

// ── Réglages des serveurs ────────────────────────────────────────

const aad = settingsAad;

/** `GET /v1/admin/settings` : les réglages déchiffrés, ou `null` s'il n'y en a pas. */
async function getSettings(request: Request, env: Env, now: number): Promise<Response> {
  const user = await requireAdmin(request, env, now);
  const row = await env.DB.prepare("SELECT iv, ciphertext, updated_at FROM credentials WHERE user_id = ?")
    .bind(user.id)
    .first<{ iv: string; ciphertext: string; updated_at: number }>();
  if (!row) return json({ settings: null, updated_at: null });
  const settings = await decryptText(env, row.iv, row.ciphertext, aad(user.id));
  return json({ settings, updated_at: row.updated_at });
}

/** `PUT /v1/admin/settings` `{settings}` : texte opaque produit par le cœur, chiffré avant d'être gardé. */
async function putSettings(request: Request, env: Env, now: number): Promise<Response> {
  const user = await requireAdmin(request, env, now);
  const settings = requiredString(await readJson(request), "settings", MAX_SETTINGS);
  const sealed = await encryptText(env, settings, aad(user.id));
  await env.DB.prepare(
    `INSERT INTO credentials (user_id, iv, ciphertext, updated_at) VALUES (?, ?, ?, ?)
     ON CONFLICT (user_id) DO UPDATE SET iv = excluded.iv, ciphertext = excluded.ciphertext, updated_at = excluded.updated_at`,
  )
    .bind(user.id, sealed.iv, sealed.ciphertext, now)
    .run();
  // La clé Anthropic a peut-être changé : la recherche automatique retente.
  await env.DB.prepare("UPDATE automation SET assistant_status = NULL WHERE id = 1 AND assistant_status = 'auth_failed'").run();
  return json({ updated_at: now });
}

async function deleteSettings(request: Request, env: Env, now: number): Promise<Response> {
  const user = await requireAdmin(request, env, now);
  await env.DB.prepare("DELETE FROM credentials WHERE user_id = ?").bind(user.id).run();
  return noContent();
}

// ── Recommandation par Claude ────────────────────────────────────

function candidateOf(value: unknown): Candidate | null {
  if (typeof value !== "object" || value === null) return null;
  const v = value as Record<string, unknown>;
  if (typeof v.id !== "string" || typeof v.title !== "string") return null;
  const id = v.id.trim();
  const title = v.title.trim();
  if (!id || id.length > 64 || !title || title.length > 300) return null;
  const count = (x: unknown) => (typeof x === "number" && Number.isFinite(x) && x >= 0 ? x : undefined);
  return {
    id,
    title,
    size_bytes: count(v.size_bytes),
    seeders: count(v.seeders),
    indexer: typeof v.indexer === "string" ? v.indexer.trim().slice(0, 60) || undefined : undefined,
  };
}

/**
 * `POST /v1/admin/recommend` `{media_type, title, original_title?, year?, season?, releases}` :
 * la release que Claude recommande (`release_id`, ou `null` si aucune ne
 * convient) et sa raison, selon la clé et les règles des réglages chiffrés.
 */
async function recommendRelease(request: Request, env: Env, now: number, _push: PushSender, fetcher: FetchLike): Promise<Response> {
  const user = await requireAdmin(request, env, now);
  const body = await readJson(request);
  const mediaType = body.media_type;
  if (mediaType !== "movie" && mediaType !== "tv") throw new ApiError("invalid_request");
  const positive = (key: string) => {
    const value = body[key];
    if (value === undefined || value === null) return undefined;
    if (typeof value !== "number" || !Number.isInteger(value) || value < 0 || value > 10_000) {
      throw new ApiError("invalid_request");
    }
    return value;
  };
  const wanted: Wanted = {
    media_type: mediaType,
    title: requiredString(body, "title", 300),
    original_title: optionalString(body, "original_title", 300),
    year: positive("year"),
    season: positive("season"),
  };
  if (!Array.isArray(body.releases)) throw new ApiError("invalid_request");
  // Tolérant : une release illisible est ignorée.
  const candidates = body.releases.slice(0, MAX_CANDIDATES).flatMap((r) => candidateOf(r) ?? []);
  const settings = await loadSettings(env, user.id);
  if (!settings?.anthropicKey) throw new ApiError("assistant_not_configured");
  return json(await recommend(settings.anthropicKey, settings.rules, wanted, candidates, fetcher, aiMeter(env, "recommend", now)));
}

// ── Statistiques ─────────────────────────────────────────────────

/** `GET /v1/admin/stats` : chiffres de l'écran Statistiques (`stats.ts`). */
async function stats(request: Request, env: Env, now: number): Promise<Response> {
  const admin = await requireAdmin(request, env, now);
  return adminStats(env, admin.id, now);
}

// ── Tâches planifiées ────────────────────────────────────────────

/**
 * `GET /v1/admin/automation` : dernier passage de la recherche automatique
 * (échecs des sources vus depuis Cloudflare, état de Claude) et dernière
 * lecture de la bibliothèque Plex.
 */
async function automationStatus(request: Request, env: Env, now: number): Promise<Response> {
  await requireAdmin(request, env, now);
  const row = await env.DB.prepare(
    "SELECT searched_at, source_reports, assistant_status, plex_synced_at, plex_status, plex_items FROM automation WHERE id = 1",
  ).first<{
    searched_at: number | null;
    source_reports: string | null;
    assistant_status: string | null;
    plex_synced_at: number | null;
    plex_status: string | null;
    plex_items: number | null;
  }>();
  let sources: unknown = [];
  try {
    sources = row?.source_reports ? JSON.parse(row.source_reports) : [];
  } catch {
    sources = [];
  }
  return json({
    searched_at: row?.searched_at ?? null,
    sources,
    assistant_status: row?.assistant_status ?? null,
    plex_synced_at: row?.plex_synced_at ?? null,
    plex_status: row?.plex_status ?? null,
    plex_items: row?.plex_items ?? null,
  });
}

/**
 * `POST /v1/admin/plex/test` `{url, token}` : le Worker joint-il ce Plex ?
 * Rend `{sections}` (nombre de bibliothèques films et séries) ou l'erreur
 * `plex_unreachable` / `plex_auth_failed`.
 */
async function plexTest(request: Request, env: Env, now: number, _push: PushSender, fetcher: FetchLike): Promise<Response> {
  await requireAdmin(request, env, now);
  const body = await readJson(request);
  const url = requiredString(body, "url", 512);
  const token = requiredString(body, "token", 512);
  return json({ sections: await testPlex({ url, token }, fetcher) });
}

/** `GET /v1/admin/plex/accounts` : comptes du serveur Plex réglé dans Réglages (espace admin). */
async function plexAccountList(request: Request, env: Env, now: number, _push: PushSender, fetcher: FetchLike): Promise<Response> {
  const admin = await requireAdmin(request, env, now);
  return listPlexAccounts((await loadSettings(env, admin.id))?.plex ?? null, fetcher);
}

// ── Accès des comptes ────────────────────────────────────────────

interface MemberRow {
  id: string;
  role: string;
  display_name: string | null;
  /** `refused` : compte bloqué. */
  status: AccessStatus;
  /** Compte associé (mode Plex) : sa watchlist fait des demandes. */
  plex_mode: boolean;
  /** Adresse vérifiée d'Apple ou de Google (la plus ancienne), pour reconnaître la personne. */
  email: string | null;
  created_at: number;
  status_changed_at: number | null;
  /** Compte Plex relié par l'administrateur, pour les recommandations. */
  plex_account_id: number | null;
  plex_account_name: string | null;
  /** Fournisseurs de connexion (`apple`, `google`), dans l'ordre de liaison. */
  providers: string[];
  /** Dernière utilisation de l'app (session la plus récente). */
  last_seen_at: number | null;
  /** Plateformes des appareils inscrits aux notifications (`ios`, `android`). */
  platforms: string[];
  /** Titres de sa watchlist ; parmi eux, ceux déjà sur Plex et ceux en attente. */
  watchlist_count: number;
  available_count: number;
  waiting_count: number;
  /** Accord donné pour « Choisi pour toi ». */
  ai_consent: boolean;
  /** Derniers « Choisi pour toi » calculés. */
  picks_at: number | null;
}

type MemberQueryRow = Omit<MemberRow, "providers" | "platforms" | "ai_consent" | "plex_mode"> & {
  plex_mode: number;
  providers: string | null;
  platforms: string | null;
  ai_consent_at: number | null;
};

/** Liste SQL `a,b` en tableau, sans valeur vide. */
function splitList(value: string | null): string[] {
  return value ? value.split(",").filter((item) => item.length > 0) : [];
}

/** Lettres accentuées du français, ramenées à leur lettre de base pour la recherche. */
const FOLDED: ReadonlyArray<readonly [string, string]> = [
  ..."àâäÀÂÄ".split("").map((c) => [c, "a"] as const),
  ..."çÇ".split("").map((c) => [c, "c"] as const),
  ..."éèêëÉÈÊË".split("").map((c) => [c, "e"] as const),
  ..."îïÎÏ".split("").map((c) => [c, "i"] as const),
  ..."ôöÔÖ".split("").map((c) => [c, "o"] as const),
  ..."ùûüÙÛÜ".split("").map((c) => [c, "u"] as const),
  ..."ÿŸ".split("").map((c) => [c, "y"] as const),
  ..."œŒ".split("").map((c) => [c, "oe"] as const),
];

/**
 * Expression SQL : `column` en minuscules ASCII, accents du français retirés.
 * `lower()` de SQLite ne replie que l'ASCII (« élodie » ne trouvait pas
 * « Élodie ») ; `LIKE` et `GLOB` sont limités à 50 octets de motif sur D1.
 */
function foldedSql(column: string): string {
  return FOLDED.reduce((sql, [from, to]) => `replace(${sql}, '${from}', '${to}')`, `lower(${column})`);
}

/** La recherche `q`, repliée exactement comme [foldedSql] ; vide : pas de recherche. */
function memberQuery(raw: string): string {
  const query = raw.trim().normalize("NFC").slice(0, MAX_MEMBER_QUERY);
  const lower = query.replace(/[A-Z]/g, (c) => c.toLowerCase());
  return FOLDED.reduce((text, [from, to]) => text.split(from).join(to), lower);
}

/**
 * `GET /v1/admin/members` : les comptes (administrateur, mode Plex, puis
 * comptes libres ; les plus récents d'abord dans chaque groupe). Avec, pour la
 * fiche de chacun, son activité : connexions, dernière visite, appareils,
 * watchlist et « Choisi pour toi » (jamais les titres eux-mêmes). `q` ne garde
 * que les comptes dont le prénom ou une adresse contient ce texte.
 */
async function listMembers(request: Request, env: Env, now: number): Promise<Response> {
  await requireAdmin(request, env, now);
  const query = memberQuery(new URL(request.url).searchParams.get("q") ?? "");
  const rows = await env.DB.prepare(
    `SELECT u.id, u.role, u.display_name, u.status, u.plex_mode, u.created_at, u.status_changed_at,
       u.plex_account_id, u.plex_account_name, u.ai_consent_at,
       (SELECT i.email FROM identities i WHERE i.user_id = u.id AND i.email IS NOT NULL
        ORDER BY i.created_at LIMIT 1) AS email,
       (SELECT group_concat(provider) FROM (SELECT i.provider FROM identities i
        WHERE i.user_id = u.id ORDER BY i.created_at)) AS providers,
       (SELECT MAX(s.last_used_at) FROM sessions s WHERE s.user_id = u.id) AS last_seen_at,
       (SELECT group_concat(platform) FROM (SELECT DISTINCT d.platform FROM devices d
        WHERE d.user_id = u.id ORDER BY d.platform)) AS platforms,
       (SELECT COUNT(*) FROM watchlist_items w WHERE w.user_id = u.id AND w.deleted_at IS NULL) AS watchlist_count,
       (SELECT COUNT(*) FROM watchlist_items w JOIN requests r ON r.id = w.request_id
        WHERE w.user_id = u.id AND w.deleted_at IS NULL AND r.status = 'available') AS available_count,
       (SELECT COUNT(*) FROM watchlist_items w JOIN requests r ON r.id = w.request_id
        WHERE w.user_id = u.id AND w.deleted_at IS NULL AND r.status IN ('requested', 'in_progress')) AS waiting_count,
       (SELECT p.generated_at FROM picks p WHERE p.user_id = u.id) AS picks_at
     FROM users u
     WHERE ?1 = '' OR instr(${foldedSql("u.display_name")}, ?1) > 0
       OR EXISTS (SELECT 1 FROM identities i WHERE i.user_id = u.id AND instr(${foldedSql("i.email")}, ?1) > 0)
     ORDER BY (u.role = 'admin') DESC, u.plex_mode DESC, u.created_at DESC
     LIMIT ${MAX_MEMBERS}`,
  )
    .bind(query)
    .all<MemberQueryRow>();
  const members: MemberRow[] = rows.results.map(({ providers, platforms, ai_consent_at, plex_mode, ...row }) => ({
    ...row,
    plex_mode: plex_mode === 1,
    providers: splitList(providers),
    platforms: splitList(platforms),
    ai_consent: ai_consent_at !== null,
  }));
  return json({ members });
}

/**
 * `POST /v1/admin/members/{id}/approve` ou `…/refuse` : débloque ou bloque un
 * compte (abus). Un administrateur ne change pas d'état. Un blocage retire
 * aussi l'adresse du compte des adresses associées d'avance.
 */
async function decide(request: Request, env: Env, now: number, id: string, status: "active" | "refused"): Promise<Response> {
  await requireAdmin(request, env, now);
  const before = await env.DB.prepare("SELECT role, status FROM users WHERE id = ?")
    .bind(id)
    .first<{ role: string; status: AccessStatus }>();
  if (!before) throw new ApiError("not_found");
  if (before.role === "admin") throw new ApiError("conflict");
  if (before.status !== status) {
    await env.DB.prepare("UPDATE users SET status = ?, status_changed_at = ?, updated_at = ? WHERE id = ? AND role = 'member'")
      .bind(status, now, now, id)
      .run();
  }
  if (status === "refused") {
    // Sinon la personne supprimerait son compte puis se reconnecterait,
    // acceptée d'office par son adresse.
    await env.DB.prepare("DELETE FROM allowed_emails WHERE email IN (SELECT email FROM identities WHERE user_id = ? AND email IS NOT NULL)")
      .bind(id)
      .run();
  }
  return noContent();
}

/**
 * Passe ces comptes (membres, pas encore associés) en mode Plex : leur
 * watchlist entière devient des demandes. Rend le nombre d'entrées transformées.
 */
async function associate(env: Env, fetcher: FetchLike, userIds: string[], now: number): Promise<number> {
  let attached = 0;
  for (const id of userIds) {
    await env.DB.prepare("UPDATE users SET plex_mode = 1, updated_at = ? WHERE id = ? AND role = 'member' AND plex_mode = 0")
      .bind(now, id)
      .run();
    // Toujours, même si le compte était déjà associé : une association
    // interrompue se termine en la relançant.
    attached += await attachWatchlist(env, fetcher, id, now);
  }
  return attached;
}

/**
 * `POST /v1/admin/members/{id}/associate` : mode Plex pour ce compte ; sa
 * watchlist devient des demandes. Rend `{requests}`, le nombre d'entrées
 * transformées. `…/dissociate` : retour au compte libre ; le lien à un compte
 * Plex, l'historique et les choix gardés partent, la watchlist redevient
 * personnelle. Un administrateur reste en mode Plex (`409 conflict`).
 */
async function setPlexMode(
  request: Request,
  env: Env,
  now: number,
  fetcher: FetchLike,
  id: string,
  on: boolean,
): Promise<Response> {
  await requireAdmin(request, env, now);
  const user = await findUser(env, id);
  if (!user) throw new ApiError("not_found");
  if (user.role === "admin") throw new ApiError("conflict");
  if (on) return json({ requests: await associate(env, fetcher, [id], now) });
  if (user.plex_mode) {
    await env.DB.prepare(
      `UPDATE users SET plex_mode = 0, plex_account_id = NULL, plex_account_name = NULL, picks_checked_at = NULL, updated_at = ?
       WHERE id = ? AND role = 'member'`,
    )
      .bind(now, id)
      .run();
  }
  // Toujours, même déjà dissocié : une dissociation interrompue se termine en la relançant.
  await forgetHistory(env, id);
  await detachWatchlist(env, id, now);
  return noContent();
}

// ── Adresses associées d'avance ──────────────────────────────────

/** Adresse saisie, en minuscules ; `invalid_request` si elle n'en a pas la forme. */
function emailOf(body: Record<string, unknown>): string {
  const email = requiredString(body, "email", 254).toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new ApiError("invalid_request");
  return email;
}

/** `GET /v1/admin/allowed-emails` */
async function listAllowedEmails(request: Request, env: Env, now: number): Promise<Response> {
  await requireAdmin(request, env, now);
  const rows = await env.DB.prepare(
    `SELECT email, created_at FROM allowed_emails ORDER BY created_at DESC LIMIT ${MAX_ALLOWED_EMAILS}`,
  ).all();
  return json({ emails: rows.results });
}

/**
 * `POST /v1/admin/allowed-emails` `{email}` : le compte qui se connectera avec
 * cette adresse vérifiée sera en mode Plex d'emblée. Un compte libre (actif)
 * qui a déjà cette adresse est associé tout de suite. Rend `{email, approved}`,
 * `approved` : comptes associés à l'instant.
 */
async function allowEmail(request: Request, env: Env, now: number, _push: PushSender, fetcher: FetchLike): Promise<Response> {
  await requireAdmin(request, env, now);
  const email = emailOf(await readJson(request));
  const free = await env.DB.prepare(
    `SELECT DISTINCT u.id FROM users u JOIN identities i ON i.user_id = u.id
     WHERE i.email = ? AND u.status = 'active' AND u.role = 'member' AND u.plex_mode = 0`,
  )
    .bind(email)
    .all<{ id: string }>();
  const ids = free.results.map((row) => row.id);
  await env.DB.prepare("INSERT OR IGNORE INTO allowed_emails (email, created_at) VALUES (?, ?)").bind(email, now).run();
  await associate(env, fetcher, ids, now);
  return json({ email, approved: ids.length }, 201);
}

/** `DELETE /v1/admin/allowed-emails` `{email}` : les comptes déjà associés le restent. */
async function removeAllowedEmail(request: Request, env: Env, now: number): Promise<Response> {
  await requireAdmin(request, env, now);
  const email = emailOf(await readJson(request));
  await env.DB.prepare("DELETE FROM allowed_emails WHERE email = ?").bind(email).run();
  return noContent();
}

// ── Aiguillage ───────────────────────────────────────────────────

type AdminHandler = (request: Request, env: Env, now: number, push: PushSender, fetcher: FetchLike) => Promise<Response>;

/** Identifiant tel que le Worker les crée (UUID). */
const ID = "([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})";
/** Un compte : un UUID, ou le compte de démonstration, dont l'identifiant est fixe. */
const MEMBER_ID = `(${ID.slice(1, -1)}|${DEMO_USER_ID})`;
const REQUEST_ACTION = new RegExp(`^/v1/admin/requests/${ID}/(start|refuse|reopen|available)$`);
const MEMBER_PLEX = new RegExp(`^/v1/admin/members/${MEMBER_ID}/plex$`);
const MEMBER_ACTION = new RegExp(`^/v1/admin/members/${MEMBER_ID}/(approve|refuse|associate|dissociate)$`);

/** Route `/v1/admin/…` ; `undefined` si la méthode ou le chemin n'existe pas. */
export function adminHandler(method: string, pathname: string): AdminHandler | undefined {
  if (pathname === "/v1/admin/requests") return method === "GET" ? listRequests : undefined;
  if (pathname === "/v1/admin/requests/clear") return method === "POST" ? clearRequests : undefined;
  if (pathname === "/v1/admin/settings") {
    if (method === "GET") return getSettings;
    if (method === "PUT") return putSettings;
    if (method === "DELETE") return deleteSettings;
    return undefined;
  }
  if (pathname === "/v1/admin/members") return method === "GET" ? listMembers : undefined;
  if (pathname === "/v1/admin/recommend") return method === "POST" ? recommendRelease : undefined;
  if (pathname === "/v1/admin/automation") return method === "GET" ? automationStatus : undefined;
  if (pathname === "/v1/admin/stats") return method === "GET" ? stats : undefined;
  if (pathname === "/v1/admin/plex/test") return method === "POST" ? plexTest : undefined;
  if (pathname === "/v1/admin/plex/accounts") return method === "GET" ? plexAccountList : undefined;
  const plexLink = MEMBER_PLEX.exec(pathname)?.[1];
  if (plexLink) {
    if (method === "PUT") {
      return async (request, env, now) => {
        await requireAdmin(request, env, now);
        // L'historique Plex ne sert qu'à un compte en mode Plex.
        const user = await findUser(env, plexLink);
        if (user && !user.plex_mode) throw new ApiError("conflict");
        return linkPlexAccount(request, env, plexLink);
      };
    }
    if (method === "DELETE") {
      return async (request, env, now) => {
        await requireAdmin(request, env, now);
        return unlinkPlexAccount(env, plexLink);
      };
    }
    return undefined;
  }
  if (pathname === "/v1/admin/allowed-emails") {
    if (method === "GET") return listAllowedEmails;
    if (method === "POST") return allowEmail;
    if (method === "DELETE") return removeAllowedEmail;
    return undefined;
  }
  const action = REQUEST_ACTION.exec(pathname);
  if (action?.[1] && action[2] && method === "POST") {
    const id = action[1];
    const handlers = { start, refuse, reopen, available } as const;
    const handler = handlers[action[2] as keyof typeof handlers];
    return (request, env, now, _push, fetcher) => handler(request, env, fetcher, now, id);
  }
  const member = MEMBER_ACTION.exec(pathname);
  if (member?.[1] && member[2] && method === "POST") {
    const id = member[1];
    const action = member[2];
    if (action === "associate" || action === "dissociate") {
      return (request, env, now, _push, fetcher) => setPlexMode(request, env, now, fetcher, id, action === "associate");
    }
    const status = action === "approve" ? "active" : "refused";
    return (request, env, now) => decide(request, env, now, id, status);
  }
  return undefined;
}
