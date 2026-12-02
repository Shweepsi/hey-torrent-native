/**
 * API de HeyWatchlist (Worker `heywatchlist-api`). Les apps n'y parlent que
 * par le cœur Rust. Routes sous `/v1` ; réponses JSON, erreurs en codes stables.
 * Rien n'est journalisé qui identifie une personne ou contient un jeton.
 */
import { ADMIN_PREFIX, adminHandler } from "./admin";
import {
  claimAdmin,
  consumeNonce,
  deleteAccount,
  findUser,
  hasAdmin,
  hasAppleIdentity,
  publicUser,
  resolveAccount,
} from "./accounts";
import { revokeAppleAuthorization, type FetchLike } from "./apple";
import type { Env } from "./env";
import { ApiError, errorResponse, json, noContent, optionalString, readJson, requiredString } from "./http";
import { ACCOUNT_DELETION_PATH, PRIVACY_PATH, accountDeletion, contactEmail, privacyPolicy } from "./legal";
import { remoteKeySets, verifyIdToken, type KeySets, type Provider } from "./providers";
import { runAutomation } from "./autosearch";
import { DEMO_PATH, demoSignIn } from "./demo";
import { DEVICES_PATH, registerDevice, unregisterDevice } from "./devices";
import { ASK_PATH, askSearch } from "./ask";
import { AI_CONSENT_PATH, setAiConsent } from "./history";
import { FOR_YOU_PATH, LIBRARY_PATH, PLEX_LINK_PATH, RECENT_PATH, forYou, library, plexLink, recentlyAdded } from "./discover";
import { LivePushSender, type PushSender } from "./push";
import { authenticate, authenticateSession, openSession, refreshSession, revokeSession } from "./sessions";
import { POSTERS_PATH, TMDB_PREFIX, relayTmdb, welcomePosters } from "./tmdb";
import { HOOKS_PREFIX, WEBHOOK_SETTINGS_PATH, receiveHook, regenerateWebhook, webhookStatus } from "./webhooks";
import { WATCHLIST_PATH, deleteOrphanRequests, watchlistHandler } from "./watchlist";

/** Ce qui varie entre la production et les tests. */
export interface Deps {
  keySets: KeySets;
  fetch: FetchLike;
  /** Heure courante, en secondes Unix. */
  now: () => number;
  /** Expéditeur des push (APNs, FCM) pour cet environnement. */
  push: (env: Env) => PushSender;
}

function provider(body: Record<string, unknown>): Provider {
  const value = body.provider;
  if (value !== "apple" && value !== "google") throw new ApiError("invalid_request");
  return value;
}

async function signIn(request: Request, env: Env, deps: Deps): Promise<Response> {
  const body = await readJson(request);
  const which = provider(body);
  const idToken = requiredString(body, "id_token", 8192);
  const nonce = requiredString(body, "nonce", 128);
  if (nonce.length < 16) throw new ApiError("invalid_request");
  const givenName = optionalString(body, "given_name", 60);
  const now = deps.now();

  const identity = await verifyIdToken(deps.keySets, env, which, idToken, nonce, now);
  if (!(await consumeNonce(env, nonce, identity.expiresAt, now))) throw new ApiError("invalid_token");
  const user = await resolveAccount(env, identity, givenName, now);

  const tokens = await openSession(env, user.id, user.role, now);
  return json({ ...tokens, user: await publicUser(env, user) });
}

/** `POST /v1/auth/bootstrap` `{code}` : premier administrateur, avec le code d'amorçage. */
async function bootstrap(request: Request, env: Env, deps: Deps): Promise<Response> {
  const now = deps.now();
  const claims = await authenticateSession(request, env, now);
  const code = requiredString(await readJson(request), "code", 64);
  const user = await claimAdmin(env, claims.userId, code, now);
  return json({ user: await publicUser(env, user) });
}

