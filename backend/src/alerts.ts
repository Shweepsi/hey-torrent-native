/**
 * Notifications des comptes libres (sans Plex), d'après les fiches TMDB :
 *
 * - un titre « à voir » de leur watchlist arrive en streaming en France
 *   (abonnement, gratuit ou avec publicité) : `push_streaming` ;
 * - une série de leur watchlist, « Vu » compris, sort une nouvelle saison :
 *   `push_new_season`.
 *
 * Chaque titre suivi a une ligne dans `title_alerts` (migration 0015), son
 * dernier état connu, partagée par tous ceux qui le suivent. Le premier
 * passage ne fait que le noter ; une push part quand il change. Les fiches
 * viennent du cache du relais TMDB (un jour) : rien de plus n'est demandé à
 * TMDB que ce que l'app lit déjà.
 */
import type { FetchLike } from "./apple";
import { devicesOfUsers, pushTo } from "./availability";
import { tmdbDetail } from "./discover";
import type { Env } from "./env";
import type { PushMessage, PushSender } from "./push";
import { WATCH_REGION } from "./tmdb";
import type { MediaType } from "./watchlist";

/** Un titre suivi est relu au plus toutes les 12 heures. */
export const ALERT_INTERVAL = 12 * 3600;
/** Titres relus au plus par passage horaire (les plus anciennement relus d'abord). */
export const MAX_ALERTS_PER_RUN = 40;
/** Un titre qui quitte le streaming puis y revient n'est annoncé qu'une fois par mois. */
export const STREAMING_REPEAT = 30 * 86_400;
/** Offres « Où regarder » qui comptent comme du streaming. */
const STREAMING_OFFERS = ["flatrate", "free", "ads"] as const;
const MAX_PROVIDER_NAME = 60;

interface DueTitle {
  media_type: MediaType;
  tmdb_id: number;
  title: string | null;
  /** Dernier état connu ; `null` : jamais relu. */
  streaming: number | null;
  last_season: number | null;
  streaming_notified_at: number | null;
}

/** Ce que dit la fiche aujourd'hui. */
export interface TitleState {
  /** Première plateforme de streaming en France ; `null` : aucune. */
  provider: string | null;
  /** Série : dernière saison dont un épisode est sorti ; `null` : aucune, ou film. */
  lastSeason: number | null;
}

function object(value: unknown): Record<string, unknown> | null {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Record<string, unknown>) : null;
}

/** Lit l'état d'une fiche TMDB ; une offre ou une saison illisible est ignorée. */
export function titleState(root: Record<string, unknown>, mediaType: MediaType): TitleState {
  const france = object(object(object(root["watch/providers"])?.results)?.[WATCH_REGION]);
  let provider: { name: string; priority: number } | null = null;
  for (const offer of STREAMING_OFFERS) {
    const entries = france?.[offer];
    if (!Array.isArray(entries)) continue;
    for (const entry of entries as unknown[]) {
      const name = object(entry)?.provider_name;
      if (typeof name !== "string" || !name.trim()) continue;
      const raw = object(entry)?.display_priority;
      const priority = typeof raw === "number" && Number.isFinite(raw) ? raw : Number.MAX_SAFE_INTEGER;
      if (!provider || priority < provider.priority) provider = { name: name.trim().slice(0, MAX_PROVIDER_NAME), priority };
    }
    // L'abonnement d'abord : une offre gratuite ne passe devant que sans abonnement.
    if (provider) break;
  }
  const season = mediaType === "tv" ? object(root.last_episode_to_air)?.season_number : undefined;
  const lastSeason = typeof season === "number" && Number.isInteger(season) && season >= 1 ? season : null;
  return { provider: provider?.name ?? null, lastSeason };
}

function displayTitle(root: Record<string, unknown>, stored: string | null): string {
  const name = root.title ?? root.name;
  return typeof name === "string" && name.trim() ? name.trim().slice(0, 300) : (stored ?? "");
}

/** Comptes libres actifs qui suivent ce titre, et s'ils l'ont marqué « Vu ». */
async function followers(env: Env, title: DueTitle): Promise<{ user_id: string; watched: number }[]> {
  const { results } = await env.DB.prepare(
    `SELECT w.user_id, w.watched_at IS NOT NULL AS watched
     FROM watchlist_items w JOIN users u ON u.id = w.user_id
     WHERE w.media_type = ? AND w.tmdb_id = ? AND w.deleted_at IS NULL AND u.plex_mode = 0 AND u.status = 'active'`,
  )
    .bind(title.media_type, title.tmdb_id)
    .all<{ user_id: string; watched: number }>();
  return results;
}

async function notify(env: Env, sender: PushSender, userIds: string[], push: PushMessage, now: number): Promise<void> {
  if (userIds.length === 0) return;
  await pushTo(env, sender, await devicesOfUsers(env, userIds, now), push);
}

