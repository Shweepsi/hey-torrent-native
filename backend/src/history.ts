/**
 * Historique Plex des invités et choix de Claude.
 *
 * - L'administrateur relie un compte de l'app à un compte Plex de son serveur,
 *   choisi dans la liste (`GET /v1/admin/plex/accounts`,
 *   `PUT` / `DELETE /v1/admin/members/{id}/plex`). L'invité ne donne aucun
 *   identifiant Plex.
 * - Après chaque lecture de la bibliothèque (toutes les 6 h), le Worker lit
 *   l'historique des comptes reliés avec le jeton de l'administrateur et le
 *   garde ramené à des identifiants TMDB (`plex_history`). Il sert sans IA à
 *   « Pour toi » (`discover.ts`) : titres déjà vus écartés, derniers titres vus
 *   comme graines. Il sert aussi à marquer « Vu » (`seenimport.ts`) : un film
 *   de l'historique, une série dont la personne a lu tous les épisodes
 *   présents sur Plex (`seen_all`).
 * - Avec l'accord de l'invité (`PUT /v1/me/ai-consent`), Claude choisit chaque
 *   jour une quinzaine de titres parmi des candidats TMDB
 *   (`picks`). Ce qui part chez Anthropic : des titres vus, la watchlist et les
 *   candidats, sans nom, adresse ni identifiant de la personne. Sans accord,
 *   rien ne part ; l'accord retiré efface les choix gardés.
 *
 * Aucun titre ni nom de compte n'est journalisé.
 */
import { aiMeter } from "./aiusage";
import { findUser, publicUser } from "./accounts";
import type { PlexConnection, WorkerSettings } from "./adminsettings";
import type { FetchLike } from "./apple";
import { MAX_PICKS, pickTitles, type TasteTitle } from "./claude";
import { rankRecommendations, recommendationsOf, refKey, tasteOf, tmdbDetail, type Title } from "./discover";
import type { Env } from "./env";
import { ApiError, json, noContent, readJson } from "./http";
import { plexAccounts, plexHistory, plexShowEpisodes } from "./plex";
import { authenticate } from "./sessions";
import type { MediaType } from "./watchlist";

export const AI_CONSENT_PATH = "/v1/me/ai-consent";

/** Intervalle entre deux choix de Claude pour un même invité. */
export const PICKS_INTERVAL = 86_400;
/** Après un échec de Claude, nouvel essai 6 h plus tard. */
export const PICKS_RETRY = 6 * 3600;
/**
 * Comptes traités au plus par passage horaire : la dépense s'étale, et tout
 * compte est servi chaque jour jusqu'à 24 fois ce nombre de comptes.
 */
export const MAX_PICKS_PER_RUN = 6;
/** Derniers titres vus envoyés à Claude. */
const MAX_SEEN_SENT = 40;
/** Derniers titres vus, et derniers ajouts à la watchlist, dont les recommandations TMDB font les candidats. */
const MAX_SEEN_SEEDS = 10;
const MAX_WANTED_SEEDS = 5;
/** Candidats envoyés au plus à Claude. */
const MAX_CANDIDATES = 80;
const OVERVIEW_LENGTH = 240;

// ── Lien entre un compte de l'app et un compte Plex ──────────────

/** `GET /v1/admin/plex/accounts` : `{accounts: [{id, name}]}`, lus sur Plex à l'instant. */
export async function listPlexAccounts(plex: PlexConnection | null, fetcher: FetchLike): Promise<Response> {
  if (!plex) throw new ApiError("plex_unreachable");
  return json({ accounts: await plexAccounts(plex, fetcher) });
}

/** Oublie ce que le Worker garde de l'historique Plex d'un compte (les « Vu » déjà posés restent). */
export async function forgetHistory(env: Env, userId: string): Promise<void> {
  await env.DB.batch([
    env.DB.prepare("DELETE FROM plex_history WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM plex_episode_views WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM picks WHERE user_id = ?").bind(userId),
  ]);
}

/**
 * `PUT /v1/admin/members/{id}/plex` `{account_id, account_name}` : relie le
 * compte à ce compte Plex. Un compte Plex ne sert qu'à une personne
 * (`409 conflict` sinon). Changer de compte Plex efface l'ancien historique
 * et retire les « Vu » que l'import avait posés d'après lui.
 */
