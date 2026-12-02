import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import type { AdminRequest } from "../src/admin";
import { NOW, bootstrapAdmin, call, pushes, setNow, signIn, signInMember, type SessionBody } from "./fakes";

// Les demandes sont écrites directement dans D1 : leur création par la
// watchlist est testée dans watchlist.test.ts.

let admin: SessionBody;
let member: SessionBody;
let other: SessionBody;

async function newMember(subject: string, name: string): Promise<SessionBody> {
  return signInMember("google", { subject, givenName: name });
}

beforeAll(async () => {
  admin = await bootstrapAdmin();
  member = await newMember("membre-camille", "Camille");
  other = await newMember("membre-sam", "Sam");
});

const MOVIE_ID = "11111111-1111-4111-8111-111111111111";
const SERIES_ID = "22222222-2222-4222-8222-222222222222";
const UNKNOWN_ID = "99999999-9999-4999-8999-999999999999";

async function addRequest(id: string, mediaType: "movie" | "tv", tmdbId: number, status = "requested", createdAt = NOW) {
  await env.DB.prepare(
    `INSERT INTO requests (id, media_type, tmdb_id, title, poster_path, year, status, created_at, updated_at)
     VALUES (?, ?, ?, ?, '/p.jpg', 2020, ?, ?, ?)`,
  )
    .bind(id, mediaType, tmdbId, `Titre ${tmdbId}`, status, createdAt, createdAt)
    .run();
}

async function follow(session: SessionBody, requestId: string, mediaType: "movie" | "tv", tmdbId: number, seasons: number[] | null) {
  await env.DB.prepare(
    `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)`,
  )
    .bind(session.user.id, mediaType, tmdbId, requestId, seasons ? JSON.stringify(seasons) : null, NOW, NOW)
    .run();
}

beforeEach(async () => {
  setNow(NOW);
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items"),
    env.DB.prepare("DELETE FROM requests"),
    env.DB.prepare("DELETE FROM credentials"),
  ]);
  await addRequest(MOVIE_ID, "movie", 603, "requested", NOW - 100);
  await addRequest(SERIES_ID, "tv", 95396, "requested", NOW - 50);
  await follow(member, MOVIE_ID, "movie", 603, null);
  await follow(member, SERIES_ID, "tv", 95396, [1]);
  await follow(other, SERIES_ID, "tv", 95396, [2, 3]);
});

const errorOf = async (response: Response) => ((await response.json()) as { error: string }).error;

async function queue(query = ""): Promise<AdminRequest[]> {
  const response = await call("GET", `/v1/admin/requests${query}`, undefined, admin.access_token);
  expect(response.status).toBe(200);
  return ((await response.json()) as { requests: AdminRequest[] }).requests;
}

describe("accès", () => {
  it("refuse toute route admin sans session", async () => {
    expect((await call("GET", "/v1/admin/requests")).status).toBe(401);
    expect((await call("GET", "/v1/admin/settings")).status).toBe(401);
  });

  it("refuse toute route admin à un membre", async () => {
    for (const [method, path] of [
      ["GET", "/v1/admin/requests"],
      ["GET", "/v1/admin/settings"],
      ["PUT", "/v1/admin/settings"],
      ["GET", "/v1/admin/members"],
      ["POST", `/v1/admin/members/${MOVIE_ID}/approve`],
      ["GET", "/v1/admin/allowed-emails"],
      ["POST", `/v1/admin/requests/${MOVIE_ID}/refuse`],
    ] as const) {
      const body = method === "GET" ? undefined : method === "PUT" ? { settings: "{}" } : {};
      const response = await call(method, path, body, member.access_token);
      expect(response.status, `${method} ${path}`).toBe(403);
      expect(await errorOf(response)).toBe("forbidden");
    }
  });

  it("ne connaît pas les chemins inventés", async () => {
    expect((await call("GET", "/v1/admin/requests/pas-un-id/start", undefined, admin.access_token)).status).toBe(404);
    expect((await call("PATCH", "/v1/admin/settings", {}, admin.access_token)).status).toBe(404);
  });
});

