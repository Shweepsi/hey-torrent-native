/**
 * `GET /v1/admin/stats` : les chiffres de l'écran Statistiques, calculés à la
 * demande depuis ce que le Worker garde déjà (comptes, demandes, watchlists).
 * Des nombres et des titres de films, jamais de nom ni d'adresse.
 */
import { loadSettings } from "./adminsettings";
import { monthOf } from "./aiusage";
import type { Env } from "./env";
import { json } from "./http";
import { serviceStates } from "./monitoring";

const DAY = 86_400;
/** Période courte de l'écran. */
export const PERIOD_DAYS = 30;
/** Une demande sans release attend « longtemps » au-delà (même seuil que l'alerte). */
export const LONG_WAIT = 21 * DAY;
/** Titres du classement. */
export const TOP_TITLES = 10;
/** Délais lus au plus pour la médiane. */
const MAX_DELAYS = 5_000;

interface TopRow {
  media_type: string;
  tmdb_id: number;
  title: string;
  year: number | null;
  poster_path: string | null;
  status: string;
  followers: number;
}

/** Médiane d'une liste triée ; `null` si vide. */
export function median(sorted: number[]): number | null {
  if (sorted.length === 0) return null;
  const middle = Math.floor(sorted.length / 2);
  const high = sorted[middle] ?? 0;
  return sorted.length % 2 === 1 ? high : Math.round(((sorted[middle - 1] ?? high) + high) / 2);
}

/** Demandes depuis `since` (0 : depuis le début). */
async function period(env: Env, since: number) {
  const [counts, delays, top] = await Promise.all([
    env.DB.prepare(
      `SELECT
         (SELECT COUNT(*) FROM requests WHERE created_at >= ?1) AS added,
         (SELECT COUNT(*) FROM requests WHERE created_at >= ?1 AND media_type = 'movie') AS added_movies,
         (SELECT COUNT(*) FROM requests WHERE created_at >= ?1 AND media_type = 'tv') AS added_series,
         (SELECT COUNT(*) FROM requests WHERE status = 'available' AND available_at >= ?1) AS available,
         (SELECT COUNT(*) FROM requests WHERE status = 'refused' AND updated_at >= ?1) AS refused`,
    )
      .bind(since)
      .first<{ added: number; added_movies: number; added_series: number; available: number; refused: number }>(),
    env.DB.prepare(
      `SELECT available_at - created_at AS delay FROM requests
       WHERE status = 'available' AND available_at >= ?1 AND available_at >= created_at
       ORDER BY delay LIMIT ${MAX_DELAYS}`,
    )
      .bind(since)
      .all<{ delay: number }>(),
    // Les plus suivis : personnes qui ont ajouté le titre pendant la période.
    env.DB.prepare(
      `SELECT r.media_type, r.tmdb_id, r.title, r.year, r.poster_path, r.status, COUNT(*) AS followers
       FROM watchlist_items w JOIN requests r ON r.id = w.request_id
       WHERE w.deleted_at IS NULL AND w.added_at >= ?1
       GROUP BY r.id ORDER BY followers DESC, MAX(w.added_at) DESC LIMIT ${TOP_TITLES}`,
    )
      .bind(since)
      .all<TopRow>(),
  ]);
  return {
    added: counts?.added ?? 0,
    added_movies: counts?.added_movies ?? 0,
    added_series: counts?.added_series ?? 0,
    available: counts?.available ?? 0,
    refused: counts?.refused ?? 0,
    median_delay: median(delays.results.map((r) => r.delay)),
    top: top.results,
  };
}

export async function adminStats(env: Env, adminId: string, now: number): Promise<Response> {
  const [circle, queue, ai, last30, allTime, services] = await Promise.all([
    env.DB.prepare(
      `SELECT
         (SELECT COUNT(*) FROM users WHERE status = 'active') AS members,
         (SELECT COUNT(*) FROM users WHERE status = 'active' AND plex_mode = 1) AS associated,
         (SELECT COUNT(*) FROM users WHERE status = 'active' AND plex_mode = 0) AS free,
         (SELECT COUNT(*) FROM users WHERE status = 'active' AND created_at >= ?2) AS new_30_days,
         (SELECT COUNT(DISTINCT s.user_id) FROM sessions s JOIN users u ON u.id = s.user_id
          WHERE u.status = 'active' AND s.last_used_at >= ?1) AS active_7_days,
         (SELECT COUNT(DISTINCT s.user_id) FROM sessions s JOIN users u ON u.id = s.user_id
          WHERE u.status = 'active' AND s.last_used_at >= ?2) AS active_30_days,
         (SELECT COUNT(DISTINCT d.user_id) FROM devices d JOIN users u ON u.id = d.user_id
          WHERE u.status = 'active' AND d.platform = 'android') AS android,
         (SELECT COUNT(DISTINCT d.user_id) FROM devices d JOIN users u ON u.id = d.user_id
          WHERE u.status = 'active' AND d.platform = 'ios') AS ios`,
    )
      .bind(now - 7 * DAY, now - PERIOD_DAYS * DAY)
      .first(),
    env.DB.prepare(
      `SELECT
         (SELECT COUNT(*) FROM requests WHERE status = 'requested') AS waiting,
         (SELECT COUNT(*) FROM requests WHERE status = 'in_progress') AS in_progress,
         (SELECT COUNT(*) FROM requests WHERE status = 'requested' AND candidate_title IS NULL
          AND COALESCE(waiting_since, created_at) <= ?1) AS waiting_long,
         (SELECT COUNT(*) FROM requests WHERE status = 'requested' AND candidate_title IS NULL
          AND auto_attempts > 0) AS without_release,
         (SELECT COUNT(*) FROM requests WHERE status = 'requested' AND auto_failed = 1) AS search_failed`,
    )
      .bind(now - LONG_WAIT)
      .first(),
    env.DB.prepare("SELECT kind, calls, cost_micros FROM ai_usage WHERE month = ? ORDER BY kind")
      .bind(monthOf(now))
      .all<{ kind: string; calls: number; cost_micros: number }>(),
    period(env, now - PERIOD_DAYS * DAY),
    period(env, 0),
    loadSettings(env, adminId).then((settings) => serviceStates(env, settings, now)),
  ]);
  return json({
    generated_at: now,
    circle,
    queue,
    periods: { last_30_days: last30, all_time: allTime },
    ai: {
      month: monthOf(now),
      cost_micros: ai.results.reduce((sum, r) => sum + r.cost_micros, 0),
      calls: ai.results.reduce((sum, r) => sum + r.calls, 0),
      by_use: ai.results,
    },
    services,
  });
}
