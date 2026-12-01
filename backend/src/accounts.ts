/**
 * Comptes : retrouver, rattacher ou créer le compte d'une identité Apple ou
 * Google vérifiée. Un nouveau compte est actif tout de suite, en compte libre
 * (watchlist personnelle) ; il est en mode Plex d'emblée si son adresse est
 * associée d'avance par l'administrateur.
 */
import { normalizeCode, safeEqual, sha256Hex } from "./crypto";
import type { Env } from "./env";
import { ApiError } from "./http";
import type { VerifiedIdentity } from "./providers";
import type { Role } from "./sessions";

/**
 * `refused` : compte bloqué par l'administrateur. `pending` ne se rencontre
 * plus depuis l'ouverture à tous (migration 0013) ; la valeur reste permise
 * par la base.
 */
export type AccessStatus = "active" | "pending" | "refused";

export interface User {
  id: string;
  role: Role;
  display_name: string | null;
  status: AccessStatus;
  /**
   * Compte associé par l'administrateur (mode Plex) : sa watchlist fait des
   * demandes, il voit « Sur Plex » et reçoit les notifications. Sinon, compte
   * libre : watchlist personnelle, jamais rien de Plex.
   */
  plex_mode: boolean;
}

interface UserRow extends Omit<User, "plex_mode"> {
  plex_mode: number;
}

function userOf(row: UserRow | null): User | null {
  return row ? { ...row, plex_mode: row.plex_mode === 1 } : null;
}

export interface PublicUser extends User {
  /** Fournisseurs rattachés : l'app iPhone sait ainsi s'il faut révoquer Apple. */
  providers: string[];
  /** L'administrateur a relié ce compte à un compte Plex : son historique sert aux recommandations. */
  plex_linked: boolean;
  /** Accord donné pour l'envoi de l'historique à Claude. */
  ai_consent: boolean;
  /** L'invité a déjà répondu (oui ou non) à la demande d'accord. */
  ai_consent_answered: boolean;
  /** Adresse du compte (celle de la première connexion qui en donne une), affichée dans Réglages. */
  email: string | null;
  /** Nom du compte Plex relié par l'administrateur, affiché dans Réglages. */
  plex_account_name: string | null;
}

const USER_COLUMNS = "u.id, u.role, u.display_name, u.status, u.plex_mode";

/** Ce que l'API renvoie d'un compte. */
export async function publicUser(env: Env, user: User): Promise<PublicUser> {
  const rows = await env.DB.prepare("SELECT provider, email FROM identities WHERE user_id = ? ORDER BY created_at, provider")
    .bind(user.id)
    .all<{ provider: string; email: string | null }>();
  const taste = await env.DB.prepare(
    "SELECT plex_account_id, plex_account_name, ai_consent_at, ai_consent_answered_at FROM users WHERE id = ?",
  )
    .bind(user.id)
    .first<{
      plex_account_id: number | null;
      plex_account_name: string | null;
      ai_consent_at: number | null;
      ai_consent_answered_at: number | null;
    }>();
  const linked = taste?.plex_account_id != null;
  return {
    id: user.id,
    role: user.role,
    display_name: user.display_name,
    status: user.status,
    plex_mode: user.plex_mode,
    providers: [...new Set(rows.results.map((row) => row.provider))].sort(),
    plex_linked: linked,
    ai_consent: taste?.ai_consent_at != null,
    ai_consent_answered: taste?.ai_consent_answered_at != null,
    email: rows.results.find((row) => row.email)?.email ?? null,
    plex_account_name: linked ? (taste?.plex_account_name ?? null) : null,
  };
}

export async function findUser(env: Env, userId: string): Promise<User | null> {
  return userOf(await env.DB.prepare(`SELECT ${USER_COLUMNS} FROM users u WHERE u.id = ?`).bind(userId).first<UserRow>());
}

/** Compte en mode Plex ; faux pour un compte inconnu. */
export async function inPlexMode(env: Env, userId: string): Promise<boolean> {
  const row = await env.DB.prepare("SELECT plex_mode FROM users WHERE id = ?").bind(userId).first<{ plex_mode: number }>();
  return row?.plex_mode === 1;
}