/**
 * `GET /v1/auth/bootstrap` : `{claimable}`, vrai tant qu'aucun administrateur
 * n'existe. L'édition admin ne montre le code d'amorçage que dans ce cas.
 */
async function bootstrapStatus(request: Request, env: Env, deps: Deps): Promise<Response> {
  await authenticateSession(request, env, deps.now());
  return json({ claimable: !(await hasAdmin(env)) });
}

async function refresh(request: Request, env: Env, deps: Deps): Promise<Response> {
  const body = await readJson(request);
  return json(await refreshSession(env, requiredString(body, "refresh_token", 256), deps.now()));
}

async function signOut(request: Request, env: Env, deps: Deps): Promise<Response> {
  const body = await readJson(request);
  await revokeSession(env, requiredString(body, "refresh_token", 256), deps.now());
  return noContent();
}

/** Profil, avec l'état de l'accès : permis à un compte bloqué. */
async function me(request: Request, env: Env, deps: Deps): Promise<Response> {
  const claims = await authenticateSession(request, env, deps.now());
  const user = await findUser(env, claims.userId);
  if (!user) throw new ApiError("unauthorized");
  return json({ user: await publicUser(env, user) });
}

async function deleteMe(request: Request, env: Env, deps: Deps): Promise<Response> {
  const now = deps.now();
  // Permis quel que soit l'état : un compte bloqué peut toujours s'effacer.
  const claims = await authenticateSession(request, env, now);
  const body = await readJson(request);
  const appleCode = optionalString(body, "apple_authorization_code", 1024);
  if (appleCode && (await hasAppleIdentity(env, claims.userId))) {
    if (!(await revokeAppleAuthorization(env, deps.fetch, appleCode, now))) {
      console.warn("account deletion: apple revocation skipped or failed");
    }
  }
  await deleteAccount(env, claims.userId);
  // Ses entrées de watchlist sont parties avec le compte : ses demandes que
  // plus personne n'attend aussi.
  await deleteOrphanRequests(env);
  return noContent();
}

/**
 * Plus ancienne version des apps que le serveur accepte encore : en dessous,
 * l'app demande sa mise à jour. À monter, avec une entrée au CHANGELOG, quand
 * un changement du serveur casse les versions plus anciennes. Les apps la
 * lisent depuis la 0.23.0.
 */
export const MIN_APP_VERSION = "0.23.0";

/**
 * Réglages publics des apps : identifiants Google pour se connecter, version
 * minimale, adresse de contact (`PRIVACY_CONTACT`) si c'en est une.
 */
function config(env: Env): Response {
  return json({
    google_web_client_id: env.GOOGLE_WEB_CLIENT_ID ?? null,
    google_ios_client_id: env.GOOGLE_IOS_CLIENT_ID ?? null,
    min_app_version: MIN_APP_VERSION,
    contact_email: contactEmail(env),
  });
}

type Handler = (request: Request, env: Env, deps: Deps) => Promise<Response> | Response;

