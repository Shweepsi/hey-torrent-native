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

/** Un torrent envoyé par l'app, tel que qBittorrent le voit. */
export interface QbitTorrent {
  name: string;
  /** État brut de qBittorrent (`downloading`, `stalledDL`, `error`…). */
  state: string;
  /** De 0 à 1. */
  progress: number;
  size: number;
  addedAt: number;
  /** Demande d'origine, lue dans l'étiquette `hw-<id>`. */
  requestId: string | null;
}

/** Lit une entrée de `torrents/info` ; `null` si elle est illisible. */
function torrentOf(value: unknown): QbitTorrent | null {
  if (typeof value !== "object" || value === null) return null;
  const { name, state, progress, size, added_on: addedOn, tags } = value as Record<string, unknown>;
  if (typeof name !== "string" || typeof state !== "string" || typeof progress !== "number") return null;
  const tag = (typeof tags === "string" ? tags : "")
    .split(",")
    .map((t) => t.trim())
    .find((t) => t.startsWith(REQUEST_TAG_PREFIX));
  return {
    name,
    state,
    progress: Math.min(1, Math.max(0, progress)),
    size: typeof size === "number" && size > 0 ? size : 0,
    addedAt: typeof addedOn === "number" ? addedOn : 0,
    requestId: tag?.slice(REQUEST_TAG_PREFIX.length) || null,
  };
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

  private async call(route: string, body?: URLSearchParams | FormData, query: Record<string, string> = {}): Promise<Response> {
    const url = new URL(this.base);
    url.pathname = `${url.pathname.replace(/\/+$/, "")}${route}`;
    for (const [name, value] of Object.entries(query)) url.searchParams.set(name, value);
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

  /** Lecture d'une route JSON. */
  private async json(route: string, query: Record<string, string> = {}): Promise<unknown> {
    const response = await this.call(route, undefined, query);
    const body = await Client.text(response);
    if (response.status === 401 || response.status === 403) throw new QbitError("auth_failed");
    if (!response.ok) throw new QbitError("unreachable");
    try {
      return JSON.parse(body);
    } catch {
      throw new QbitError("unreachable");
    }
  }

  /** Noms des catégories existantes, triés sans tenir compte de la casse. */
  async categories(): Promise<string[]> {
    const parsed = await this.json("/api/v2/torrents/categories");
    // Un objet `{ "nom": { "name": …, "savePath": … } }` : seuls les noms comptent.
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) return [];
    return Object.keys(parsed)
      .map((name) => name.trim())
      .filter((name) => name.length > 0 && name.length <= 100 && !/[\\\n\r]/.test(name))
      .sort((a, b) => a.localeCompare(b, "fr", { sensitivity: "base" }));
  }

  /** Torrents envoyés par l'app. */
  async torrents(): Promise<QbitTorrent[]> {
    const parsed = await this.json("/api/v2/torrents/info", { tag: APP_TAG });
    if (!Array.isArray(parsed)) throw new QbitError("unreachable");
    return parsed.map(torrentOf).filter((t) => t !== null);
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

/**
 * Session d'un passage : une seule connexion pour la lecture des catégories
 * et les envois. Chaque méthode rend l'issue au lieu de lever.
 */
export class QbitSession {
  private readonly client: Client;
  private connected = false;

  constructor(fetcher: FetchLike, connection: QbitConnection) {
    this.client = new Client(fetcher, connection);
  }

  private async run<T>(action: () => Promise<T>): Promise<T | Exclude<QbitResult, "ok">> {
    try {
      if (!this.connected) {
        await this.client.login();
        this.connected = true;
      }
      return await action();
    } catch (error) {
      if (error instanceof QbitError) return error.result;
      return "unreachable";
    }
  }

  /** Catégories existantes, ou la raison de l'échec. */
  categories(): Promise<string[] | Exclude<QbitResult, "ok">> {
    return this.run(() => this.client.categories());
  }

  /** Torrents envoyés par l'app, ou la raison de l'échec. */
  torrents(): Promise<QbitTorrent[] | Exclude<QbitResult, "ok">> {
    return this.run(() => this.client.torrents());
  }

  /** Ajoute un torrent dans sa catégorie (créée au besoin), avec les étiquettes de l'app. */
  add(torrent: NewTorrent): Promise<QbitResult> {
    return this.run(async () => {
      await this.client.add(torrent);
      return "ok" as const;
    });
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