/** Relit un titre, prévient qui le suit si son état a changé, et note le nouvel état. */
async function checkTitle(env: Env, fetcher: FetchLike, sender: PushSender, title: DueTitle, now: number): Promise<void> {
  const root = await tmdbDetail(env, fetcher, title.media_type, title.tmdb_id, now);
  if (!root) {
    // TMDB en échec : l'état connu reste, nouvel essai au prochain intervalle.
    await env.DB.prepare("UPDATE title_alerts SET checked_at = ? WHERE media_type = ? AND tmdb_id = ?")
      .bind(now, title.media_type, title.tmdb_id)
      .run();
    return;
  }
  const state = titleState(root, title.media_type);
  const known = title.streaming !== null;
  const recentlyTold = title.streaming_notified_at !== null && title.streaming_notified_at > now - STREAMING_REPEAT;
  const provider = known && title.streaming === 0 && !recentlyTold ? state.provider : null;
  const season = known && state.lastSeason !== null && state.lastSeason > (title.last_season ?? 0) ? state.lastSeason : null;

  if (provider !== null || season !== null) {
    const people = await followers(env, title);
    const base = {
      title: displayTitle(root, title.title),
      collapseKey: `${title.media_type}-${title.tmdb_id}`,
      mediaType: title.media_type,
      tmdbId: title.tmdb_id,
    };
    // Une seule push par personne : le streaming pour qui n'a pas encore vu
    // le titre, la nouvelle saison pour les autres.
    const toStream = provider === null ? [] : people.filter((p) => p.watched === 0).map((p) => p.user_id);
    if (provider !== null) {
      await notify(env, sender, toStream, { ...base, bodyKey: "push_streaming", bodyArgs: [provider] }, now);
    }
    if (season !== null) {
      const told = new Set(toStream);
      const toSeason = people.map((p) => p.user_id).filter((id) => !told.has(id));
      await notify(env, sender, toSeason, { ...base, bodyKey: "push_new_season", bodyArgs: [String(season)] }, now);
    }
  }

  // La saison la plus haute vue reste : une fiche corrigée à la baisse ne
  // relancera pas la même push plus tard.
  await env.DB.prepare(
    `INSERT INTO title_alerts (media_type, tmdb_id, streaming, last_season, checked_at, streaming_notified_at)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6)
     ON CONFLICT (media_type, tmdb_id) DO UPDATE SET
       streaming = excluded.streaming,
       last_season = CASE WHEN excluded.last_season IS NULL THEN title_alerts.last_season
         ELSE MAX(excluded.last_season, COALESCE(title_alerts.last_season, 0)) END,
       checked_at = excluded.checked_at,
       streaming_notified_at = COALESCE(excluded.streaming_notified_at, title_alerts.streaming_notified_at)`,
  )
    .bind(title.media_type, title.tmdb_id, state.provider ? 1 : 0, state.lastSeason, now, provider !== null ? now : null)
    .run();
}

/**
 * Passage horaire : au plus `MAX_ALERTS_PER_RUN` titres suivis par des comptes
 * libres actifs et pas relus depuis `ALERT_INTERVAL`, les jamais relus
 * d'abord. Un film déjà vu de tous ses suiveurs n'a plus rien à annoncer : il
 * n'est plus relu. Un titre en échec n'arrête pas le passage.
 */
export async function alertsDue(env: Env, fetcher: FetchLike, sender: PushSender, now: number): Promise<void> {
  // Titres que plus aucun compte libre ne suit (ou film vu de tous) : leur
  // état oublié, un nouvel ajout (ou un « à voir ») repart d'un état relu,
  // sans annoncer ce qui est sorti entre-temps.
  await env.DB.prepare(
    `DELETE FROM title_alerts WHERE NOT EXISTS (
       SELECT 1 FROM watchlist_items w JOIN users u ON u.id = w.user_id
       WHERE w.media_type = title_alerts.media_type AND w.tmdb_id = title_alerts.tmdb_id
         AND w.deleted_at IS NULL AND u.plex_mode = 0 AND u.status = 'active'
         AND (w.media_type = 'tv' OR w.watched_at IS NULL))`,
  ).run();
  const { results: due } = await env.DB.prepare(
    `SELECT w.media_type, w.tmdb_id, MAX(w.title) AS title, a.streaming, a.last_season, a.streaming_notified_at
     FROM watchlist_items w
     JOIN users u ON u.id = w.user_id
     LEFT JOIN title_alerts a ON a.media_type = w.media_type AND a.tmdb_id = w.tmdb_id
     WHERE w.deleted_at IS NULL AND u.plex_mode = 0 AND u.status = 'active'
       AND (w.media_type = 'tv' OR w.watched_at IS NULL)
       AND (a.checked_at IS NULL OR a.checked_at <= ?1)
     GROUP BY w.media_type, w.tmdb_id
     ORDER BY a.checked_at IS NOT NULL, a.checked_at
     LIMIT ?2`,
  )
    .bind(now - ALERT_INTERVAL, MAX_ALERTS_PER_RUN)
    .all<DueTitle>();
  for (const title of due) {
    try {
      await checkTitle(env, fetcher, sender, title, now);
    } catch (error) {
      console.warn("title alert skipped", error instanceof Error ? error.name : typeof error);
    }
  }
}