const ROUTES: Record<string, Partial<Record<string, Handler>>> = {
  "/v1/health": { GET: () => json({ status: "ok" }) },
  [PRIVACY_PATH]: { GET: (_request, env) => privacyPolicy(env) },
  [ACCOUNT_DELETION_PATH]: { GET: (_request, env) => accountDeletion(env) },
  "/v1/config": { GET: (_request, env) => config(env) },
  [POSTERS_PATH]: { GET: (_request, env, deps) => welcomePosters(env, deps.fetch, deps.now()) },
  "/v1/auth/sign-in": { POST: signIn },
  [DEMO_PATH]: { POST: (request, env, deps) => demoSignIn(request, env, deps.now()) },
  "/v1/auth/refresh": { POST: refresh },
  "/v1/auth/sign-out": { POST: signOut },
  "/v1/auth/bootstrap": { GET: bootstrapStatus, POST: bootstrap },
  "/v1/me": { GET: me, DELETE: deleteMe },
  [DEVICES_PATH]: {
    PUT: (request, env, deps) => registerDevice(request, env, deps.now()),
    DELETE: (request, env, deps) => unregisterDevice(request, env, deps.now()),
  },
  [LIBRARY_PATH]: { GET: (request, env, deps) => library(request, env, deps.now()) },
  [PLEX_LINK_PATH]: { GET: (request, env, deps) => plexLink(request, env, deps.fetch, deps.now()) },
  [RECENT_PATH]: { GET: (request, env, deps) => recentlyAdded(request, env, deps.fetch, deps.now()) },
  [FOR_YOU_PATH]: { GET: (request, env, deps) => forYou(request, env, deps.fetch, deps.now()) },
  [ASK_PATH]: { POST: (request, env, deps) => askSearch(request, env, deps.fetch, deps.now()) },
  [AI_CONSENT_PATH]: { PUT: (request, env, deps) => setAiConsent(request, env, deps.now()) },
  [WEBHOOK_SETTINGS_PATH]: {
    GET: (request, env, deps) => webhookStatus(request, env, deps.now()),
    POST: (request, env, deps) => regenerateWebhook(request, env, deps.now()),
  },
};

/**
 * Le relais TMDB répond à tout un préfixe (liste blanche dans `tmdb.ts`), la
 * watchlist et l'administration à leurs chemins (`watchlist.ts`, `admin.ts`) ;
 * les autres routes sont exactes.
 */
function findHandler(method: string, pathname: string): Handler | undefined {
  if (pathname.startsWith(TMDB_PREFIX)) {
    return method === "GET" ? (request, env, deps) => relayTmdb(request, env, deps.fetch, deps.now()) : undefined;
  }
  if (pathname.startsWith(HOOKS_PREFIX)) {
    return method === "POST"
      ? (request, env, deps) => receiveHook(request, env, deps.fetch, deps.push(env), deps.now())
      : undefined;
  }
  if (pathname.startsWith(ADMIN_PREFIX)) {
    const handler = adminHandler(method, pathname);
    return handler ? (request, env, deps) => handler(request, env, deps.now(), deps.push(env), deps.fetch) : undefined;
  }
  if (pathname === WATCHLIST_PATH || pathname.startsWith(`${WATCHLIST_PATH}/`)) {
    const handler = watchlistHandler(method, pathname);
    return handler ? (request, env, deps) => handler(request, env, deps.fetch, deps.now()) : undefined;
  }
  return ROUTES[pathname]?.[method];
}

export function createHandler(deps: Deps): ExportedHandler<Env> {
  return {
    async fetch(request, env) {
      const handler = findHandler(request.method, new URL(request.url).pathname);
      if (!handler) return errorResponse("not_found");
      try {
        return await handler(request, env, deps);
      } catch (error) {
        if (error instanceof ApiError) return errorResponse(error.code);
        // Seul le type de l'erreur est journalisé, jamais son contenu.
        console.error("unexpected error", error instanceof Error ? error.name : typeof error);
        return errorResponse("internal");
      }
    },
    // Déclencheur horaire (`wrangler.toml`) : recherche automatique, alertes, Plex.
    async scheduled(_controller, env, ctx) {
      ctx.waitUntil(runAutomation(env, deps.fetch, deps.push(env), deps.now()));
    },
  };
}

const fetchLive: FetchLike = (input, init) => fetch(input, init);
const nowLive = () => Math.floor(Date.now() / 1000);
// Un expéditeur par environnement : ses jetons APNs et Google restent en
// mémoire le temps de leur validité.
const senders = new WeakMap<Env, PushSender>();

export default createHandler({
  keySets: remoteKeySets(),
  fetch: fetchLive,
  now: nowLive,
  push: (env) => {
    let sender = senders.get(env);
    if (!sender) {
      sender = new LivePushSender(env, fetchLive, nowLive);
      senders.set(env, sender);
    }
    return sender;
  },
});