export async function linkPlexAccount(request: Request, env: Env, userId: string): Promise<Response> {
  const body = await readJson(request);
  const accountId = body.account_id;
  const name = typeof body.account_name === "string" ? body.account_name.trim() : "";
  if (typeof accountId !== "number" || !Number.isInteger(accountId) || accountId < 1 || !name || name.length > 100) {
    throw new ApiError("invalid_request");
  }
  const user = await env.DB.prepare("SELECT plex_account_id FROM users WHERE id = ?").bind(userId).first<{ plex_account_id: number | null }>();
  if (!user) throw new ApiError("not_found");
  const taken = await env.DB.prepare("SELECT 1 FROM users WHERE plex_account_id = ? AND id <> ? LIMIT 1").bind(accountId, userId).first();
  if (taken) throw new ApiError("conflict");
  if (user.plex_account_id !== accountId) {
    // D'après un autre compte Plex : ces « Vu » ne sont plus ceux de la personne.
    if (user.plex_account_id !== null) await forgetImportedSeen(env, userId);
    await forgetHistory(env, userId);
  }
  await env.DB.prepare(
    "UPDATE users SET plex_account_id = ?, plex_account_name = ?, picks_checked_at = NULL, plex_import_at = NULL WHERE id = ?",
  )
    .bind(accountId, name, userId)
    .run();
  return noContent();
}

/**
 * Retire de la watchlist les entrées que l'import a créées comme « Vu » (même
 * retirées depuis par la personne : le prochain import repart de zéro). Un
 * titre que la personne avait déjà dans sa watchlist reste « Vu ».
 */
async function forgetImportedSeen(env: Env, userId: string): Promise<void> {
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items WHERE user_id = ? AND watched_source = 'plex' AND watched_at IS NOT NULL").bind(userId),
    env.DB.prepare("UPDATE watchlist_items SET watched_source = NULL WHERE user_id = ? AND watched_source = 'plex'").bind(userId),
  ]);
}

/**
 * `DELETE /v1/admin/members/{id}/plex` : retire le lien, l'historique et les
 * choix gardés. Les « Vu » déjà posés restent : ils sont à la personne.
 */
export async function unlinkPlexAccount(env: Env, userId: string): Promise<Response> {
  if (!(await findUser(env, userId))) throw new ApiError("not_found");
  await env.DB.prepare(
    "UPDATE users SET plex_account_id = NULL, plex_account_name = NULL, picks_checked_at = NULL, plex_import_at = NULL WHERE id = ?",
  )
    .bind(userId)
    .run();
  await forgetHistory(env, userId);
  return noContent();
}

// ── Accord de l'invité ───────────────────────────────────────────

/**
 * `PUT /v1/me/ai-consent` `{granted}` : la personne accepte, ou non, que sa
 * watchlist (et son historique Plex, compte relié) soient envoyés à Claude. Retirer l'accord
 * efface les choix gardés. Rend `{user}`.
 */
export async function setAiConsent(request: Request, env: Env, now: number): Promise<Response> {
  const claims = await authenticate(request, env, now);
  const granted = (await readJson(request)).granted;
  if (typeof granted !== "boolean") throw new ApiError("invalid_request");
  await env.DB.prepare("UPDATE users SET ai_consent_answered_at = COALESCE(ai_consent_answered_at, ?1) WHERE id = ?2")
    .bind(now, claims.userId)
    .run();
  if (granted) {
    // Un accord déjà donné garde sa date ; Claude passe au prochain passage horaire.
    await env.DB.prepare(
      "UPDATE users SET ai_consent_at = COALESCE(ai_consent_at, ?1), picks_checked_at = CASE WHEN ai_consent_at IS NULL THEN NULL ELSE picks_checked_at END WHERE id = ?2",
    )
      .bind(now, claims.userId)
      .run();
  } else {
    await env.DB.batch([
      env.DB.prepare("UPDATE users SET ai_consent_at = NULL WHERE id = ?").bind(claims.userId),
      env.DB.prepare("DELETE FROM picks WHERE user_id = ?").bind(claims.userId),
    ]);
  }
  const user = await findUser(env, claims.userId);
  if (!user) throw new ApiError("unauthorized");
  return json({ user: await publicUser(env, user) });
}

// ── Lecture de l'historique ──────────────────────────────────────

/** Séries dont on vérifie au plus, par compte et par passage, si elles sont vues en entier. */
const MAX_SHOW_CHECKS = 40;

