/**
 * Compte de démonstration pour les relecteurs d'Apple et de Google : le code
 * secret `DEMO_CODE`, donné dans les notes de revue, ouvre une session sur un
 * compte invité déjà accepté, sans compte Apple ni Google (Google demande de
 * confirmer l'identité d'un compte utilisé sur un appareil inconnu, ce qui
 * bloquait la revue).
 *
 * Sans `DEMO_CODE` (ou trop court), la route refuse tout. Changer le secret
 * coupe l'ancien code ; refuser le compte « Démo » dans Accès coupe aussi la
 * démonstration.
 */
import { findUser, publicUser } from "./accounts";
import { normalizeCode, safeEqual } from "./crypto";
import type { Env } from "./env";
import { ApiError, json, readJson, requiredString } from "./http";
import { openSession } from "./sessions";

export const DEMO_PATH = "/v1/auth/demo";
/** Identifiant fixe du compte de démonstration. */
export const DEMO_USER_ID = "demo";
/** Longueur minimale du secret, une fois normalisé : un code court se devinerait. */
const MIN_CODE_LENGTH = 12;

/** `POST /v1/auth/demo` `{code}` : session du compte de démonstration. */
export async function demoSignIn(request: Request, env: Env, now: number): Promise<Response> {
  const code = normalizeCode(requiredString(await readJson(request), "code", 64));
  const expected = normalizeCode(env.DEMO_CODE ?? "");
  if (expected.length < MIN_CODE_LENGTH || !(await safeEqual(code, expected))) {
    throw new ApiError("forbidden");
  }
  // Créé actif à la première connexion ; ensuite l'état choisi par
  // l'administrateur est respecté.
  await env.DB.prepare(
    `INSERT OR IGNORE INTO users (id, role, display_name, status, status_changed_at, created_at, updated_at)
     VALUES (?1, 'member', 'Démo', 'active', ?2, ?2, ?2)`,
  )
    .bind(DEMO_USER_ID, now)
    .run();
  const user = await findUser(env, DEMO_USER_ID);
  if (!user || user.status !== "active" || user.role !== "member") throw new ApiError("forbidden");
  const tokens = await openSession(env, user.id, user.role, now);
  return json({ ...tokens, user: await publicUser(env, user) });
}
