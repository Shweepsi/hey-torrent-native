/**
 * Envoi d'une release à qBittorrent par le Worker (envoi automatique du choix
 * de Claude). Version réduite du client du cœur
 * (`core/src/admin/qbittorrent.rs`) : connexion, catégorie créée au besoin,
 * ajout avec les étiquettes de l'app. Mêmes routes en v4 et v5.
 *
 * Ni l'adresse, ni les identifiants, ni le lien ne sont journalisés.
 */
import type { FetchLike } from "./apple";

/** Délai maximal d'un appel à qBittorrent. */
export const QBIT_TIMEOUT_MS = 10_000;

/** Étiquette posée sur tout ce qu'envoie HeyWatchlist, comme dans le cœur. */
export const APP_TAG = "heywatchlist";
/** Préfixe de l'étiquette qui désigne la demande (`hw-<id>`). */
const REQUEST_TAG_PREFIX = "hw-";

export type QbitAuth = { kind: "password"; username: string; password: string } | { kind: "bearer"; token: string };

export interface QbitConnection {
  url: string;
  auth: QbitAuth;
}

/** Issue d'un envoi. */
export type QbitResult = "ok" | "auth_failed" | "banned" | "rejected" | "unreachable";

export interface NewTorrent {
  link: string;
  category: string;
  requestId: string;
}

class QbitError extends Error {
  constructor(readonly result: Exclude<QbitResult, "ok">) {
    super(result);
  }
}

/** Client d'un envoi : la connexion n'est ouverte qu'une fois. */
class Client {
  private readonly base: URL;
  private cookie: string | null = null;

  constructor(
    private readonly fetcher: FetchLike,
    private readonly connection: QbitConnection,
  ) {
    this.base = new URL(connection.url.trim());
  }

  private async call(route: string, body?: URLSearchParams | FormData): Promise<Response> {
    const url = new URL(this.base);
    url.pathname = `${url.pathname.replace(/\/+$/, "")}${route}`;
    // Protection CSRF de qBittorrent : `Referer` et `Origin` de son interface.
    const headers: Record<string, string> = { Referer: `${this.base.origin}/`, Origin: this.base.origin };
    if (this.connection.auth.kind === "bearer") headers.Authorization = `Bearer ${this.connection.auth.token.trim()}`;
    if (this.cookie) headers.Cookie = this.cookie;
    try {
      // Jamais de redirection : identifiants et lien ne partent pas ailleurs.
      return await this.fetcher(url.toString(), {
        method: body ? "POST" : "GET",
        headers,
        body: body ?? null,
        redirect: "manual",
        signal: AbortSignal.timeout(QBIT_TIMEOUT_MS),
      });
    } catch {
      throw new QbitError("unreachable");
    }
  }

  private static async text(response: Response): Promise<string> {
    try {
      return await response.text();
    } catch {
      throw new QbitError("unreachable");
    }
  }

  /** Connexion par mot de passe : cookie de session `SID`. */
  async login(): Promise<void> {
    const auth = this.connection.auth;
    if (auth.kind !== "password") return;
    const response = await this.call("/api/v2/auth/login", new URLSearchParams({ username: auth.username, password: auth.password }));
    const body = await Client.text(response);
    if (response.status === 403) throw new QbitError("banned");
    if (response.status === 401 || (response.ok && body.trim() === "Fails.")) throw new QbitError("auth_failed");
    if (!response.ok) throw new QbitError("unreachable");
    const cookies = response.headers.getSetCookie?.() ?? [response.headers.get("set-cookie") ?? ""];
    // Sans cookie : l'interface web n'exige pas de connexion (réseau de confiance).
    this.cookie =
      cookies
        .map((c) => c.split(";")[0]?.trim() ?? "")
        .find((c) => c.startsWith("SID=") || c.includes("_SID=")) ?? null;
  }

  async add(torrent: NewTorrent): Promise<void> {
    // La catégorie existe peut-être déjà (409) : seul un refus d'accès compte.
    const created = await this.call("/api/v2/torrents/createCategory", new URLSearchParams({ category: torrent.category, savePath: "" }));
    await Client.text(created);
    if (created.status === 401 || created.status === 403) throw new QbitError("auth_failed");
    const form = new FormData();
    form.append("urls", torrent.link);
    form.append("category", torrent.category);
    form.append("tags", `${APP_TAG},${REQUEST_TAG_PREFIX}${torrent.requestId}`);
    const response = await this.call("/api/v2/torrents/add", form);
    const body = await Client.text(response);
    if (response.status === 401 || response.status === 403) throw new QbitError("auth_failed");
    if (response.ok && body.trim() === "Fails.") throw new QbitError("rejected");
    if (response.ok) return;
    throw new QbitError([400, 409, 415].includes(response.status) ? "rejected" : "unreachable");
  }
}

/** Ajoute un torrent dans sa catégorie (créée au besoin), avec les étiquettes de l'app. */
export async function addTorrent(fetcher: FetchLike, connection: QbitConnection, torrent: NewTorrent): Promise<QbitResult> {
  try {
    const client = new Client(fetcher, connection);
    await client.login();
    await client.add(torrent);
    return "ok";
  } catch (error) {
    if (error instanceof QbitError) return error.result;
    return "unreachable";
  }
}

/** Empreinte d'un lien magnet (`xt=urn:btih:` en hexadécimal), comme dans le cœur. */
export function magnetHash(link: string): string | undefined {
  if (!link.startsWith("magnet:?")) return undefined;
  for (const pair of link.slice("magnet:?".length).split("&")) {
    const value = pair.startsWith("xt=urn:btih:") ? pair.slice("xt=urn:btih:".length) : undefined;
    if (value && /^[0-9a-f]{40}$/i.test(value)) return value.toLowerCase();
  }
  return undefined;
}