/**
 * Lit sur Plex les nouvelles lectures de chaque compte relié et les range par
 * titre TMDB (la date de la dernière lecture). Un film de l'historique est
 * « vu » (`seen_all`) ; une série le devient quand la personne a lu tous ses
 * épisodes présents sur Plex. Un compte relié depuis peu (ou avant l'import)
 * est relu en entier une fois. Une lecture d'un titre que `library` ne connaît
 * pas est ignorée ; un compte illisible n'arrête pas les autres.
 */
export async function syncHistory(env: Env, fetcher: FetchLike, connection: PlexConnection, now: number): Promise<void> {
  const { results: users } = await env.DB.prepare(
    `SELECT u.id, u.plex_account_id, u.plex_import_at,
            (SELECT MAX(h.viewed_at) FROM plex_history h WHERE h.user_id = u.id) AS since
     FROM users u WHERE u.plex_account_id IS NOT NULL AND u.status = 'active'`,
  ).all<{ id: string; plex_account_id: number; plex_import_at: number | null; since: number | null }>();
  if (users.length === 0) return;
  const { results: known } = await env.DB.prepare("SELECT rating_key, media_type, tmdb_id FROM library WHERE rating_key IS NOT NULL").all<{
    rating_key: string;
    media_type: MediaType;
    tmdb_id: number;
  }>();
  const byKey = new Map(known.map((row) => [row.rating_key, row]));
  const showKeys = new Map(known.filter((row) => row.media_type === "tv").map((row) => [row.tmdb_id, row.rating_key]));
  for (const user of users) {
    try {
      const latest = new Map<string, { mediaType: MediaType; tmdbId: number; viewedAt: number }>();
      const episodes = new Map<string, { tmdbId: number; episode: string; viewedAt: number }>();
      // Pas encore relu en entier : on repart du début, pour les épisodes aussi.
      const since = user.plex_import_at === null ? 0 : (user.since ?? 0);
      for (const view of await plexHistory(fetcher, connection, user.plex_account_id, since)) {
        const title = byKey.get(view.ratingKey);
        if (!title) continue;
        const key = `${title.media_type}:${title.tmdb_id}`;
        if ((latest.get(key)?.viewedAt ?? 0) < view.viewedAt) {
          latest.set(key, { mediaType: title.media_type, tmdbId: title.tmdb_id, viewedAt: view.viewedAt });
        }
        if (view.episode && title.media_type === "tv") {
          const episodeKey = `${title.tmdb_id}:${view.episode}`;
          if ((episodes.get(episodeKey)?.viewedAt ?? 0) < view.viewedAt) {
            episodes.set(episodeKey, { tmdbId: title.tmdb_id, episode: view.episode, viewedAt: view.viewedAt });
          }
        }
      }
      const rows = [...latest.values()];
      for (let start = 0; start < rows.length; start += 100) {
        await env.DB.batch(
          rows.slice(start, start + 100).map((row) =>
            env.DB.prepare(
              `INSERT INTO plex_history (user_id, media_type, tmdb_id, viewed_at, seen_all) VALUES (?1, ?2, ?3, ?4, ?5)
               ON CONFLICT (user_id, media_type, tmdb_id) DO UPDATE SET
                 import_tried_at = CASE WHEN ?4 > plex_history.viewed_at THEN NULL ELSE plex_history.import_tried_at END,
                 viewed_at = MAX(plex_history.viewed_at, ?4)`,
            ).bind(user.id, row.mediaType, row.tmdbId, row.viewedAt, row.mediaType === "movie" ? 1 : 0),
          ),
        );
      }
      const episodeRows = [...episodes.values()];
      for (let start = 0; start < episodeRows.length; start += 100) {
        await env.DB.batch(
          episodeRows.slice(start, start + 100).map((row) =>
            env.DB.prepare(
              `INSERT INTO plex_episode_views (user_id, tmdb_id, episode_key, viewed_at) VALUES (?1, ?2, ?3, ?4)
               ON CONFLICT (user_id, tmdb_id, episode_key) DO UPDATE SET viewed_at = MAX(plex_episode_views.viewed_at, ?4)`,
            ).bind(user.id, row.tmdbId, row.episode, row.viewedAt),
          ),
        );
      }
      const touched = new Set(episodeRows.map((row) => row.tmdbId));
      await checkShows(env, fetcher, connection, user.id, touched, showKeys);
      if (user.plex_import_at === null) {
        await env.DB.prepare("UPDATE users SET plex_import_at = ? WHERE id = ? AND plex_account_id = ?").bind(now, user.id, user.plex_account_id).run();
      }
    } catch (error) {
      console.warn("plex history failed", error instanceof Error ? error.name : typeof error);
    }
  }
}