async function userByIdentity(env: Env, identity: VerifiedIdentity): Promise<User | null> {
  const row = await env.DB.prepare(
    `SELECT ${USER_COLUMNS} FROM identities i JOIN users u ON u.id = i.user_id
     WHERE i.provider = ? AND i.subject = ?`,
  )
    .bind(identity.provider, identity.subject)
    .first<UserRow>();
  return userOf(row);
}

/** Compte qui a déjà une identité vérifiée avec la même adresse e-mail. */
async function userByEmail(env: Env, email: string): Promise<User | null> {
  const row = await env.DB.prepare(
    `SELECT ${USER_COLUMNS} FROM identities i JOIN users u ON u.id = i.user_id
     WHERE i.email = ? ORDER BY i.created_at LIMIT 1`,
  )
    .bind(email)
    .first<UserRow>();
  return userOf(row);
}

function identityInsert(env: Env, identity: VerifiedIdentity, userId: string, now: number): D1PreparedStatement {
  return env.DB.prepare(
    "INSERT INTO identities (provider, subject, user_id, email, created_at) VALUES (?, ?, ?, ?, ?)",
  ).bind(identity.provider, identity.subject, userId, identity.email ?? null, now);
}

async function emailAllowed(env: Env, email: string | undefined): Promise<boolean> {
  if (!email) return false;
  return (await env.DB.prepare("SELECT 1 FROM allowed_emails WHERE email = ?").bind(email).first()) !== null;
}

