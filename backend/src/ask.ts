/**
 * `POST /v1/discover/ask` `{query}` : recherche avec l'IA. Claude propose des
 * titres pour une phrase libre (`askTitles`), retrouvés un à un sur TMDB ; la
 * réponse a la forme d'une page TMDB (`{"results": [...]}`, chaque titre avec
 * son `media_type`), comme les autres listes. Seule la phrase part chez
 * Anthropic, avec la clé de l'administrateur ; elle n'est ni gardée ni
 * journalisée. Chaque compte a droit à `MAX_ASKS_PER_DAY` recherches par jour.
 */
import { aiMeter } from "./aiusage";
import { adminIds } from "./accounts";
import { loadSettings } from "./adminsettings";
import type { FetchLike } from "./apple";
import { MAX_ASK_QUERY, askTitles, type AskedTitle } from "./claude";
import type { Title } from "./discover";
import type { Env } from "./env";
import { ApiError, json, readJson, requiredString } from "./http";
import { authenticateCatalog } from "./sessions";
import { cachedTmdb } from "./tmdb";

export const ASK_PATH = "/v1/discover/ask";
/** Recherches avec l'IA permises par compte et par jour (24 h glissantes). */
export const MAX_ASKS_PER_DAY = 20;
const DAY = 86_400;

/** Premier résultat de TMDB du bon type, à un an près ; `null` s'il n'y en a pas. */
async function findOnTmdb(env: Env, fetcher: FetchLike, asked: AskedTitle, now: number): Promise<Title | null> {
  const mediaType = asked.type === "série" ? "tv" : "movie";
  let body: string;
  try {
    body = await cachedTmdb(env, fetcher, "search/multi", new URLSearchParams({ query: asked.titre }), now);
  } catch {
    return null;
  }
  let results: unknown;
  try {
    results = (JSON.parse(body) as { results?: unknown }).results;
  } catch {
    return null;
  }
  if (!Array.isArray(results)) return null;
  const year = (item: Record<string, unknown>) => {
    const date = typeof item.release_date === "string" && item.release_date ? item.release_date : item.first_air_date;
    const value = typeof date === "string" ? Number.parseInt(date.slice(0, 4), 10) : Number.NaN;
    return Number.isInteger(value) ? value : undefined;
  };
  const matches = results.filter(
    (item): item is Title =>
      typeof item === "object" && item !== null && (item as Title).media_type === mediaType && Number.isInteger((item as Title).id),
  );
  const sameYear = asked.annee === undefined ? undefined : matches.find((item) => Math.abs((year(item) ?? 0) - (asked.annee ?? 0)) <= 1);
  return sameYear ?? matches[0] ?? null;
}

export async function askSearch(request: Request, env: Env, fetcher: FetchLike, now: number): Promise<Response> {
  const claims = await authenticateCatalog(request, env, now);
  const query = requiredString(await readJson(request), "query", MAX_ASK_QUERY).trim();
  if (!query) throw new ApiError("invalid_request");
  const [adminId] = await adminIds(env);
  const settings = adminId ? await loadSettings(env, adminId) : null;
  if (!settings?.anthropicKey) throw new ApiError("assistant_not_configured");

  await env.DB.prepare("DELETE FROM ai_searches WHERE searched_at <= ?").bind(now - DAY).run();
  // Compter et réserver en une seule requête : deux recherches lancées en même
  // temps ne peuvent pas dépasser la limite.
  const reserved = await env.DB.prepare(
    `INSERT INTO ai_searches (user_id, searched_at)
     SELECT ?1, ?2 WHERE (SELECT COUNT(*) FROM ai_searches WHERE user_id = ?1) < ?3`,
  )
    .bind(claims.userId, now, MAX_ASKS_PER_DAY)
    .run();
  if (reserved.meta.changes !== 1) throw new ApiError("rate_limited");

  const asked = await askTitles(settings.anthropicKey, query, fetcher, aiMeter(env, "ask", now));
  const found = await Promise.all(asked.map((title) => findOnTmdb(env, fetcher, title, now)));
  const seen = new Set<string>();
  const results = found.filter((title): title is Title => {
    if (!title) return false;
    const key = `${title.media_type}:${title.id}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
  return json({ page: 1, total_pages: 1, results });
}
