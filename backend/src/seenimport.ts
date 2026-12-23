/**
 * Import de l'historique Plex en « Vu » (2026-12-02), pour les comptes en mode
 * Plex dont l'administrateur a relié un compte Plex (`history.ts`).
 *
 * Passage horaire : parmi les titres « vus en entier » de `plex_history`
 * (`seen_all` : un film de l'historique, une série dont tous les épisodes
 * présents sur Plex sont lus), ceux que la watchlist du compte ne dit pas déjà
 * « Vu » passent en « Vu » (`importSeen`), avec la date de la lecture. Une
 * série dont la personne veut des saisons attend que ces saisons soient vues. Rien
 * n'est remis en cause ensuite : un titre que la personne a retiré de sa
 * watchlist (même « Vu ») n'y revient jamais par l'import. Rien ne part chez
 * Anthropic : l'import ne dépend pas de l'accord pour l'IA.
 *
 * TMDB est lu par le cache du Worker : au plus `MAX_IMPORTS_PER_RUN` titres
 * par passage (la première lecture d'un gros historique s'étale sur quelques
 * heures). Aucun titre n'est journalisé.
 */
import type { FetchLike } from "./apple";
import type { Env } from "./env";
import { ApiError } from "./http";
import { importSeen, type MediaType } from "./watchlist";

/** Titres importés au plus par passage, tous comptes confondus. */
export const MAX_IMPORTS_PER_RUN = 40;
/** Après un titre laissé de côté (`retryLater`), pas de nouvel essai avant 24 h. */
export const IMPORT_RETRY = 86_400;
/** Échecs de TMDB d'affilée (service en panne) qui arrêtent le passage. */
const MAX_FAILURES = 3;

interface Candidate {
  user_id: string;
  media_type: MediaType;
  tmdb_id: number;
  viewed_at: number;
}

/**
 * Titres vus à importer : sans entrée « Vu » dans la watchlist et jamais
 * retirés par la personne. Une série dont elle a marqué des saisons vues est
 * candidate aussi : le reste a pu être lu sur Plex. Les plus récents d'abord.
 */
const CANDIDATES = `
  SELECT h.user_id, h.media_type, h.tmdb_id, h.viewed_at
  FROM plex_history h
  JOIN users u ON u.id = h.user_id AND u.status = 'active' AND u.plex_account_id IS NOT NULL
  WHERE (h.seen_all = 1 OR EXISTS (
      SELECT 1 FROM watchlist_items s
      WHERE s.user_id = h.user_id AND s.media_type = 'tv' AND h.media_type = 'tv' AND s.tmdb_id = h.tmdb_id
        AND s.seasons IS NOT NULL AND s.seen_seasons IS NOT NULL AND s.deleted_at IS NULL
    ))
    AND (h.import_tried_at IS NULL OR h.import_tried_at <= ?1)
    AND NOT EXISTS (
      SELECT 1 FROM watchlist_items w
      WHERE w.user_id = h.user_id AND w.media_type = h.media_type AND w.tmdb_id = h.tmdb_id
        AND (w.deleted_at IS NOT NULL OR w.watched_at IS NOT NULL)
    )
  ORDER BY h.viewed_at DESC
  LIMIT ?2`;

/**
 * Titre inconnu de TMDB, ou série dont une saison voulue n'est pas vue : pas de
 * nouvel essai avant 24 h, ou avant une nouvelle lecture (`syncHistory`), pour
 * laisser la place aux autres titres.
 */
async function retryLater(env: Env, candidate: Candidate, now: number): Promise<void> {
  await env.DB.prepare("UPDATE plex_history SET import_tried_at = ? WHERE user_id = ? AND media_type = ? AND tmdb_id = ?")
    .bind(now, candidate.user_id, candidate.media_type, candidate.tmdb_id)
    .run();
}

export async function seenImportDue(env: Env, fetcher: FetchLike, now: number): Promise<void> {
  const { results } = await env.DB.prepare(CANDIDATES).bind(now - IMPORT_RETRY, MAX_IMPORTS_PER_RUN).all<Candidate>();
  let failures = 0;
  for (const candidate of results) {
    try {
      const imported = await importSeen(env, fetcher, candidate.user_id, candidate.media_type, candidate.tmdb_id, candidate.viewed_at, now);
      failures = 0;
      if (!imported) await retryLater(env, candidate, now);
    } catch (error) {
      if (error instanceof ApiError && error.code === "not_found") {
        await retryLater(env, candidate, now);
        continue;
      }
      console.warn("seen import failed", error instanceof Error ? error.name : typeof error);
      failures += 1;
      if (failures >= MAX_FAILURES) return;
    }
  }
}