describe("file des demandes", () => {
  it("liste les demandes à traiter, plus anciennes d'abord, avec leurs suiveurs", async () => {
    const requests = await queue();
    expect(requests.map((r) => r.id)).toEqual([MOVIE_ID, SERIES_ID]);
    const series = requests[1]!;
    expect(series.followers.map((f) => f.display_name).sort()).toEqual(["Camille", "Sam"]);
    expect(series.seasons).toEqual([1, 2, 3]);
    expect(requests[0]!.seasons).toBeNull();
  });

  it("une série voulue entière par quelqu'un se cherche entière", async () => {
    await env.DB.prepare("UPDATE watchlist_items SET seasons = NULL WHERE user_id = ? AND tmdb_id = 95396")
      .bind(other.user.id)
      .run();
    const series = (await queue()).find((r) => r.id === SERIES_ID)!;
    expect(series.seasons).toBeNull();
  });

  it("ignore les suiveurs qui ont retiré le titre", async () => {
    await env.DB.prepare("UPDATE watchlist_items SET deleted_at = ? WHERE user_id = ? AND tmdb_id = 95396")
      .bind(NOW, other.user.id)
      .run();
    const series = (await queue()).find((r) => r.id === SERIES_ID)!;
    expect(series.followers.map((f) => f.display_name)).toEqual(["Camille"]);
    expect(series.seasons).toEqual([1]);
  });

  it("filtre par état et refuse un état inconnu", async () => {
    await addRequest("33333333-3333-4333-8333-333333333333", "movie", 1, "available");
    expect((await queue()).length).toBe(2);
    expect((await queue("?status=available")).map((r) => r.tmdb_id)).toEqual([1]);
    expect((await queue("?status=all")).length).toBe(3);
    expect((await call("GET", "/v1/admin/requests?status=perdu", undefined, admin.access_token)).status).toBe(400);
  });
});

describe("traitement", () => {
  const action = (id: string, verb: string, body: unknown = {}) =>
    call("POST", `/v1/admin/requests/${id}/${verb}`, body, admin.access_token);

  it("envoie : la demande passe en cours avec le nom de la release", async () => {
    setNow(NOW + 60);
    const hash = "A".repeat(40);
    const response = await action(MOVIE_ID, "start", { release_title: "Film.2020.MULTi.1080p", torrent_hash: hash });
    expect(response.status).toBe(200);
    const { request } = (await response.json()) as { request: AdminRequest };
    expect(request.status).toBe("in_progress");
    expect(request.release_title).toBe("Film.2020.MULTi.1080p");
    expect(request.torrent_hash).toBe("a".repeat(40));
    expect(request.handled_at).toBe(NOW + 60);
    expect(request.updated_at).toBe(NOW + 60);
    // Le membre le voit dans sa watchlist.
    const list = await call("GET", "/v1/watchlist", undefined, member.access_token);
    const items = ((await list.json()) as { items: { tmdb_id: number; status: string }[] }).items;
    expect(items.find((i) => i.tmdb_id === 603)?.status).toBe("in_progress");
  });

  it("refuse avec un motif, puis rouvre", async () => {
    let response = await action(SERIES_ID, "refuse", { reason: "Pas disponible en français" });
    expect(response.status).toBe(200);
    let { request } = (await response.json()) as { request: AdminRequest };
    expect(request.status).toBe("refused");
    expect(request.refusal_reason).toBe("Pas disponible en français");
    response = await action(SERIES_ID, "reopen");
    ({ request } = (await response.json()) as { request: AdminRequest });
    expect(request.status).toBe("requested");
    expect(request.refusal_reason).toBeNull();
  });

  it("refuse sans motif", async () => {
    const response = await action(SERIES_ID, "refuse");
    expect(((await response.json()) as { request: AdminRequest }).request.refusal_reason).toBeNull();
  });

  it("une demande déjà disponible ne se traite plus : conflit", async () => {
    await env.DB.prepare("UPDATE requests SET status = 'available' WHERE id = ?").bind(MOVIE_ID).run();
    const response = await action(MOVIE_ID, "start", { release_title: "Film" });
    expect(response.status).toBe(409);
    expect(await errorOf(response)).toBe("conflict");
    expect((await action(MOVIE_ID, "refuse")).status).toBe(409);
  });

  it("un « disponible » posé par erreur se rouvre", async () => {
    await action(MOVIE_ID, "start", { release_title: "Film.2020.1080p" });
    expect((await action(MOVIE_ID, "available")).status).toBe(200);
    const response = await action(MOVIE_ID, "reopen");
    expect(response.status).toBe(200);
    const { request } = (await response.json()) as { request: AdminRequest };
    expect(request).toMatchObject({ status: "requested", release_title: null });
    expect((await action(MOVIE_ID, "reopen")).status).toBe(409);
  });

  it("marque disponible une demande déjà sur Plex, en gardant la release", async () => {
    await action(MOVIE_ID, "start", { release_title: "Film.2020.1080p" });
    setNow(NOW + 120);
    const response = await action(MOVIE_ID, "available");
    expect(response.status).toBe(200);
    const { request } = (await response.json()) as { request: AdminRequest };
    expect(request).toMatchObject({ status: "available", release_title: "Film.2020.1080p", handled_at: NOW + 120 });
    expect((await action(MOVIE_ID, "available")).status).toBe(409);
    expect((await action(UNKNOWN_ID, "available")).status).toBe(404);
    // Réservé à l'administrateur.
    const denied = await call("POST", `/v1/admin/requests/${SERIES_ID}/available`, {}, member.access_token);
    expect(denied.status).toBe(403);
  });

  it("une demande disparue : introuvable", async () => {
    expect((await action(UNKNOWN_ID, "refuse")).status).toBe(404);
  });

  it("valide le corps", async () => {
    expect((await action(MOVIE_ID, "start", {})).status).toBe(400);
    expect((await action(MOVIE_ID, "start", { release_title: "x", torrent_hash: "zz" })).status).toBe(400);
    expect((await action(MOVIE_ID, "refuse", { reason: "x".repeat(201) })).status).toBe(400);
  });
});

