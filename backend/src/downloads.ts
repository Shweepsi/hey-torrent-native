/**
 * Suivi des envois : chaque heure, les torrents des demandes « en cours » sont
 * relus dans qBittorrent, pour qu'un téléchargement bloqué, supprimé, ou fini
 * mais jamais arrivé sur Plex ne laisse pas la demande « en cours » sans que
 * personne ne le sache. Un problème prévient l'administrateur une fois.
 *
 * Aucun nom de release n'est journalisé.
 */
import { adminIds } from "./accounts";
import type { WorkerSettings } from "./adminsettings";
import type { FetchLike } from "./apple";
import { devicesOfUsers, pushTo } from "./availability";
import type { Env } from "./env";
import type { PushSender } from "./push";
import { QbitSession, type QbitTorrent } from "./qbittorrent";
import { releaseSeasons } from "./releaseseasons";
import { seasonProgress, wantedSeasons } from "./seasons";
import type { MediaType } from "./watchlist";

/** Sans avancer depuis ce délai, un téléchargement est bloqué. */
export const STUCK_AFTER = 24 * 3600;
/** Fini depuis ce délai sans arriver sur Plex (relu toutes les 6 h) : à vérifier. */
export const ABSENT_AFTER = 12 * 3600;

export type DownloadState = "downloading" | "stuck" | "done" | "gone";

interface DownloadColumns {
  download_state: DownloadState | null;
  download_progress: number | null;
  download_since: number | null;
}

/** Erreurs de qBittorrent : bloqué tout de suite. */
const FAILED = new Set(["error", "missingFiles"]);
/** Arrêté exprès ou en attente de son tour : n'avance pas, mais n'est pas bloqué. */
const WAITING = new Set(["pausedDL", "stoppedDL", "queuedDL", "checkingDL", "checkingUP", "checkingResumeData", "allocating", "moving"]);

/** Un seul torrent par contenu (film, mêmes saisons) : le dernier envoyé remplace les autres. */
function latest(torrents: QbitTorrent[], mediaType: MediaType): QbitTorrent[] {
  const kept = new Map<string, QbitTorrent>();
  for (const torrent of [...torrents].sort((a, b) => a.addedAt - b.addedAt)) {
    const seasons = mediaType === "tv" ? releaseSeasons(torrent.name) : null;
    // Un épisode seul (aucune saison entière) ne remplace pas un autre épisode.
    kept.set(seasons?.length === 0 ? torrent.name : JSON.stringify(seasons), torrent);
  }
  return [...kept.values()];
}

/** Nouvel état d'une demande ; `null` : rien à noter (torrent jamais vu). */
function nextDownload(before: DownloadColumns, torrents: QbitTorrent[], mediaType: MediaType, now: number): DownloadColumns | null {
  const current = latest(torrents, mediaType);
  if (current.length === 0) {
    // Fini puis retiré de qBittorrent : c'est normal. Jamais vu : on ne devine rien.
    if (before.download_state !== "downloading" && before.download_state !== "stuck") return null;
    return { download_state: "gone", download_progress: before.download_progress, download_since: now };
  }
  const size = current.reduce((sum, t) => sum + t.size, 0);
  const progress = size > 0 ? current.reduce((sum, t) => sum + t.progress * t.size, 0) / size : Math.min(...current.map((t) => t.progress));
  const failed = current.some((t) => FAILED.has(t.state));
  const done = !failed && current.every((t) => t.progress >= 1);
  const moved = before.download_since === null || before.download_state === "gone" || progress !== before.download_progress;
  const since = moved ? now : (before.download_since ?? now);
  const idle = current.filter((t) => t.progress < 1).every((t) => WAITING.has(t.state));
  let state: DownloadState = "downloading";
  if (done) state = "done";
  else if (failed || (!idle && now - since >= STUCK_AFTER)) state = "stuck";
  return { download_state: state, download_progress: progress, download_since: since };
}

interface TrackedRow extends DownloadColumns {
  id: string;
  media_type: MediaType;
  tmdb_id: number;
  status: string;
  release_title: string | null;
  sent_seasons: string | null;
  download_alerted_at: number | null;
}

/** Ce qui est parti manque encore sur Plex ; `null` : TMDB ne répond pas. */
async function awaited(env: Env, fetcher: FetchLike, row: TrackedRow, now: number): Promise<boolean | null> {
  if (row.media_type === "movie") return true;
  const wanted = await wantedSeasons(env, row.id);
  if (!wanted) return null;
  const progress = await seasonProgress(env, fetcher, row.tmdb_id, row, wanted, now);
  return progress && progress.downloading.length > 0;
}

export async function trackDownloads(env: Env, fetcher: FetchLike, sender: PushSender, settings: WorkerSettings, now: number): Promise<void> {
  if (!settings.qbit) return;
  const { results } = await env.DB.prepare(
    `SELECT id, media_type, tmdb_id, status, release_title, sent_seasons,
       download_state, download_progress, download_since, download_alerted_at
     FROM requests WHERE status = 'in_progress'`,
  ).all<TrackedRow>();
  if (results.length === 0) return;
  const torrents = await new QbitSession(fetcher, settings.qbit).torrents();
  // qBittorrent injoignable : les derniers états connus restent.
  if (typeof torrents === "string") return;
  const byRequest = new Map<string, QbitTorrent[]>();
  for (const torrent of torrents) {
    if (torrent.requestId) byRequest.set(torrent.requestId, [...(byRequest.get(torrent.requestId) ?? []), torrent]);
  }
  const updates: D1PreparedStatement[] = [];
  let alerts = 0;
  for (const row of results) {
    const next = nextDownload(row, byRequest.get(row.id) ?? [], row.media_type, now) ?? row;
    // Le même problème n'est signalé qu'une fois ; arrivé sur Plex entre-temps, il n'existe plus.
    const known = next.download_state === row.download_state ? row.download_alerted_at : null;
    const late = next.download_state === "done" && now - (next.download_since ?? now) >= ABSENT_AFTER;
    let alertedAt: number | null = null;
    if (next.download_state === "stuck" || next.download_state === "gone" || late) {
      const missing = await awaited(env, fetcher, row, now);
      if (missing === null) alertedAt = known;
      else if (missing) alertedAt = known ?? now;
    }
    if (alertedAt !== null && known === null) alerts += 1;
    updates.push(
      env.DB.prepare(
        `UPDATE requests SET download_state = ?1, download_progress = ?2, download_since = ?3, download_alerted_at = ?4
         WHERE id = ?5 AND status = 'in_progress'`,
      ).bind(next.download_state, next.download_progress, next.download_since, alertedAt, row.id),
    );
  }
  await env.DB.batch(updates);
  if (alerts === 0) return;
  await pushTo(env, sender, await devicesOfUsers(env, await adminIds(env), now), {
    title: "HeyWatchlist",
    bodyKey: "push_downloads_stuck",
    bodyArgs: [String(alerts)],
    collapseKey: "downloads-stuck",
    mediaType: "movie",
    tmdbId: 0,
  });
}