/**
 * Séries commencées d'un compte : vérifie sur Plex combien d'épisodes elles
 * ont (saisons réelles, sans les spéciaux) et marque `seen_all` celles dont la
 * personne a tout lu. Sont vérifiées celles qui ont de nouvelles lectures et
 * celles qui ne l'ont jamais été (`MAX_SHOW_CHECKS` au plus par passage, le
 * reste au passage suivant). Une série que Plex ne sait pas décrire, ou qui a
 * quitté la bibliothèque, est laissée de côté.
 */
async function checkShows(
  env: Env,
  fetcher: FetchLike,
  connection: PlexConnection,
  userId: string,
  touched: Set<number>,
  showKeys: Map<number, string>,
): Promise<void> {
  const { results: shows } = await env.DB.prepare(
    "SELECT tmdb_id, episodes_total FROM plex_history WHERE user_id = ? AND media_type = 'tv' AND seen_all = 0",
  )
    .bind(userId)
    .all<{ tmdb_id: number; episodes_total: number | null }>();
  const due = shows.filter((show) => (show.episodes_total === null || touched.has(show.tmdb_id)) && showKeys.has(show.tmdb_id)).slice(0, MAX_SHOW_CHECKS);
  for (const show of due) {
    try {
      const total = await plexShowEpisodes(fetcher, connection, showKeys.get(show.tmdb_id) ?? "");
      if (total === null) continue;
      const viewed = await env.DB.prepare("SELECT COUNT(*) AS n FROM plex_episode_views WHERE user_id = ? AND tmdb_id = ?")
        .bind(userId, show.tmdb_id)
        .first<{ n: number }>();
      await env.DB.prepare(
        "UPDATE plex_history SET episodes_total = ?1, seen_all = ?2 WHERE user_id = ?3 AND media_type = 'tv' AND tmdb_id = ?4",
      )
        .bind(total, total > 0 && (viewed?.n ?? 0) >= total ? 1 : 0, userId, show.tmdb_id)
        .run();
    } catch (error) {
      console.warn("plex show check failed", error instanceof Error ? error.name : typeof error);
    }
  }
}

// ── Choix de Claude ──────────────────────────────────────────────

function yearOf(root: Record<string, unknown>): number | undefined {
  const date = typeof root.release_date === "string" && root.release_date ? root.release_date : root.first_air_date;
  const year = typeof date === "string" ? Number.parseInt(date.slice(0, 4), 10) : Number.NaN;
  return Number.isInteger(year) && year > 1800 ? year : undefined;
}

/** Ce que Claude voit d'un titre : jamais autre chose que des données publiques de TMDB. */
function tasteTitle(root: Record<string, unknown>, mediaType: MediaType, tmdbId: number): TasteTitle | null {
  const name = typeof root.title === "string" && root.title ? root.title : root.name;
  if (typeof name !== "string" || !name) return null;
  const genres = Array.isArray(root.genres)
    ? (root.genres as unknown[]).flatMap((g) => {
        const label = (g as { name?: unknown } | null)?.name;
        return typeof label === "string" && label ? [label] : [];
      })
    : [];
  const note = typeof root.vote_average === "number" && root.vote_average > 0 ? Math.round(root.vote_average * 10) / 10 : undefined;
  const overview = typeof root.overview === "string" ? root.overview.trim().slice(0, OVERVIEW_LENGTH) : "";
  return {
    id: `${mediaType}:${tmdbId}`,
    type: mediaType === "tv" ? "série" : "film",
    titre: name,
    annee: yearOf(root),
    genres: genres.length > 0 ? genres : undefined,
    note,
    resume: overview || undefined,
  };
}

/**
 * Choisit les titres d'un invité : candidats = recommandations TMDB de ses
 * derniers titres vus et de sa watchlist, sans ce qu'il a déjà vu ou mis de côté ;
 * Claude en garde `MAX_PICKS` au plus. Rien à proposer : les anciens choix
 * sont effacés.
 */