describe("vider la file", () => {
  it("supprime demandes, watchlists et traces de notification, sans toucher aux comptes", async () => {
    await env.DB.prepare(
      "INSERT INTO notified (event_key, media_type, tmdb_id, created_at) VALUES ('movie:603', 'movie', 603, ?)",
    )
      .bind(NOW)
      .run();
    const users = await env.DB.prepare("SELECT COUNT(*) AS n FROM users").first<{ n: number }>();

    expect((await call("POST", "/v1/admin/requests/clear", {}, admin.access_token)).status).toBe(400);
    expect((await call("POST", "/v1/admin/requests/clear", { confirm: true }, member.access_token)).status).toBe(403);

    const response = await call("POST", "/v1/admin/requests/clear", { confirm: true }, admin.access_token);
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ requests: 2, people: 2 });
    for (const table of ["requests", "watchlist_items", "notified"]) {
      expect((await env.DB.prepare(`SELECT COUNT(*) AS n FROM ${table}`).first<{ n: number }>())?.n).toBe(0);
    }
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM users").first<{ n: number }>()).toEqual(users);
    const list = await call("GET", "/v1/watchlist", undefined, member.access_token);
    expect(((await list.json()) as { items: unknown[] }).items).toEqual([]);
  });
});

describe("vider la file et titres « Vu »", () => {
  it("garde les titres « Vu » des comptes en mode Plex", async () => {
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, title, added_at, updated_at, watched_at)
       VALUES (?, 'movie', 27205, 'Inception', ?, ?, ?)`,
    )
      .bind(member.user.id, NOW, NOW, NOW)
      .run();
    const response = await call("POST", "/v1/admin/requests/clear", { confirm: true }, admin.access_token);
    expect(await response.json()).toEqual({ requests: 2, people: 2 });
    const left = await env.DB.prepare("SELECT user_id, tmdb_id FROM watchlist_items").all<{ user_id: string; tmdb_id: number }>();
    expect(left.results).toEqual([{ user_id: member.user.id, tmdb_id: 27205 }]);
  });
});

describe("réglages chiffrés", () => {
  const settings = JSON.stringify({ sources: [{ id: "a", name: "Maison", url: "https://indexer.test/1/api", api_key: "secret-key" }] });

  it("garde les réglages chiffrés et les rend à l'administrateur", async () => {
    let response = await call("GET", "/v1/admin/settings", undefined, admin.access_token);
    expect(await response.json()).toEqual({ settings: null, updated_at: null });

    response = await call("PUT", "/v1/admin/settings", { settings }, admin.access_token);
    expect(response.status).toBe(200);

    const row = await env.DB.prepare("SELECT iv, ciphertext FROM credentials WHERE user_id = ?")
      .bind(admin.user.id)
      .first<{ iv: string; ciphertext: string }>();
    expect(row).not.toBeNull();
    expect(row!.ciphertext).not.toContain("secret-key");
    expect(row!.ciphertext).not.toContain("indexer");

    response = await call("GET", "/v1/admin/settings", undefined, admin.access_token);
    expect(await response.json()).toEqual({ settings, updated_at: NOW });
  });

  it("un texte chiffré déplacé sur un autre compte ne se déchiffre pas", async () => {
    await call("PUT", "/v1/admin/settings", { settings }, admin.access_token);
    const row = await env.DB.prepare("SELECT iv, ciphertext FROM credentials WHERE user_id = ?")
      .bind(admin.user.id)
      .first<{ iv: string; ciphertext: string }>();
    // Promu administrateur, un autre compte ne lit pas les réglages du premier.
    await env.DB.prepare("UPDATE users SET role = 'admin' WHERE id = ?").bind(other.user.id).run();
    await env.DB.prepare("INSERT INTO credentials (user_id, iv, ciphertext, updated_at) VALUES (?, ?, ?, ?)")
      .bind(other.user.id, row!.iv, row!.ciphertext, NOW)
      .run();
    const response = await call("GET", "/v1/admin/settings", undefined, other.access_token);
    expect(response.status).toBe(500);
    await env.DB.prepare("UPDATE users SET role = 'member' WHERE id = ?").bind(other.user.id).run();
  });

  it("sans clé de chiffrement configurée, rien n'est gardé", async () => {
    const { CREDENTIALS_KEY: _unused, ...withoutKey } = env;
    const response = await call("PUT", "/v1/admin/settings", { settings }, admin.access_token, withoutKey);
    expect(response.status).toBe(503);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM credentials").first("n")).toBe(0);
  });

  it("efface les réglages", async () => {
    await call("PUT", "/v1/admin/settings", { settings }, admin.access_token);
    expect((await call("DELETE", "/v1/admin/settings", undefined, admin.access_token)).status).toBe(204);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM credentials").first("n")).toBe(0);
  });

  it("refuse des réglages vides ou trop longs", async () => {
    expect((await call("PUT", "/v1/admin/settings", { settings: "" }, admin.access_token)).status).toBe(400);
    expect((await call("PUT", "/v1/admin/settings", { settings: "x".repeat(12_001) }, admin.access_token)).status).toBe(400);
  });

  it("disparaissent avec le compte", async () => {
    await env.DB.prepare("INSERT INTO credentials (user_id, iv, ciphertext, updated_at) VALUES (?, 'a', 'b', ?)")
      .bind(other.user.id, NOW)
      .run();
    await env.DB.prepare("DELETE FROM users WHERE id = ?").bind(other.user.id).run();
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM credentials WHERE user_id = ?").bind(other.user.id).first("n")).toBe(0);
    other = await newMember("membre-sam-bis", "Sam");
  });
});

describe("accès des comptes", () => {
  interface MemberRow {
    id: string;
    role: string;
    display_name: string | null;
    status: string;
    plex_mode: boolean;
    email: string | null;
  }
  const members = async () =>
    ((await (await call("GET", "/v1/admin/members", undefined, admin.access_token)).json()) as { members: MemberRow[] })
      .members;
  const decide = (id: string, verb: "approve" | "refuse" | "associate" | "dissociate") =>
    call("POST", `/v1/admin/members/${id}/${verb}`, {}, admin.access_token);

  /** Nouveau compte libre, créé par une simple connexion. */
  async function stranger(subject: string, email?: string): Promise<SessionBody> {
    const response = await signIn("google", { subject, givenName: "Lina", ...(email ? { email } : {}) });
    return response.json();
  }

  it("liste l'administrateur, puis le cercle, puis les comptes libres, les plus récents d'abord", async () => {
    setNow(NOW + 60);
    const free = await stranger("libre-liste", "lina@example.com");
    const list = await members();
    expect(list[0]).toMatchObject({ role: "admin", status: "active", plex_mode: true });
    // Le cercle ne sort jamais de la liste, quel que soit le nombre de comptes libres.
    const modes = list.map((m) => m.plex_mode);
    expect(modes).toEqual([...modes].sort((a, b) => Number(b) - Number(a)));
    expect(list.find((m) => m.id === member.user.id)).toMatchObject({ plex_mode: true });
    expect(list.find((m) => !m.plex_mode)).toMatchObject({
      id: free.user.id,
      status: "active",
      email: "lina@example.com",
      display_name: "Lina",
    });
  });

  it("cherche un compte par son prénom ou son adresse", async () => {
    const found = await stranger("cherche-1", "zoe.martin@example.com");
    await stranger("cherche-2", "zoe_dupont@example.org");
    const search = async (q: string) =>
      (
        (await (
          await call("GET", `/v1/admin/members?q=${encodeURIComponent(q)}`, undefined, admin.access_token)
        ).json()) as { members: MemberRow[] }
      ).members.map((m) => m.email);
    expect(await search("ZOE.MARTIN")).toEqual(["zoe.martin@example.com"]);
    expect((await search("  zoe ")).sort()).toEqual(["zoe.martin@example.com", "zoe_dupont@example.org"]);
    // `_` et `%` sont cherchés tels quels, jamais comme jokers.
    expect(await search("zoe_")).toEqual(["zoe_dupont@example.org"]);
    expect(await search("%")).toEqual([]);
    expect(await search("Lina")).toContain("zoe.martin@example.com");
    expect((await search("")).length).toBeGreaterThan(2);
    // Ni la casse ni les accents ne comptent, même hors ASCII.
    await env.DB.prepare("UPDATE users SET display_name = 'Élodie' WHERE id = ?").bind(found.user.id).run();
    expect(await search("élodie")).toEqual(["zoe.martin@example.com"]);
    expect(await search("ELODIE")).toEqual(["zoe.martin@example.com"]);
    expect(await search("élodie")).toEqual(await search("Elodie"));
    expect(await search("*")).toEqual([]);
    // Recherche longue : pas de motif LIKE ou GLOB, limités à 50 octets sur D1.
    expect(await search("é".repeat(100))).toEqual([]);
    expect(found.user.plex_mode).toBe(false);
  });

  it("donne l'activité de chaque compte pour sa fiche", async () => {
    await env.DB.prepare("UPDATE requests SET status = 'available' WHERE id = ?").bind(MOVIE_ID).run();
    await env.DB.prepare("UPDATE users SET ai_consent_at = ? WHERE id = ?").bind(NOW, member.user.id).run();
    await env.DB.prepare("INSERT OR REPLACE INTO picks (user_id, titles, generated_at) VALUES (?, '[]', ?)")
      .bind(member.user.id, NOW - 10)
      .run();
    await call("PUT", "/v1/devices", { platform: "android", token: "fcm-fiche_ABCDEFGHIJKLMNOPQRSTUVWX" }, member.access_token);
    const camille = (await members()).find((m) => m.id === member.user.id) as unknown as Record<string, unknown>;
    expect(camille).toMatchObject({
      providers: ["google"],
      platforms: ["android"],
      watchlist_count: 2,
      available_count: 1,
      waiting_count: 1,
      ai_consent: true,
      picks_at: NOW - 10,
    });
    expect(typeof camille.last_seen_at).toBe("number");
    const sam = (await members()).find((m) => m.id === other.user.id) as unknown as Record<string, unknown>;
    expect(sam).toMatchObject({ platforms: [], watchlist_count: 1, available_count: 0, waiting_count: 1, ai_consent: false, picks_at: null });
    await env.DB.prepare("DELETE FROM picks WHERE user_id = ?").bind(member.user.id).run();
    await env.DB.prepare("UPDATE users SET ai_consent_at = NULL WHERE id = ?").bind(member.user.id).run();
  });

  it("associe un compte libre : sa watchlist entière devient des demandes", async () => {
    const free = await stranger("libre-associe");
    for (const [mediaType, tmdbId, title] of [
      ["movie", 603, "Matrix"],
      ["movie", 27205, "Inception"],
    ] as const) {
      await env.DB.prepare(
        `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, title, poster_path, year, added_at, updated_at)
         VALUES (?, ?, ?, NULL, NULL, ?, '/p.jpg', 2010, ?, ?)`,
      )
        .bind(free.user.id, mediaType, tmdbId, title, NOW, NOW)
        .run();
    }
    expect(await queue()).toHaveLength(2);
    const response = await decide(free.user.id, "associate");
    expect(await response.json()).toEqual({ requests: 2 });
    // Matrix rejoint la demande existante ; Inception en crée une.
    const titles = (await queue()).map((r) => [r.tmdb_id, r.followers.length]);
    expect(titles).toEqual(expect.arrayContaining([[603, 2], [27205, 1]]));
    expect((await members()).find((m) => m.id === free.user.id)?.plex_mode).toBe(true);
    // Associer de nouveau ne change rien.
    expect(await (await decide(free.user.id, "associate")).json()).toEqual({ requests: 0 });
  });

  it("termine une association interrompue quand on la relance", async () => {
    const free = await stranger("libre-interrompu");
    // Comme après une coupure : le compte est en mode Plex, son entrée sans demande.
    await env.DB.prepare("UPDATE users SET plex_mode = 1 WHERE id = ?").bind(free.user.id).run();
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, title, poster_path, year, added_at, updated_at)
       VALUES (?, 'movie', 27205, NULL, NULL, 'Inception', NULL, 2010, ?, ?)`,
    )
      .bind(free.user.id, NOW, NOW)
      .run();
    const items = async () =>
      ((await (await call("GET", "/v1/watchlist", undefined, free.access_token)).json()) as { items: unknown[] }).items;
    expect(await items()).toHaveLength(0);
    expect(await (await decide(free.user.id, "associate")).json()).toEqual({ requests: 1 });
    expect(await items()).toHaveLength(1);
  });

  it("ne relance pas la recherche d'une série dont les saisons cherchées ne changent pas", async () => {
    const free = await stranger("libre-serie");
    await env.DB.prepare("UPDATE requests SET candidate_title = 'Release trouvée' WHERE id = ?").bind(SERIES_ID).run();
    const series = await env.DB.prepare("SELECT tmdb_id FROM requests WHERE id = ?").bind(SERIES_ID).first<{ tmdb_id: number }>();
    const wanted = await env.DB.prepare(
      "SELECT seasons FROM watchlist_items WHERE request_id = ? AND deleted_at IS NULL LIMIT 1",
    )
      .bind(SERIES_ID)
      .first<{ seasons: string | null }>();
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, title, poster_path, year, added_at, updated_at)
       VALUES (?, 'tv', ?, NULL, ?, 'Série', NULL, 2020, ?, ?)`,
    )
      .bind(free.user.id, series?.tmdb_id ?? 0, wanted?.seasons ?? null, NOW, NOW)
      .run();
    const candidate = async () =>
      (await env.DB.prepare("SELECT candidate_title FROM requests WHERE id = ?").bind(SERIES_ID).first<{ candidate_title: string | null }>())
        ?.candidate_title;
    await decide(free.user.id, "associate");
    expect(await candidate()).toBe("Release trouvée");
    await decide(free.user.id, "dissociate");
    expect(await candidate()).toBe("Release trouvée");
  });

  it("dissocie un compte : sa watchlist redevient personnelle, ses demandes seules disparaissent", async () => {
    const removed = await newMember("membre-dissocie", "Noé");
    await env.DB.prepare("UPDATE users SET plex_account_id = 77, plex_account_name = 'noe' WHERE id = ?").bind(removed.user.id).run();
    await addRequest(UNKNOWN_ID, "movie", 27205);
    await follow(removed, UNKNOWN_ID, "movie", 27205, null);
    await follow(removed, MOVIE_ID, "movie", 603, null);
    await env.DB.prepare("UPDATE watchlist_items SET title = 'Inception' WHERE user_id = ?").bind(removed.user.id).run();

    expect((await decide(removed.user.id, "dissociate")).status).toBe(204);
    const queued = await queue();
    expect(queued.map((r) => r.tmdb_id)).not.toContain(27205);
    expect(queued.find((r) => r.tmdb_id === 603)?.followers).toHaveLength(1);
    const items = ((await (await call("GET", "/v1/watchlist", undefined, removed.access_token)).json()) as {
      items: { tmdb_id: number; status: string }[];
    }).items;
    expect(items.map((i) => [i.tmdb_id, i.status]).sort()).toEqual([
      [27205, "saved"],
      [603, "saved"],
    ]);
    const user = await env.DB.prepare("SELECT plex_mode, plex_account_id FROM users WHERE id = ?")
      .bind(removed.user.id)
      .first<{ plex_mode: number; plex_account_id: number | null }>();
    expect(user).toEqual({ plex_mode: 0, plex_account_id: null });
  });

  it("ne relie pas un compte libre à un compte Plex", async () => {
    const free = await stranger("libre-plex");
    const response = await call("PUT", `/v1/admin/members/${free.user.id}/plex`, { account_id: 5, account_name: "lina" }, admin.access_token);
    expect(await errorOf(response)).toBe("conflict");
  });

  it("« Vider les demandes » garde les watchlists personnelles", async () => {
    const free = await stranger("libre-vider");
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, title, added_at, updated_at) VALUES (?, 'movie', 603, 'Matrix', ?, ?)`,
    )
      .bind(free.user.id, NOW, NOW)
      .run();
    expect((await call("POST", "/v1/admin/requests/clear", { confirm: true }, admin.access_token)).status).toBe(200);
    const left = await env.DB.prepare("SELECT user_id FROM watchlist_items").all<{ user_id: string }>();
    expect(left.results.map((r) => r.user_id)).toEqual([free.user.id]);
  });

  it("bloque un compte, qui n'a plus rien, puis le débloque", async () => {
    const blocked = await stranger("libre-bloque");
    expect((await decide(blocked.user.id, "refuse")).status).toBe(204);
    expect(await errorOf(await call("GET", "/v1/watchlist", undefined, blocked.access_token))).toBe("access_refused");
    const me = (await (await call("GET", "/v1/me", undefined, blocked.access_token)).json()) as SessionBody;
    expect(me.user.status).toBe("refused");
    expect((await decide(blocked.user.id, "approve")).status).toBe(204);
    expect((await call("GET", "/v1/watchlist", undefined, blocked.access_token)).status).toBe(200);

    const removed = await newMember("membre-retire", "Noé");
    expect((await decide(removed.user.id, "refuse")).status).toBe(204);
    expect(await errorOf(await call("GET", "/v1/watchlist", undefined, removed.access_token))).toBe("access_refused");
  });

  it("un compte bloqué ne revient pas associé par son adresse", async () => {
    await call("POST", "/v1/admin/allowed-emails", { email: "retire@example.com" }, admin.access_token);
    const friend = (await (await signIn("google", { subject: "retire", email: "retire@example.com" })).json()) as SessionBody;
    expect(friend.user.plex_mode).toBe(true);
    expect((await decide(friend.user.id, "refuse")).status).toBe(204);
    // La personne supprime son compte et se reconnecte : compte libre, comme une inconnue.
    expect((await call("DELETE", "/v1/me", {}, friend.access_token)).status).toBe(204);
    const again = (await (await signIn("google", { subject: "retire", email: "retire@example.com" })).json()) as SessionBody;
    expect(again.user).toMatchObject({ status: "active", plex_mode: false });
  });

  it("ne change ni l'état ni le mode d'un administrateur, ni d'un compte inconnu", async () => {
    expect(await errorOf(await decide(admin.user.id, "refuse"))).toBe("conflict");
    expect(await errorOf(await decide(admin.user.id, "dissociate"))).toBe("conflict");
    expect(await errorOf(await decide(UNKNOWN_ID, "approve"))).toBe("not_found");
    expect(await errorOf(await decide(UNKNOWN_ID, "associate"))).toBe("not_found");
  });

  it("passe le compte de démonstration en mode libre, puis de nouveau en mode Plex", async () => {
    // Son identifiant fixe (« demo ») n'est pas un UUID : les routes des comptes l'acceptent quand même.
    const demo = (await (await call("POST", "/v1/auth/demo", { code: env.DEMO_CODE })).json()) as SessionBody;
    const modeOf = async () => (await members()).find((m) => m.id === "demo")?.plex_mode;
    expect(await modeOf()).toBe(true);

    expect((await decide("demo", "dissociate")).status).toBe(204);
    expect(await modeOf()).toBe(false);
    // Un compte libre ne peut plus être relié à un compte Plex (l'historique ne sert qu'au mode Plex).
    const link = await call("PUT", "/v1/admin/members/demo/plex", { account_id: 1, account_name: "x" }, admin.access_token);
    expect(link.status).toBe(409);

    expect((await decide("demo", "associate")).status).toBe(200);
    expect(await modeOf()).toBe(true);
    expect((await call("GET", "/v1/me", undefined, demo.access_token)).status).toBe(200);
  });

  it("n'ouvre pas les routes des comptes à un autre identifiant que celui de la démonstration", async () => {
    expect((await decide("demo2", "dissociate")).status).toBe(404);
    expect((await decide("DEMO", "associate")).status).toBe(404);
  });
});