/** Nouveau compte, actif ; en mode Plex si son adresse est associée d'avance. */
async function createAccount(env: Env, identity: VerifiedIdentity, displayName: string | undefined, now: number): Promise<User> {
  const user: User = {
    id: crypto.randomUUID(),
    role: "member",
    display_name: displayName ?? null,
    status: "active",
    plex_mode: await emailAllowed(env, identity.email),
  };
  // Le lot est une transaction : jamais de compte sans son identité.
  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO users (id, role, display_name, status, plex_mode, status_changed_at, created_at, updated_at)
       VALUES (?1, ?2, ?3, 'active', ?4, ?5, ?5, ?5)`,
    ).bind(user.id, user.role, user.display_name, user.plex_mode ? 1 : 0, now),
    identityInsert(env, identity, user.id, now),
  ]);
  return user;
}

/**
 * Compte de cette identité : déjà connu, rattaché par l'adresse e-mail
 * vérifiée, ou créé. `mayCreate` est appelé juste avant une création (limite
 * par adresse IP) : faux, la connexion est refusée (`rate_limited`).
 */
export async function resolveAccount(
  env: Env,
  identity: VerifiedIdentity,
  givenName: string | undefined,
  now: number,
  mayCreate: () => Promise<boolean>,
): Promise<User> {
  const displayName = (givenName ?? identity.givenName)?.slice(0, 60);

  let user = await userByIdentity(env, identity);
  if (!user && identity.email) {
    user = await userByEmail(env, identity.email);
    if (user) await identityInsert(env, identity, user.id, now).run();
  }
  if (!user) {
    if (!(await mayCreate())) throw new ApiError("rate_limited");
    return createAccount(env, identity, displayName, now);
  }

  // Apple ne donne le prénom qu'à la toute première connexion : on le garde.
  if (user.display_name === null && displayName) {
    await env.DB.prepare("UPDATE users SET display_name = ?, updated_at = ? WHERE id = ?")
      .bind(displayName, now, user.id)
      .run();
    user = { ...user, display_name: displayName };
  }
  return user;
}

/**
 * Premier déploiement : le code d'amorçage fait de ce compte l'administrateur,
 * tant qu'aucun administrateur n'existe. `forbidden` sinon, sans dire pourquoi.
 */
export async function claimAdmin(env: Env, userId: string, code: string, now: number): Promise<User> {
  if (!env.BOOTSTRAP_CODE || !(await safeEqual(normalizeCode(code), normalizeCode(env.BOOTSTRAP_CODE)))) {
    throw new ApiError("forbidden");
  }
  // La condition rend l'amorçage atomique : un seul administrateur, une fois.
  const result = await env.DB.prepare(
    `UPDATE users SET role = 'admin', status = 'active', plex_mode = 1, status_changed_at = ?1, updated_at = ?1
     WHERE id = ?2 AND NOT EXISTS (SELECT 1 FROM users WHERE role = 'admin')`,
  )
    .bind(now, userId)
    .run();
  if (result.meta.changes !== 1) throw new ApiError("forbidden");
  const user = await findUser(env, userId);
  if (!user) throw new ApiError("unauthorized");
  return user;
}

/** Un administrateur existe déjà : le code d'amorçage ne sert plus. */
export async function hasAdmin(env: Env): Promise<boolean> {
  return (await env.DB.prepare("SELECT 1 FROM users WHERE role = 'admin' LIMIT 1").first()) !== null;
}

/** Comptes administrateurs. */
export async function adminIds(env: Env): Promise<string[]> {
  const rows = await env.DB.prepare("SELECT id FROM users WHERE role = 'admin'").all<{ id: string }>();
  return rows.results.map((row) => row.id);
}

/** Comptes créés au plus par adresse IP en 24 h glissantes. */
export const MAX_SIGN_UPS_PER_IP = 5;
const DAY = 86_400;

/**
 * Ce qui désigne une connexion internet : l'adresse IPv4 entière, ou le
 * préfixe /64 d'une adresse IPv6 (un abonné dispose de tout le /64 et y
 * change d'adresse à volonté).
 */
export function networkOf(ip: string): string {
  if (!ip.includes(":")) return ip;
  const [head = "", tail] = ip.toLowerCase().split("::");
  const left = head === "" ? [] : head.split(":");
  const right = tail === undefined || tail === "" ? [] : tail.split(":");
  const groups = tail === undefined ? left : [...left, ...Array<string>(Math.max(0, 8 - left.length - right.length)).fill("0"), ...right];
  return groups
    .slice(0, 4)
    .map((group) => group.replace(/^0+(?=.)/, ""))
    .join(":");
}

/**
 * Réserve une création de compte pour cette adresse IP (`CF-Connecting-IP`) ;
 * faux au-delà de `MAX_SIGN_UPS_PER_IP` par jour. Seul le condensé de
 * l'adresse (du préfixe /64 en IPv6) est gardé. Sans adresse (hors de
 * Cloudflare), pas de limite.
 */
export async function reserveSignUp(env: Env, ip: string | null, now: number): Promise<boolean> {
  if (!ip) return true;
  const hash = await sha256Hex(`sign-up:${networkOf(ip)}`);
  await env.DB.prepare("DELETE FROM sign_ups WHERE created_at <= ?").bind(now - DAY).run();
  // Compter et réserver en une seule requête : deux créations simultanées ne
  // dépassent pas la limite.
  const result = await env.DB.prepare(
    `INSERT INTO sign_ups (ip_hash, created_at)
     SELECT ?1, ?2 WHERE (SELECT COUNT(*) FROM sign_ups WHERE ip_hash = ?1) < ?3`,
  )
    .bind(hash, now, MAX_SIGN_UPS_PER_IP)
    .run();
  return result.meta.changes === 1;
}

/**
 * Marque le nonce comme utilisé. Faux s'il l'était déjà : le même jeton
 * d'identité présenté deux fois est refusé.
 */
export async function consumeNonce(env: Env, rawNonce: string, expiresAt: number, now: number): Promise<boolean> {
  await env.DB.prepare("DELETE FROM used_nonces WHERE expires_at < ?").bind(now).run();
  const result = await env.DB.prepare("INSERT OR IGNORE INTO used_nonces (nonce_hash, expires_at) VALUES (?, ?)")
    .bind(await sha256Hex(rawNonce), expiresAt)
    .run();
  return result.meta.changes === 1;
}

/** Supprime le compte ; les identités et sessions partent avec (ON DELETE CASCADE). */
export async function deleteAccount(env: Env, userId: string): Promise<void> {
  await env.DB.prepare("DELETE FROM users WHERE id = ?").bind(userId).run();
}

export async function hasAppleIdentity(env: Env, userId: string): Promise<boolean> {
  const row = await env.DB.prepare("SELECT 1 FROM identities WHERE user_id = ? AND provider = 'apple' LIMIT 1")
    .bind(userId)
    .first();
  return row !== null;
}