async function pickFor(env: Env, fetcher: FetchLike, apiKey: string, userId: string, now: number): Promise<void> {
  const { seen, wanted } = await tasteOf(env, userId);
  const excluded = new Set([...seen, ...wanted].map(refKey));
  const sent = [...seen.slice(0, MAX_SEEN_SENT), ...wanted.slice(0, MAX_WANTED_SEEDS)];
  const roots = await Promise.all(sent.map((ref) => tmdbDetail(env, fetcher, ref.media_type, ref.tmdb_id, now)));
  const described = sent.flatMap((ref, index) => {
    const root = roots[index];
    const title = root ? tasteTitle(root, ref.media_type, ref.tmdb_id) : null;
    return root && title ? [{ ref, root, title, seen: index < Math.min(seen.length, MAX_SEEN_SENT) }] : [];
  });
  // TMDB en échec pour tout : les anciens choix restent, nouvel essai 6 h plus tard.
  if (described.length === 0) throw new Error("tmdb unavailable");
  const seeds = [...described.filter((d) => d.seen).slice(0, MAX_SEEN_SEEDS), ...described.filter((d) => !d.seen)];
  const candidates = rankRecommendations(
    seeds.map((seed) => recommendationsOf(seed.root, seed.ref.media_type)),
    excluded,
    MAX_CANDIDATES,
  );
  const byId = new Map<string, Title>(candidates.map((title) => [`${title.media_type}:${title.id}`, title]));
  const chosen =
    candidates.length === 0
      ? []
      : await pickTitles(
          apiKey,
          {
            vus: described.filter((d) => d.seen).map((d) => d.title),
            watchlist: described.filter((d) => !d.seen).map((d) => d.title),
            candidats: candidates.flatMap((title) => tasteTitle(title, title.media_type, title.id) ?? []),
          },
          fetcher,
          aiMeter(env, "picks", now),
        );
  const titles = chosen.flatMap((id) => byId.get(id) ?? []).slice(0, MAX_PICKS);
  if (titles.length === 0) {
    await env.DB.prepare("DELETE FROM picks WHERE user_id = ?").bind(userId).run();
    return;
  }
  // L'accord a pu être retiré pendant l'appel : rien n'est alors gardé.
  await env.DB.prepare(
    `INSERT INTO picks (user_id, titles, generated_at)
     SELECT id, ?2, ?3 FROM users WHERE id = ?1 AND ai_consent_at IS NOT NULL
     ON CONFLICT (user_id) DO UPDATE SET titles = excluded.titles, generated_at = excluded.generated_at`,
  )
    .bind(userId, JSON.stringify(titles), now)
    .run();
}

/**
 * Passage horaire : au plus `MAX_PICKS_PER_RUN` comptes ayant donné leur
 * accord, qui ont de quoi guider Claude (historique Plex déjà lu, ou au moins
 * un titre dans la watchlist ; sinon ils attendraient un jour après un premier
 * passage à vide) et dont les choix ont plus d'un jour. Sans clé Anthropic, rien ne tourne. Une clé refusée arrête le passage.
 */
export async function picksDue(env: Env, fetcher: FetchLike, settings: WorkerSettings, now: number): Promise<void> {
  if (!settings.anthropicKey) return;
  const { results: due } = await env.DB.prepare(
    `SELECT id FROM users
     WHERE status = 'active' AND ai_consent_at IS NOT NULL
       AND (picks_checked_at IS NULL OR picks_checked_at <= ?1)
       AND (EXISTS (SELECT 1 FROM plex_history h WHERE h.user_id = users.id)
         OR EXISTS (SELECT 1 FROM watchlist_items w WHERE w.user_id = users.id AND w.deleted_at IS NULL))
     ORDER BY picks_checked_at IS NOT NULL, picks_checked_at LIMIT ?2`,
  )
    .bind(now - PICKS_INTERVAL, MAX_PICKS_PER_RUN)
    .all<{ id: string }>();
  for (const user of due) {
    let checkedAt = now;
    let stop = false;
    try {
      await pickFor(env, fetcher, settings.anthropicKey, user.id, now);
    } catch (error) {
      // Les anciens choix restent ; nouvel essai 6 h plus tard.
      checkedAt = now - PICKS_INTERVAL + PICKS_RETRY;
      stop = error instanceof ApiError && error.code === "assistant_auth_failed";
      console.warn("picks skipped", error instanceof Error ? error.name : typeof error);
    }
    await env.DB.prepare("UPDATE users SET picks_checked_at = ? WHERE id = ?").bind(checkedAt, user.id).run();
    if (stop) return;
  }
}