describe("adresses associées d'avance", () => {
  const emails = async () =>
    ((await (await call("GET", "/v1/admin/allowed-emails", undefined, admin.access_token)).json()) as {
      emails: { email: string }[];
    }).emails.map((e) => e.email);

  it("met en mode Plex d'emblée le compte de cette adresse", async () => {
    const response = await call("POST", "/v1/admin/allowed-emails", { email: " Demo@Example.com " }, admin.access_token);
    expect(response.status).toBe(201);
    expect(await emails()).toContain("demo@example.com");
    const demo = (await (await signIn("google", { subject: "demo", email: "demo@example.com" })).json()) as SessionBody;
    expect(demo.user).toMatchObject({ status: "active", plex_mode: true });
  });

  it("associe tout de suite un compte libre qui a déjà cette adresse", async () => {
    const free = (await (await signIn("google", { subject: "deja-la", email: "deja@example.com" })).json()) as SessionBody;
    expect(free.user.plex_mode).toBe(false);
    const response = await call("POST", "/v1/admin/allowed-emails", { email: "deja@example.com" }, admin.access_token);
    expect(await response.json()).toEqual({ email: "deja@example.com", approved: 1 });
    const me = (await (await call("GET", "/v1/me", undefined, free.access_token)).json()) as SessionBody;
    expect(me.user.plex_mode).toBe(true);
  });

  it("oublie une adresse : le compte créé ensuite est libre", async () => {
    await call("POST", "/v1/admin/allowed-emails", { email: "oubli@example.com" }, admin.access_token);
    expect((await call("DELETE", "/v1/admin/allowed-emails", { email: "oubli@example.com" }, admin.access_token)).status).toBe(204);
    expect(await emails()).not.toContain("oubli@example.com");
    const later = (await (await signIn("google", { subject: "oubli", email: "oubli@example.com" })).json()) as SessionBody;
    expect(later.user).toMatchObject({ status: "active", plex_mode: false });
  });

  it("refuse ce qui n'est pas une adresse", async () => {
    expect(await errorOf(await call("POST", "/v1/admin/allowed-emails", { email: "pas-une-adresse" }, admin.access_token))).toBe(
      "invalid_request",
    );
  });
});
