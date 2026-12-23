import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { DAILY_INTERVAL, MAX_PER_RUN, PLEX_INTERVAL, QUICK_ATTEMPTS, SEARCH_INTERVAL, STALE_AFTER, runAutomation, shortlist } from "../src/autosearch";
import { RECOMMEND_MODEL } from "../src/claude";
import { containsWord, parseFeed } from "../src/torznab";
import { NOW, bootstrapAdmin, call, deps, fetchCalls, pushes, replyToFetch, send, setNow, signInMember, type SessionBody } from "./fakes";

// Sources, Claude, TMDB et Plex sont simulés : adresses en `.test`, clés factices.

const SOURCE = { id: "src-1", name: "Ma source", url: "https://source.test/1", api_key: "cle-source", enabled: true };
const PLEX = { url: "https://plex.test", token: "jeton-plex" };
const ANDROID_TOKEN = "fcm-token_ABCDEFGHIJKLMNOPQRSTUVWXYZ:0123456789";

let admin: SessionBody;
let member: SessionBody;

beforeAll(async () => {
  admin = await bootstrapAdmin();
  member = await signInMember("google", { subject: "membre-auto" });
  const response = await call("PUT", "/v1/devices", { platform: "android", token: ANDROID_TOKEN }, admin.access_token);
  expect(response.status).toBe(204);
});

async function saveSettings(settings: Record<string, unknown>) {
  const response = await call("PUT", "/v1/admin/settings", { settings: JSON.stringify(settings) }, admin.access_token);
  expect(response.status).toBe(200);
}

const AUTO = { sources: [SOURCE], anthropic_api_key: "cle-de-test", release_rules: "MULTi, 15 Go maximum" };

function rss(items: { title: string; size?: number; seeders?: number; link?: string }[]): Response {
  const body = items
    .map(
      (i) => `<item><title><![CDATA[${i.title}]]></title><size>${i.size ?? 1_000_000_000}</size>
        <link>${(i.link ?? "https://source.test/dl?secret=1").replaceAll("&", "&amp;")}</link>
        <torznab:attr name="seeders" value="${i.seeders ?? 10}"/></item>`,
    )
    .join("");
  return new Response(`<?xml version="1.0"?><rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed"><channel>${body}</channel></rss>`);
}

function claudeChoice(choice: string, reason: string, category?: string): Response {
  return Response.json({
    id: "msg_test",
    type: "message",
    role: "assistant",
    model: RECOMMEND_MODEL,
    content: [{ type: "text", text: JSON.stringify({ choice, reason, category }) }],
    stop_reason: "end_turn",
    stop_sequence: null,
    usage: { input_tokens: 500, output_tokens: 40 },
  });
}

interface World {
  tmdb?: Record<string, unknown>;
  feed?: (url: URL) => Response;
  claude?: () => Response;
  plex?: (url: URL) => Response;
  qbit?: (url: URL, init: RequestInit) => Response;
  /** Catégories de qBittorrent ; par défaut aucune. */
  categories?: () => Response;
}

function world(w: World) {
  replyToFetch((raw, init) => {
    const url = new URL(raw);
    if (url.hostname === "api.themoviedb.org") return Response.json(w.tmdb ?? { release_date: "2020-01-01" });
    if (url.hostname === "source.test") return w.feed ? w.feed(url) : rss([]);
    if (url.hostname === "api.anthropic.com") return w.claude ? w.claude() : new Response("{}", { status: 500 });
    if (url.hostname === "plex.test" && w.plex) return w.plex(url);
    if (url.hostname === "qbit.test" && url.pathname.endsWith("/api/v2/torrents/categories")) {
      return w.categories ? w.categories() : Response.json({});
    }
    if (url.hostname === "qbit.test" && w.qbit) return w.qbit(url, init);
    return new Response("{}", { status: 404 });
  });
}

const callsTo = (host: string) => fetchCalls.filter((c) => new URL(c.url).hostname === host);
const run = (now = NOW) => runAutomation(env, deps.fetch, deps.push(env), now);

async function request(id: string, mediaType: "movie" | "tv", tmdbId: number, title: string, createdAt = NOW) {
  await env.DB.prepare(
    `INSERT INTO requests (id, media_type, tmdb_id, title, year, status, created_at, updated_at, waiting_since)
     VALUES (?1, ?2, ?3, ?4, 2024, 'requested', ?5, ?5, ?5)`,
  )
    .bind(id, mediaType, tmdbId, title, createdAt)
    .run();
}

const row = (id: string) =>
  env.DB.prepare(
    "SELECT status, candidate_title, candidate_reason, auto_checked_at, stale_notified_at, release_title, torrent_hash FROM requests WHERE id = ?",
  )
    .bind(id)
    .first<{
      status: string;
      candidate_title: string | null;
      candidate_reason: string | null;
      auto_checked_at: number | null;
      stale_notified_at: number | null;
      release_title: string | null;
      torrent_hash: string | null;
    }>();

async function openIds(): Promise<string[]> {
  const response = await call("GET", "/v1/admin/requests", undefined, admin.access_token);
  return ((await response.json()) as { requests: { id: string }[] }).requests.map((r) => r.id);
}

beforeEach(async () => {
  fetchCalls.length = 0;
  pushes.length = 0;
  setNow(NOW);
  await env.DB.batch([
    env.DB.prepare("DELETE FROM watchlist_items"),
    env.DB.prepare("DELETE FROM requests"),
    env.DB.prepare("DELETE FROM credentials"),
    env.DB.prepare("DELETE FROM tmdb_cache"),
    env.DB.prepare("DELETE FROM library"),
    env.DB.prepare("DELETE FROM notified"),
    env.DB.prepare(
      "UPDATE automation SET searched_at = NULL, source_reports = NULL, assistant_status = NULL, plex_synced_at = NULL, plex_status = NULL, plex_items = NULL",
    ),
  ]);
});

describe("lecture Torznab", () => {
  it("lit noms, tailles, sources, indexeur et lien ; Claude ne voit pas le lien", () => {
    const items = parseFeed(`<rss><channel>
      <item><title>Film &amp; Cie 2024 1080p</title><enclosure url="https://x.test/a" length="2000"/>
        <torznab:attr name="seeders" value="12"/><prowlarrindexer>Indexeur</prowlarrindexer></item>
      <item><title><![CDATA[Autre <b>]]></title><size>5</size></item>
      <item><description>sans titre</description></item>
    </channel></rss>`);
    expect(items).toEqual([
      { title: "Film & Cie 2024 1080p", size_bytes: 2000, seeders: 12, indexer: "Indexeur", link: "https://x.test/a", infohash: undefined },
      { title: "Autre <b>", size_bytes: 5, seeders: undefined, indexer: undefined, link: undefined, infohash: undefined },
    ]);
    expect(JSON.stringify(shortlist(items, []))).not.toContain("x.test");
  });

  it("préfère le magnet au .torrent, et lit l'empreinte", () => {
    const hash = "0123456789ABCDEF0123456789ABCDEF01234567";
    const [item] = parseFeed(`<rss><channel><item><title>Film</title><link>ftp://x.test/a</link>
      <enclosure url="https://x.test/b"/><torznab:attr name="magneturl" value="magnet:?xt=urn:btih:${hash}"/>
      <torznab:attr name="infohash" value="${hash}"/></item></channel></rss>`);
    expect(item?.link).toBe(`magnet:?xt=urn:btih:${hash}`);
    expect(item?.infohash).toBe(hash.toLowerCase());
  });

  it("garde le flux quand une entité numérique ne désigne aucun caractère", () => {
    const items = parseFeed("<rss><channel><item><title>Film &#x110000; &#9999999; &#233;</title></item></channel></rss>");
    expect(items.map((item) => item.title)).toEqual(["Film &#x110000; &#9999999; é"]);
  });

  it("traduit les erreurs Torznab et refuse un document illisible", () => {
    expect(() => parseFeed('<error code="100" description="Clé"/>')).toThrow("auth_failed");
    expect(() => parseFeed('<error code="429"/>')).toThrow("rate_limited");
    expect(() => parseFeed("<html>")).toThrow("invalid_response");
  });

  it("présélection : sans source morte, terme exclu ni doublon, les mieux partagées d'abord", () => {
    const list = shortlist(
      [
        { title: "Film.2024.CAM", seeders: 90 },
        { title: "Film.2024.1080p", seeders: 5 },
        { title: "film.2024.1080p", seeders: 7 },
        { title: "Film.2024.2160p", seeders: 50 },
        { title: "Film.2024.720p", seeders: 0 },
      ],
      ["cam"],
    );
    expect(list.map((c) => [c.id, c.title])).toEqual([
      ["c0", "Film.2024.2160p"],
      ["c1", "Film.2024.1080p"],
    ]);
    expect(containsWord("Film.Camera.2024", "cam")).toBe(false);
  });
});

describe("recherche automatique", () => {
  it("trouve une release, la garde avec sa raison et la met « à traiter »", async () => {
    await saveSettings(AUTO);
    await request("r-film", "movie", 101, "Le Film");
    world({
      tmdb: { release_date: "2024-03-01", original_title: "The Film" },
      feed: () => rss([{ title: "Le.Film.2024.MULTi.1080p", seeders: 30 }]),
      claude: () => claudeChoice("c0", "MULTi en 1080p, petite taille."),
    });
    // Sans release trouvée, la demande n'est pas « à traiter ».
    expect(await openIds()).toEqual([]);

    await run();
    expect(await row("r-film")).toMatchObject({ candidate_title: "Le.Film.2024.MULTi.1080p", candidate_reason: "MULTi en 1080p, petite taille." });
    expect(await openIds()).toEqual(["r-film"]);
    // Titre français et titre original, chacun cherché une fois.
    const searches = callsTo("source.test").map((c) => new URL(c.url));
    expect(searches.map((u) => u.searchParams.get("q"))).toEqual(["Le Film", "The Film"]);
    expect(searches[0]?.pathname).toBe("/1/api");
    expect(searches[0]?.searchParams.get("t")).toBe("movie");
    expect(callsTo("api.anthropic.com")).toHaveLength(1);

    // Une demande servie n'est plus cherchée.
    fetchCalls.length = 0;
    await run(NOW + SEARCH_INTERVAL + 1);
    expect(callsTo("source.test")).toHaveLength(0);

    const status = (await (await call("GET", "/v1/admin/automation", undefined, admin.access_token)).json()) as Record<string, unknown>;
    expect(status).toMatchObject({ searched_at: NOW, sources: [{ id: "src-1", failure: null }], assistant_status: "ok" });
    expect(JSON.stringify(status)).not.toContain("source.test");
  });

  it("« aucune » : recherche reprise dans 6 h, sans rappeler Claude si rien n'a changé", async () => {
    await saveSettings(AUTO);
    await request("r-none", "movie", 102, "Rien");
    world({ feed: () => rss([{ title: "Rien.2024.VOSTFR" }]), claude: () => claudeChoice("none", "Pas de version française.") });
    await run();
    expect(await row("r-none")).toMatchObject({ candidate_title: null, auto_checked_at: NOW });
    expect(callsTo("api.anthropic.com")).toHaveLength(1);

    fetchCalls.length = 0;
    await run(NOW + 60);
    expect(fetchCalls).toHaveLength(0);

    await run(NOW + SEARCH_INTERVAL);
    expect(callsTo("source.test").length).toBeGreaterThan(0);
    expect(callsTo("api.anthropic.com")).toHaveLength(0);

    world({ feed: () => rss([{ title: "Rien.2024.VOSTFR" }, { title: "Rien.2024.MULTi" }]), claude: () => claudeChoice("c1", "MULTi.") });
    fetchCalls.length = 0;
    await run(NOW + 2 * SEARCH_INTERVAL);
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
  });

  it("un film pas encore sorti n'est pas cherché", async () => {
    await saveSettings(AUTO);
    await request("r-futur", "movie", 103, "Bientôt");
    world({ tmdb: { release_date: "2030-01-01" } });
    await run();
    expect(callsTo("source.test")).toHaveLength(0);
    expect((await row("r-futur"))?.auto_checked_at).toBe(NOW);
  });

  it("série : la saison voulue par tous est cherchée seule", async () => {
    await saveSettings(AUTO);
    await request("r-serie", "tv", 201, "La Série");
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at)
       VALUES (?, 'tv', 201, 'r-serie', '[2]', ?, ?)`,
    )
      .bind(member.user.id, NOW, NOW)
      .run();
    world({ tmdb: { name: "La Série" } });
    await run();
    const search = new URL(callsTo("source.test")[0]!.url);
    expect(search.searchParams.get("t")).toBe("tvsearch");
    expect(search.searchParams.get("season")).toBe("2");
  });

  it("note la source en échec et s'arrête quand la clé Anthropic est refusée", async () => {
    await saveSettings({ ...AUTO, sources: [SOURCE, { ...SOURCE, id: "src-2", url: "https://autre.test/2" }] });
    await request("r-a", "movie", 104, "A", NOW - 10);
    await request("r-b", "movie", 105, "B");
    world({
      feed: () => rss([{ title: "A.2024.1080p" }]),
      claude: () => Response.json({ type: "error", error: { type: "authentication_error", message: "clé" } }, { status: 401 }),
    });
    await run();
    // Claude refusé : la seconde demande n'est pas cherchée.
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
    expect((await row("r-b"))?.auto_checked_at).toBeNull();
    const status = (await (await call("GET", "/v1/admin/automation", undefined, admin.access_token)).json()) as {
      sources: { id: string; failure: string | null }[];
      assistant_status: string;
    };
    expect(status.assistant_status).toBe("auth_failed");
    expect(status.sources).toContainEqual({ id: "src-2", failure: "invalid_response" });

    // Aux passages suivants, ni les sources ni Claude ne sont rappelés…
    fetchCalls.length = 0;
    await run(NOW + 3600);
    expect(callsTo("source.test")).toHaveLength(0);
    expect(callsTo("api.anthropic.com")).toHaveLength(0);
    // … jusqu'à ce que les réglages soient enregistrés de nouveau.
    await saveSettings(AUTO);
    await run(NOW + 7200);
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
  });

  it("ne suit aucune redirection d'une source ni de Plex", async () => {
    await saveSettings({ ...AUTO, plex: PLEX });
    await request("r-redir", "movie", 120, "Redirigé");
    world({ feed: () => rss([]), plex: () => new Response(null, { status: 302, headers: { location: "https://ailleurs.test/" } }) });
    await run();
    expect(callsTo("ailleurs.test")).toHaveLength(0);
    for (const sent of [...callsTo("source.test"), ...callsTo("plex.test")]) expect(sent.redirect).toBe("manual");
    expect(callsTo("source.test").length).toBeGreaterThan(0);
    expect(callsTo("plex.test").length).toBeGreaterThan(0);
  });

  it("un échec de Claude sur une demande ne bloque pas les suivantes, et la laisse « à traiter »", async () => {
    await saveSettings(AUTO);
    await request("r-casse", "movie", 110, "Cassé", NOW - 10);
    await request("r-bon", "movie", 111, "Bon");
    let calls = 0;
    world({
      feed: () => rss([{ title: "Une.Release.1080p" }]),
      // Premier appel refusé (requête invalide, sans nouvel essai), le suivant répond.
      claude: () => (calls++ === 0 ? Response.json({ type: "error", error: { type: "invalid_request_error", message: "x" } }, { status: 400 }) : claudeChoice("c0", "Convient.")),
    });
    await run();
    expect(await row("r-casse")).toMatchObject({ candidate_title: null, auto_checked_at: NOW });
    expect((await row("r-bon"))?.candidate_title).toBe("Une.Release.1080p");
    // La recherche n'a pas pu se faire : la demande reste visible.
    expect(await openIds()).toEqual(["r-casse", "r-bon"]);

    // Claude est rappelé à l'essai suivant, même si les noms n'ont pas changé.
    fetchCalls.length = 0;
    await run(NOW + SEARCH_INTERVAL);
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
    expect((await row("r-casse"))?.candidate_title).toBe("Une.Release.1080p");
  });

  it("Claude en panne : le passage s'arrête après deux échecs de suite", async () => {
    await saveSettings(AUTO);
    for (let i = 0; i < 4; i++) await request(`r-${i}`, "movie", 120 + i, `Titre ${i}`, NOW - 10 + i);
    world({
      feed: () => rss([{ title: "Une.Release.1080p" }]),
      claude: () => Response.json({ type: "error", error: { type: "invalid_request_error", message: "x" } }, { status: 400 }),
    });
    await run();
    expect(callsTo("api.anthropic.com")).toHaveLength(2);
    expect((await row("r-2"))?.auto_checked_at).toBeNull();
    const status = (await (await call("GET", "/v1/admin/automation", undefined, admin.access_token)).json()) as { assistant_status: string };
    expect(status.assistant_status).toBe("unavailable");
  });

  it("clé Anthropic refusée : toutes les demandes restent « à traiter », jusqu'aux nouveaux réglages", async () => {
    await saveSettings(AUTO);
    await request("r-a", "movie", 104, "A", NOW - 10);
    await request("r-b", "movie", 105, "B");
    world({
      feed: () => rss([{ title: "A.2024.1080p" }]),
      claude: () => Response.json({ type: "error", error: { type: "authentication_error", message: "clé" } }, { status: 401 }),
    });
    expect(await openIds()).toEqual([]);
    await run();
    expect(await openIds()).toEqual(["r-a", "r-b"]);
    await saveSettings(AUTO);
    expect(await openIds()).toEqual([]);
  });

  it("toutes les sources en échec : la demande reste « à traiter » ; aucun résultat : elle attend", async () => {
    await saveSettings(AUTO);
    await request("r-coupe", "movie", 112, "Coupé");
    world({ feed: () => new Response("refusé", { status: 403 }) });
    await run();
    expect(await openIds()).toEqual(["r-coupe"]);

    world({ feed: () => rss([]) });
    await run(NOW + SEARCH_INTERVAL);
    expect(await openIds()).toEqual([]);
  });

  it("des règles changées font rejuger les mêmes releases", async () => {
    await saveSettings(AUTO);
    await request("r-regles", "movie", 113, "Règles");
    world({ feed: () => rss([{ title: "Une.Release.2160p" }]), claude: () => claudeChoice("none", "Trop lourde.") });
    await run();
    await saveSettings({ ...AUTO, release_rules: "tout me va" });
    world({ feed: () => rss([{ title: "Une.Release.2160p" }]), claude: () => claudeChoice("c0", "Convient.") });
    fetchCalls.length = 0;
    await run(NOW + SEARCH_INTERVAL);
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
    expect((await row("r-regles"))?.candidate_title).toBe("Une.Release.2160p");
  });

  it("les essais sans résultat s'espacent : 6 h, puis 24 h", async () => {
    await saveSettings(AUTO);
    await request("r-lent", "movie", 114, "Lent");
    world({});
    let now = NOW;
    for (let i = 0; i < QUICK_ATTEMPTS; i++) {
      await run(now);
      expect((await row("r-lent"))?.auto_checked_at).toBe(now);
      now += SEARCH_INTERVAL;
    }
    // Après les premiers essais, 6 h ne suffisent plus.
    fetchCalls.length = 0;
    await run(now);
    expect(callsTo("source.test")).toHaveLength(0);
    await run(now - SEARCH_INTERVAL + DAILY_INTERVAL);
    expect(callsTo("source.test").length).toBeGreaterThan(0);
  });

  it("série : Claude reçoit les saisons voulues, et un changement de saisons relance la recherche", async () => {
    await saveSettings(AUTO);
    const show = { id: 202, name: "La Série", first_air_date: "2020-01-01", seasons: [{ season_number: 1, episode_count: 2 }, { season_number: 2, episode_count: 2 }, { season_number: 3, episode_count: 2 }] };
    world({ tmdb: show, feed: () => rss([{ title: "La.Serie.S01.MULTi" }]), claude: () => claudeChoice("c0", "Saison 1.") });
    expect((await call("PUT", "/v1/watchlist/tv/202", { seasons: [1, 3] }, member.access_token)).status).toBe(200);
    await run();
    const search = new URL(callsTo("source.test")[0]!.url);
    expect(search.searchParams.get("season")).toBeNull();
    const prompt = JSON.parse((JSON.parse(callsTo("api.anthropic.com")[0]!.body) as { messages: { content: string }[] }).messages[0]!.content) as {
      demande: Record<string, unknown>;
    };
    expect(prompt.demande.saisons_voulues).toEqual([1, 3]);
    const found = () => env.DB.prepare("SELECT candidate_title FROM requests WHERE tmdb_id = 202").first<{ candidate_title: string | null }>();
    expect((await found())?.candidate_title).toBe("La.Serie.S01.MULTi");

    // Mêmes saisons renvoyées (file hors ligne rejouée) : rien ne change.
    await call("PUT", "/v1/watchlist/tv/202", { seasons: [1, 3] }, member.access_token);
    expect((await found())?.candidate_title).toBe("La.Serie.S01.MULTi");
    // Quelqu'un ajoute sans choix (toutes les saisons de la fiche) : la release trouvée ne vaut plus.
    await call("PUT", "/v1/watchlist/tv/202", {}, admin.access_token);
    expect((await found())?.candidate_title).toBeNull();
  });

  it(`au plus ${MAX_PER_RUN} demandes par passage`, async () => {
    await saveSettings(AUTO);
    for (let i = 0; i < MAX_PER_RUN + 3; i++) await request(`r-${i}`, "movie", 300 + i, `Titre ${i}`);
    world({});
    await run();
    const { n } = (await env.DB.prepare("SELECT COUNT(*) AS n FROM requests WHERE auto_checked_at IS NOT NULL").first<{ n: number }>())!;
    expect(n).toBe(MAX_PER_RUN);
  });

  it("sans clé Anthropic ni source active, rien ne tourne et tout reste « à traiter »", async () => {
    await saveSettings({ sources: [{ ...SOURCE, enabled: false }], anthropic_api_key: "cle-de-test" });
    await request("r-off", "movie", 106, "Off");
    world({});
    await run();
    expect(fetchCalls).toHaveLength(0);
    expect(await openIds()).toEqual(["r-off"]);
  });

  it("prévient l'administrateur une fois après 3 semaines sans release", async () => {
    await saveSettings(AUTO);
    await request("r-vieux", "movie", 107, "Vieux", NOW - STALE_AFTER);
    await request("r-jeune", "movie", 108, "Jeune", NOW - STALE_AFTER + 3600);
    world({});
    await run();
    expect(pushes).toHaveLength(1);
    expect(pushes[0]?.message).toMatchObject({ bodyKey: "push_requests_stale", bodyArgs: ["1"] });
    expect((await row("r-vieux"))?.stale_notified_at).toBe(NOW);
    pushes.length = 0;
    await run(NOW + 60);
    expect(pushes).toHaveLength(0);
  });

  const REOPEN_ID = "0b0b0b0b-1111-4222-8333-444444444444";
  it("une réouverture efface la release trouvée et relance l'attente", async () => {
    await saveSettings(AUTO);
    await request(REOPEN_ID, "movie", 109, "Re");
    await env.DB.prepare(
      "UPDATE requests SET status = 'in_progress', candidate_title = 'X', candidate_reason = 'Y', stale_notified_at = 1 WHERE id = ?",
    )
      .bind(REOPEN_ID)
      .run();
    setNow(NOW + 100);
    const response = await call("POST", `/v1/admin/requests/${REOPEN_ID}/reopen`, {}, admin.access_token);
    expect(response.status).toBe(200);
    expect(await row(REOPEN_ID)).toMatchObject({ status: "requested", candidate_title: null, candidate_reason: null, stale_notified_at: null });
  });
});

describe("envoi automatique", () => {
  const HASH = "0123456789abcdef0123456789abcdef01234567";
  const MAGNET = `magnet:?xt=urn:btih:${HASH}&dn=Le.Film`;
  const QBIT = { url: "https://qbit.test/qb", auth: { kind: "password", username: "admin", password: "mot de passe" } };
  const AUTO_QBIT = { ...AUTO, qbittorrent: QBIT, movie_category: "Films 4K" };

  interface Sent {
    route: string;
    headers: Record<string, string>;
    fields: Record<string, string>;
  }

  /** Faux qBittorrent : rend `reply(route)` et note les champs reçus. */
  function qbit(sent: Sent[], reply: (route: string) => Response = () => new Response("Ok.")) {
    return (url: URL, init: RequestInit) => {
      const fields: Record<string, string> = {};
      if (init.body instanceof FormData || init.body instanceof URLSearchParams) {
        for (const [key, value] of init.body.entries()) fields[key] = String(value);
      }
      const route = url.pathname.replace(/^\/qb/, "");
      sent.push({ route, headers: Object.fromEntries(new Headers(init.headers).entries()), fields });
      if (route === "/api/v2/auth/login") {
        const response = reply(route);
        if (response.status !== 200) return response;
        return new Response("Ok.", { headers: { "Set-Cookie": "SID=session-de-test; HttpOnly; path=/" } });
      }
      return reply(route);
    };
  }

  it("la release choisie part dans qBittorrent et la demande passe « en cours »", async () => {
    await saveSettings(AUTO_QBIT);
    await request("r-auto", "movie", 101, "Le Film");
    const sent: Sent[] = [];
    world({
      feed: () => rss([{ title: "Le.Film.2024.MULTi.1080p", link: MAGNET }]),
      claude: () => claudeChoice("c0", "MULTi en 1080p."),
      qbit: qbit(sent),
    });

    await run();
    expect(await row("r-auto")).toMatchObject({ status: "in_progress", release_title: "Le.Film.2024.MULTi.1080p", torrent_hash: HASH });
    expect(sent.map((s) => s.route)).toEqual(["/api/v2/auth/login", "/api/v2/torrents/createCategory", "/api/v2/torrents/add"]);
    expect(sent[0]?.fields).toEqual({ username: "admin", password: "mot de passe" });
    expect(sent[2]?.fields).toEqual({ urls: MAGNET, category: "Films 4K", tags: "heywatchlist,hw-r-auto" });
    expect(sent[2]?.headers).toMatchObject({ cookie: "SID=session-de-test", origin: "https://qbit.test", referer: "https://qbit.test/" });
    expect(callsTo("qbit.test").every((c) => c.redirect === "manual")).toBe(true);
    // Claude n'a vu ni le lien ni l'empreinte.
    const [claude] = callsTo("api.anthropic.com");
    expect(claude?.body).not.toContain("magnet:");
    expect(claude?.body).not.toContain(HASH);
  });

  it("série : catégorie des séries ; jeton : pas de connexion par mot de passe", async () => {
    await saveSettings({ ...AUTO, qbittorrent: { url: "https://qbit.test", auth: { kind: "bearer", token: "jeton-qbit" } } });
    await request("r-serie", "tv", 202, "La Série");
    const sent: Sent[] = [];
    world({
      feed: () => rss([{ title: "La.Serie.S01.MULTi.1080p" }]),
      claude: () => claudeChoice("c0", "Saison complète."),
      qbit: qbit(sent),
    });

    await run();
    expect(await row("r-serie")).toMatchObject({ status: "in_progress", torrent_hash: null });
    expect(sent.map((s) => s.route)).toEqual(["/api/v2/torrents/createCategory", "/api/v2/torrents/add"]);
    expect(sent[1]?.headers.authorization).toBe("Bearer jeton-qbit");
    expect(sent[1]?.fields).toMatchObject({ urls: "https://source.test/dl?secret=1", category: "series" });
  });

  it("interrupteur coupé : la demande reste « à traiter », qBittorrent n'est pas appelé", async () => {
    await saveSettings({ ...AUTO_QBIT, auto_send: false });
    await request("r-manuel", "movie", 101, "Le Film");
    const sent: Sent[] = [];
    world({ feed: () => rss([{ title: "Le.Film.2024.1080p" }]), claude: () => claudeChoice("c0", "Bien."), qbit: qbit(sent) });

    await run();
    expect(await row("r-manuel")).toMatchObject({ status: "requested", candidate_title: "Le.Film.2024.1080p" });
    expect(sent).toEqual([]);
    expect(await openIds()).toEqual(["r-manuel"]);
  });

  it("qBittorrent refuse : la demande reste « à traiter » et le passage n'insiste pas", async () => {
    await saveSettings(AUTO_QBIT);
    await request("r-1", "movie", 101, "Le Film", NOW - 2);
    await request("r-2", "movie", 102, "Un Autre", NOW - 1);
    for (const [reply, expected] of [
      [() => new Response("Fails."), "requested"],
      [() => new Response("", { status: 403 }), "requested"],
      [() => new Response("", { status: 502 }), "requested"],
    ] as const) {
      await env.DB.prepare("UPDATE requests SET status = 'requested', candidate_title = NULL, auto_checked_at = NULL, auto_fingerprint = NULL").run();
      const sent: Sent[] = [];
      world({ feed: () => rss([{ title: "Une.Release.1080p" }]), claude: () => claudeChoice("c0", "Bien."), qbit: qbit(sent, reply) });

      await run();
      expect((await row("r-1"))?.status).toBe(expected);
      expect((await row("r-2"))?.status).toBe(expected);
      expect((await row("r-2"))?.candidate_title).toBe("Une.Release.1080p");
      // Une seule tentative de connexion pour tout le passage.
      expect(sent.filter((s) => s.route === "/api/v2/auth/login")).toHaveLength(1);
      expect(await openIds()).toEqual(["r-1", "r-2"]);
    }
  });

  it("torrent refusé par qBittorrent : reste « à traiter »", async () => {
    await saveSettings(AUTO_QBIT);
    await request("r-refus", "movie", 101, "Le Film");
    world({
      feed: () => rss([{ title: "Le.Film.2024.1080p" }]),
      claude: () => claudeChoice("c0", "Bien."),
      qbit: qbit([], (route) => (route === "/api/v2/torrents/add" ? new Response("Fails.") : new Response("Ok."))),
    });

    await run();
    expect(await row("r-refus")).toMatchObject({ status: "requested", candidate_title: "Le.Film.2024.1080p", release_title: null });
  });

  it("Claude choisit la catégorie dans la liste de qBittorrent", async () => {
    await saveSettings(AUTO_QBIT);
    await request("r-cat", "movie", 101, "Le Film");
    const sent: Sent[] = [];
    world({
      feed: () => rss([{ title: "Le.Film.2024.MULTi.2160p" }]),
      categories: () => Response.json({ "Films 4K": { name: "Films 4K", savePath: "" }, Animation: { name: "Animation", savePath: "" } }),
      claude: () => claudeChoice("c0", "4K en MULTi.", "Films 4K"),
      qbit: qbit(sent),
    });

    await run();
    expect(await row("r-cat")).toMatchObject({ status: "in_progress" });
    expect(sent.find((s) => s.route === "/api/v2/torrents/add")?.fields.category).toBe("Films 4K");
    // Une seule connexion pour la lecture des catégories et l'envoi.
    expect(sent.filter((s) => s.route === "/api/v2/auth/login")).toHaveLength(1);
    const body = JSON.parse(callsTo("api.anthropic.com")[0]?.body ?? "{}") as {
      messages: { content: string }[];
      output_config: { format: { schema: { properties: { category?: { enum: string[] } }; required: string[] } } };
    };
    expect(JSON.parse(body.messages[0]?.content ?? "{}").categories_qbittorrent).toEqual(["Animation", "Films 4K"]);
    expect(body.output_config.format.schema.properties.category?.enum).toEqual(["Animation", "Films 4K"]);
    expect(body.output_config.format.schema.required).toContain("category");
  });

  it("catégorie hors liste ou absente : celle des réglages", async () => {
    await saveSettings(AUTO_QBIT);
    await request("r-hors", "movie", 101, "Le Film");
    const sent: Sent[] = [];
    world({
      feed: () => rss([{ title: "Le.Film.2024.1080p" }]),
      categories: () => Response.json({ Animation: {} }),
      claude: () => claudeChoice("c0", "Bien.", "Inventée"),
      qbit: qbit(sent),
    });

    await run();
    expect(sent.find((s) => s.route === "/api/v2/torrents/add")?.fields.category).toBe("Films 4K");
  });

  it("catégories illisibles : Claude conseille sans liste, rien ne part", async () => {
    await saveSettings(AUTO_QBIT);
    await request("r-illisible", "movie", 101, "Le Film");
    const sent: Sent[] = [];
    world({
      feed: () => rss([{ title: "Le.Film.2024.1080p" }]),
      categories: () => new Response("", { status: 502 }),
      claude: () => claudeChoice("c0", "Bien."),
      qbit: qbit(sent),
    });

    await run();
    expect(await row("r-illisible")).toMatchObject({ status: "requested", candidate_title: "Le.Film.2024.1080p" });
    expect(sent.filter((s) => s.route === "/api/v2/torrents/add")).toEqual([]);
    const body = JSON.parse(callsTo("api.anthropic.com")[0]?.body ?? "{}") as { messages: { content: string }[] };
    expect(body.messages[0]?.content).not.toContain("categories_qbittorrent");
  });
});

describe("saison par saison", () => {
  const QBIT = { url: "https://qbit.test", auth: { kind: "bearer", token: "jeton-qbit" } };
  const AUTO_QBIT = { ...AUTO, qbittorrent: QBIT };
  /** Série de trois saisons de 2 épisodes ; la saison 3 n'est pas encore diffusée. */
  const SHOW = {
    id: 303,
    name: "La Série",
    first_air_date: "2020-01-01",
    last_episode_to_air: { season_number: 2, episode_number: 2 },
    seasons: [
      { season_number: 1, episode_count: 2 },
      { season_number: 2, episode_count: 2 },
      { season_number: 3, episode_count: 2 },
    ],
  };

  /** Une release par saison cherchée seule ; un épisode seul (pas un pack) pour la série entière. */
  const perSeason = (found: number[]) => (url: URL) => {
    if (!url.searchParams.has("season")) return rss([{ title: "La.Serie.S01E01.MULTi" }]);
    const season = Number(url.searchParams.get("season"));
    return rss(found.includes(season) ? [{ title: `La.Serie.S0${season}.MULTi`, link: `magnet:?xt=urn:btih:${String(season).repeat(40)}` }] : []);
  };

  /** Claude : « none » pour le pack, puis `choices` pour les saisons. */
  function claudeSeasons(choices: { season: number; choice: string }[]) {
    let calls = 0;
    return () => {
      calls += 1;
      if (calls === 1) return claudeChoice("none", "Pas de pack.");
      return Response.json({
        id: "msg_test",
        type: "message",
        role: "assistant",
        model: RECOMMEND_MODEL,
        content: [{ type: "text", text: JSON.stringify({ choices, reason: "Saisons en MULTi." }) }],
        stop_reason: "end_turn",
        stop_sequence: null,
        usage: { input_tokens: 500, output_tokens: 40 },
      });
    };
  }

  async function wantSeries(id: string, seasons: number[]) {
    await request(id, "tv", 303, "La Série");
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at)
       VALUES (?, 'tv', 303, ?, ?, ?, ?)`,
    )
      .bind(member.user.id, id, JSON.stringify(seasons), NOW, NOW)
      .run();
  }

  const added = () => callsTo("qbit.test").filter((c) => new URL(c.url).pathname === "/api/v2/torrents/add");
  const searchedSeasons = () =>
    callsTo("source.test")
      .map((c) => new URL(c.url).searchParams.get("season"))
      .filter((season) => season !== null)
      .map(Number);
  const sentSeasons = async (id: string) =>
    (await env.DB.prepare("SELECT sent_seasons FROM requests WHERE id = ?").bind(id).first<{ sent_seasons: string | null }>())?.sent_seasons;

  it("pack trouvé : un seul envoi, aucune recherche par saison", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-pack", [1, 2]);
    world({ tmdb: SHOW, feed: () => rss([{ title: "La.Serie.S01-S02.MULTi" }]), claude: () => claudeChoice("c0", "Pack."), qbit: () => new Response("Ok.") });
    await run();
    expect(await row("r-pack")).toMatchObject({ status: "in_progress", release_title: "La.Serie.S01-S02.MULTi" });
    expect(searchedSeasons()).toEqual([]);
    expect(added()).toHaveLength(2 - 1);
    expect(await sentSeasons("r-pack")).toBe("[1,2]");
  });

  it("sans pack : une recherche et une release par saison, tout part", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-sp", [1, 2]);
    world({
      tmdb: SHOW,
      feed: perSeason([1, 2]),
      claude: claudeSeasons([
        { season: 1, choice: "s1c0" },
        { season: 2, choice: "s2c0" },
      ]),
      qbit: () => new Response("Ok."),
    });
    await run();
    expect(searchedSeasons().sort()).toEqual([1, 2]);
    expect(callsTo("api.anthropic.com")).toHaveLength(2);
    expect(added()).toHaveLength(2);
    expect(await row("r-sp")).toMatchObject({
      status: "in_progress",
      release_title: "La.Serie.S01.MULTi + La.Serie.S02.MULTi",
      torrent_hash: "1".repeat(40),
      candidate_reason: "Saisons en MULTi.",
    });
    expect(await sentSeasons("r-sp")).toBe("[1,2]");
    // Claude n'a vu aucun lien.
    expect(callsTo("api.anthropic.com")[1]?.body).not.toContain("magnet:");
  });

  it("une saison trouvée sur deux : « en cours », l'autre est cherchée au passage suivant", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-moitie", [1, 2]);
    world({ tmdb: SHOW, feed: perSeason([1]), claude: claudeSeasons([{ season: 1, choice: "s1c0" }]), qbit: () => new Response("Ok.") });
    await run();
    expect(await row("r-moitie")).toMatchObject({ status: "in_progress", release_title: "La.Serie.S01.MULTi" });
    expect(await sentSeasons("r-moitie")).toBe("[1]");

    fetchCalls.length = 0;
    world({ tmdb: SHOW, feed: perSeason([2]), claude: () => claudeChoice("c0", "Saison 2."), qbit: () => new Response("Ok.") });
    await run(NOW + SEARCH_INTERVAL);
    expect(searchedSeasons()).toEqual([2]);
    expect(await row("r-moitie")).toMatchObject({ status: "in_progress", release_title: "La.Serie.S01.MULTi + La.Serie.S02.MULTi" });
    expect(await sentSeasons("r-moitie")).toBe("[1,2]");

    // Plus rien ne manque : la demande n'est plus cherchée.
    fetchCalls.length = 0;
    await run(NOW + 2 * SEARCH_INTERVAL);
    expect(callsTo("source.test")).toHaveLength(0);
  });

  it("même release pour deux saisons : envoyée une fois", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-double", [1, 2]);
    world({
      tmdb: SHOW,
      feed: perSeason([1, 2]),
      claude: claudeSeasons([
        { season: 1, choice: "s1c0" },
        { season: 2, choice: "s1c0" },
      ]),
      qbit: () => new Response("Ok."),
    });
    await run();
    expect(added()).toHaveLength(1);
    expect(await sentSeasons("r-double")).toBe("[1,2]");
  });

  it("une saison pas encore diffusée n'est pas cherchée", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-futur", [1, 2, 3]);
    world({
      tmdb: SHOW,
      feed: perSeason([1, 2, 3]),
      claude: claudeSeasons([
        { season: 1, choice: "s1c0" },
        { season: 2, choice: "s2c0" },
      ]),
      qbit: () => new Response("Ok."),
    });
    await run();
    expect(searchedSeasons().sort()).toEqual([1, 2]);
    expect(await sentSeasons("r-futur")).toBe("[1,2]");
    expect((await row("r-futur"))?.status).toBe("in_progress");
    // La saison 3 attend sa sortie : aucune recherche au passage suivant.
    fetchCalls.length = 0;
    await run(NOW + SEARCH_INTERVAL);
    expect(callsTo("source.test")).toHaveLength(0);
  });

  it("qBittorrent refuse le deuxième envoi : seule la première saison est notée", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-refus", [1, 2]);
    let adds = 0;
    world({
      tmdb: SHOW,
      feed: perSeason([1, 2]),
      claude: claudeSeasons([
        { season: 1, choice: "s1c0" },
        { season: 2, choice: "s2c0" },
      ]),
      qbit: (url) => {
        if (url.pathname !== "/api/v2/torrents/add") return new Response("Ok.");
        adds += 1;
        return new Response(adds === 1 ? "Ok." : "Fails.");
      },
    });
    await run();
    expect(await sentSeasons("r-refus")).toBe("[1]");
    expect(await row("r-refus")).toMatchObject({ status: "in_progress", release_title: "La.Serie.S01.MULTi" });
  });

  it("envoi automatique coupé : pas de recherche par saison", async () => {
    await saveSettings({ ...AUTO_QBIT, auto_send: false });
    await wantSeries("r-coupe", [1, 2]);
    world({ tmdb: SHOW, feed: perSeason([1, 2]), claude: () => claudeChoice("none", "Pas de pack."), qbit: () => new Response("Ok.") });
    await run();
    expect(searchedSeasons()).toEqual([]);
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
    expect(await row("r-coupe")).toMatchObject({ status: "requested", candidate_title: null });
  });

  /** Saison 2 en cours de diffusion (1 épisode sur 2), saison 3 annoncée. */
  const AIRING = { ...SHOW, last_episode_to_air: { season_number: 2, episode_number: 1 } };
  const PHONE_ID = "11111111-2222-4333-8444-555555555555";
  const NO_SEASON = { on_plex: [], downloading: [], waiting: [], airing: [], announced: [] };
  const sendFromPhone = async (title: string) => {
    const response = await call("POST", `/v1/admin/requests/${PHONE_ID}/start`, { release_title: title }, admin.access_token);
    expect(response.status).toBe(200);
    return ((await response.json()) as { request: Record<string, unknown> }).request;
  };
  const arrive = (season: number) =>
    env.DB.prepare("INSERT INTO notified (event_key, media_type, tmdb_id, season, created_at) VALUES (?, 'tv', 303, ?, ?)")
      .bind(`tv:303:s${season}`, season, NOW)
      .run();
  const theirItem = async () => {
    const response = await call("GET", "/v1/watchlist", undefined, member.access_token);
    return ((await response.json()) as { items: Record<string, unknown>[] }).items.find((i) => i.tmdb_id === 303);
  };
  const plexMember = () => env.DB.prepare("UPDATE users SET plex_mode = 1 WHERE id = ?").bind(member.user.id).run();

  it("envoi depuis le téléphone : seule la saison du nom est partie, l'autre est cherchée puis envoyée", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries(PHONE_ID, [1, 2]);
    world({ tmdb: SHOW, feed: perSeason([2]), claude: () => claudeChoice("c0", "Saison 2."), qbit: () => new Response("Ok.") });
    const sent = await sendFromPhone("La.Serie.S01.MULTi");
    expect(sent).toMatchObject({ status: "in_progress", season_progress: { ...NO_SEASON, downloading: [1], waiting: [2] } });
    expect(sent).not.toHaveProperty("sent_seasons");
    await run();
    expect(searchedSeasons()).toEqual([2]);
    expect(await row(PHONE_ID)).toMatchObject({ status: "in_progress", release_title: "La.Serie.S01.MULTi + La.Serie.S02.MULTi" });
    expect(await sentSeasons(PHONE_ID)).toBe("[1,2]");
  });

  it("envoi du téléphone d'avant la note des saisons : le nom de la release les dit", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-ancien", [1, 2]);
    await env.DB.prepare("UPDATE requests SET status = 'in_progress', release_title = 'La.Serie.S01.MULTi' WHERE id = 'r-ancien'").run();
    world({ tmdb: SHOW, feed: perSeason([2]), claude: () => claudeChoice("c0", "Saison 2."), qbit: () => new Response("Ok.") });
    await run();
    expect(searchedSeasons()).toEqual([2]);
    expect(await sentSeasons("r-ancien")).toBe("[1,2]");
  });

  it("une intégrale envoyée du téléphone vaut pour toute la demande", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries(PHONE_ID, [1, 2]);
    world({ tmdb: SHOW, feed: perSeason([1, 2]), qbit: () => new Response("Ok.") });
    expect(await sendFromPhone("La.Serie.INTEGRALE.MULTi")).toMatchObject({ season_progress: null });
    fetchCalls.length = 0;
    await run();
    expect(callsTo("source.test")).toHaveLength(0);
  });

  it("deux envois du téléphone s'ajoutent ; renvoyer une saison garde l'autre", async () => {
    await wantSeries(PHONE_ID, [1, 2]);
    world({ tmdb: SHOW });
    await sendFromPhone("La.Serie.S01.MULTi");
    expect(await sendFromPhone("La.Serie.S02.MULTi")).toMatchObject({ release_title: "La.Serie.S01.MULTi + La.Serie.S02.MULTi", season_progress: null });
    expect(await sendFromPhone("La.Serie.S01-S02.VFF")).toMatchObject({ release_title: "La.Serie.S01-S02.VFF" });
    expect(await sentSeasons(PHONE_ID)).toBe("[1,2]");
  });

  it("saison déjà sur Plex, saison annoncée : la seule qui manque et sortie est cherchée", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-reste", [1, 2, 3]);
    await arrive(1);
    world({ tmdb: SHOW, feed: perSeason([2]), claude: () => claudeChoice("c0", "Saison 2."), qbit: () => new Response("Ok.") });
    await run();
    expect(searchedSeasons()).toEqual([2]);
    expect(await sentSeasons("r-reste")).toBe("[2]");
  });

  it("aucune saison voulue n'est sortie : rien n'est cherché", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-annonce", [3]);
    world({ tmdb: SHOW });
    await run();
    expect(callsTo("source.test")).toHaveLength(0);
    expect((await row("r-annonce"))?.status).toBe("requested");
  });

  it("demande remise en attente alors que tout est sur Plex : cherchée de nouveau en entier", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-refaire", [1]);
    await arrive(1);
    world({ tmdb: SHOW, feed: perSeason([1]), claude: () => claudeChoice("none", "Rien.") });
    await run();
    expect(searchedSeasons()).toEqual([1]);
  });

  it("chacun voit l'état de ses saisons, sans le nom des releases", async () => {
    await plexMember();
    await wantSeries(PHONE_ID, [1, 2, 3]);
    world({ tmdb: AIRING });
    await sendFromPhone("La.Serie.S01.MULTi");
    const progress = { ...NO_SEASON, downloading: [1], airing: [2], announced: [3] };
    const seen = await theirItem();
    expect(seen).toMatchObject({ status: "in_progress", season_progress: progress });
    expect(JSON.stringify(seen)).not.toContain("MULTi");

    await arrive(1);
    expect(await theirItem()).toMatchObject({ status: "in_progress", season_progress: { ...progress, on_plex: [1], downloading: [] } });

    const want = (seasons: number[]) =>
      env.DB.prepare("UPDATE watchlist_items SET seasons = ? WHERE user_id = ?").bind(JSON.stringify(seasons), member.user.id).run();
    await want([1]);
    expect(await theirItem()).toMatchObject({ status: "available", season_progress: null });
    await want([2]);
    expect(await theirItem()).toMatchObject({ status: "requested", season_progress: { ...NO_SEASON, airing: [2] } });
  });

  it("deux saisons sur Plex, la suivante demandée : les deux se lisent, invité et administrateur", async () => {
    await plexMember();
    await wantSeries("r-suite", [1, 2, 3]);
    world({ tmdb: SHOW });
    expect(await theirItem()).toMatchObject({ status: "requested", season_progress: null });
    await arrive(1);
    await arrive(2);
    const progress = { ...NO_SEASON, on_plex: [1, 2], announced: [3] };
    expect(await theirItem()).toMatchObject({ status: "requested", season_progress: progress });
    const response = await call("GET", "/v1/admin/requests?status=all", undefined, admin.access_token);
    expect(((await response.json()) as { requests: unknown[] }).requests[0]).toMatchObject({ status: "requested", season_progress: progress });

    // Quelqu'un d'autre a demandé la saison 3 : qui voulait les deux premières les a.
    await env.DB.prepare("UPDATE watchlist_items SET seasons = '[1,2]' WHERE user_id = ?").bind(member.user.id).run();
    expect(await theirItem()).toMatchObject({ status: "available", season_progress: null });
    // Remise en attente à la main : elle le reste.
    await env.DB.prepare("UPDATE requests SET reopened_at = ? WHERE id = 'r-suite'").bind(NOW).run();
    expect(await theirItem()).toMatchObject({ status: "requested", season_progress: null });
  });

  const change = async (body: Record<string, unknown>) => {
    const response = await call("PUT", "/v1/watchlist/tv/303", body, member.access_token);
    expect(response.status).toBe(200);
    return ((await response.json()) as { item: Record<string, unknown> }).item;
  };

  it("saisons marquées vues : la suite reste demandée, et la prochaine arrivée se distingue", async () => {
    await plexMember();
    await wantSeries("r-vues", [1, 2, 3]);
    world({ tmdb: SHOW });
    await arrive(1);
    await arrive(2);
    const progress = { ...NO_SEASON, on_plex: [1, 2], announced: [3] };
    const body = { seasons: [1, 2, 3], watched: false, seen_seasons: [1, 2] };
    expect(await change(body)).toMatchObject({ status: "requested", watched_at: null, season_progress: { ...progress, seen: [1, 2] } });
    // Le même envoi deux fois ne change rien, et rien d'interne ne sort.
    const again = await change(body);
    expect(again).toMatchObject({ status: "requested", season_progress: { ...progress, seen: [1, 2] } });
    expect(again).not.toHaveProperty("seen_seasons");
    expect((await row("r-vues"))?.status).toBe("requested");
    // Changer les saisons, sans rien dire de ce qui est vu, le garde.
    await change({ seasons: [1, 2, 3] });
    expect(await theirItem()).toMatchObject({ season_progress: { seen: [1, 2] } });

    await env.DB.prepare("UPDATE requests SET status = 'available' WHERE id = 'r-vues'").run();
    expect(await theirItem()).toMatchObject({ status: "available", season_progress: { ...NO_SEASON, on_plex: [1, 2, 3], seen: [1, 2] } });
  });

  it("série « Vu » à qui l'on ajoute une saison : les précédentes restent vues ; remise à voir telle quelle, non", async () => {
    await plexMember();
    await wantSeries("r-ajout", [1, 2]);
    world({ tmdb: SHOW });
    await arrive(1);
    await arrive(2);
    await change({ seasons: [1, 2], watched: true });
    expect(await change({ seasons: [1, 2, 3], watched: false })).toMatchObject({
      status: "requested",
      season_progress: { on_plex: [1, 2], seen: [1, 2], announced: [3] },
    });
    await change({ seasons: [1, 2, 3], watched: true });
    expect(await change({ seasons: [1, 2, 3], watched: false })).toMatchObject({ season_progress: { on_plex: [1, 2], seen: [] } });
    // Retirée puis redemandée : on repart de rien.
    await change({ seasons: [1, 2, 3], watched: false, seen_seasons: [1] });
    await call("DELETE", "/v1/watchlist/tv/303", undefined, member.access_token);
    expect(await change({ seasons: [1, 2, 3], watched: false })).toMatchObject({ season_progress: { seen: [] } });
  });

  it("saisons vues illisibles : refusées", async () => {
    await plexMember();
    world({ tmdb: SHOW });
    for (const seen_seasons of [[], ["1"], [100], "1"]) {
      const response = await call("PUT", "/v1/watchlist/tv/303", { seasons: [1], seen_seasons }, member.access_token);
      expect(response.status).toBe(400);
    }
  });

  it("TMDB ne répond pas : l'état de la demande, sans détail", async () => {
    await plexMember();
    await wantSeries(PHONE_ID, [1, 2]);
    replyToFetch(() => new Response("{}", { status: 500 }));
    expect(await sendFromPhone("La.Serie.S01.MULTi")).toMatchObject({ season_progress: null });
    expect(await theirItem()).toMatchObject({ status: "in_progress", season_progress: null });
  });

  it("rien de changé depuis le dernier passage : Claude n'est pas rappelé", async () => {
    await saveSettings(AUTO_QBIT);
    await wantSeries("r-meme", [1, 2]);
    world({ tmdb: SHOW, feed: perSeason([]), claude: claudeSeasons([]), qbit: () => new Response("Ok.") });
    await run();
    expect(callsTo("api.anthropic.com")).toHaveLength(1);
    fetchCalls.length = 0;
    await run(NOW + SEARCH_INTERVAL);
    expect(callsTo("api.anthropic.com")).toHaveLength(0);
    expect(searchedSeasons().sort()).toEqual([1, 2]);
  });
});

describe("connexion Plex", () => {
  const plex = (url: URL): Response => {
    if (url.searchParams.has("X-Plex-Token")) return new Response("jeton dans l'URL", { status: 400 });
    switch (url.pathname) {
      case "/library/sections":
        return Response.json({
          MediaContainer: {
            Directory: [
              { key: "1", type: "movie" },
              { key: "2", type: "show" },
              { key: "3", type: "artist" },
            ],
          },
        });
      case "/library/sections/1/all":
        return Response.json({
          MediaContainer: { Metadata: [{ ratingKey: "11", title: "Matrix", Guid: [{ id: "tmdb://603" }] }, { ratingKey: "12", title: "Sans guid" }] },
        });
      case "/library/sections/2/all":
        return Response.json({ MediaContainer: { Metadata: [{ ratingKey: "21", title: "La Série", Guid: [{ id: "tmdb://4242" }] }] } });
      case "/library/metadata/21/allLeaves":
        return Response.json({
          MediaContainer: {
            Metadata: [
              { parentIndex: 1, index: 1 },
              { parentIndex: 1, index: 2 },
              { parentIndex: 2, index: 1 },
            ],
          },
        });
      default:
        return new Response("{}", { status: 404 });
    }
  };
  const SHOW = {
    id: 4242,
    name: "La Série",
    seasons: [
      { season_number: 1, episode_count: 2 },
      { season_number: 2, episode_count: 3 },
    ],
    last_episode_to_air: { season_number: 2, episode_number: 3 },
  };

  it("teste la connexion depuis Serveurs", async () => {
    world({ plex });
    let response = await call("POST", "/v1/admin/plex/test", PLEX, admin.access_token);
    expect(await response.json()).toEqual({ sections: 2 });
    expect(callsTo("plex.test")[0]?.headers["x-plex-token"]).toBe("jeton-plex");

    world({ plex: () => new Response("", { status: 401 }) });
    response = await call("POST", "/v1/admin/plex/test", PLEX, admin.access_token);
    expect(((await response.json()) as { error: string }).error).toBe("plex_auth_failed");

    response = await call("POST", "/v1/admin/plex/test", { ...PLEX, url: "http://plex.test" }, admin.access_token);
    expect(((await response.json()) as { error: string }).error).toBe("plex_unreachable");
    expect((await call("POST", "/v1/admin/plex/test", PLEX, member.access_token)).status).toBe(403);
  });

  it("passe « disponible » ce qui est déjà sur Plex, saisons complètes seulement", async () => {
    await saveSettings({ plex: PLEX });
    await request("r-matrix", "movie", 603, "Matrix");
    await request("r-serie", "tv", 4242, "La Série");
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at)
       VALUES (?, 'tv', 4242, 'r-serie', '[1]', ?, ?)`,
    )
      .bind(member.user.id, NOW, NOW)
      .run();
    replyToFetch((raw) => {
      const url = new URL(raw);
      if (url.hostname === "api.themoviedb.org") return Response.json(SHOW);
      return plex(url);
    });
    await run();
    expect((await row("r-matrix"))?.status).toBe("available");
    // Saison 1 complète, la seule voulue.
    expect((await row("r-serie"))?.status).toBe("available");
    const status = (await (await call("GET", "/v1/admin/automation", undefined, admin.access_token)).json()) as Record<string, unknown>;
    expect(status).toMatchObject({ plex_synced_at: NOW, plex_status: "ok", plex_items: 2 });

    // Relu au plus toutes les 6 h.
    fetchCalls.length = 0;
    await run(NOW + 3600);
    expect(callsTo("plex.test")).toHaveLength(0);
  });

  it("un film arrivé avant d'être demandé passe « disponible », sans seconde notification", async () => {
    await saveSettings({ plex: PLEX });
    // Arrivée annoncée par un webhook quand personne ne le demandait.
    await env.DB.prepare("INSERT INTO notified (event_key, media_type, tmdb_id, season, created_at) VALUES ('movie:603', 'movie', 603, NULL, ?)")
      .bind(NOW - 86_400)
      .run();
    await request("r-matrix", "movie", 603, "Matrix");
    world({ plex });
    await run();
    expect((await row("r-matrix"))?.status).toBe("available");
    expect(pushes).toHaveLength(0);
  });

  /** Webhook de Plex pour plusieurs épisodes ajoutés d'un coup : la série, sans saison. */
  async function showHook(): Promise<string> {
    const urls = (await (await call("POST", "/v1/notifications/webhook", {}, admin.access_token)).json()) as { plex_url: string };
    const form = new FormData();
    const payload = { event: "library.new", Metadata: { type: "show", title: "La Série", guid: "com.plexapp.agents.themoviedb://4242?lang=fr" } };
    form.set("payload", JSON.stringify(payload));
    const response = await send(new Request(urls.plex_url, { method: "POST", body: form }));
    expect(response.status).toBe(200);
    return ((await response.json()) as { status: string }).status;
  }
  async function wantShow(seasons: number[], status = "requested") {
    await request("r-serie", "tv", 4242, "La Série");
    await env.DB.prepare("UPDATE requests SET status = ?, reopened_at = ? WHERE id = 'r-serie'").bind(status, NOW - 60).run();
    await env.DB.prepare(
      `INSERT INTO watchlist_items (user_id, media_type, tmdb_id, request_id, seasons, added_at, updated_at)
       VALUES (?, 'tv', 4242, 'r-serie', ?, ?, ?)`,
    )
      .bind(member.user.id, JSON.stringify(seasons), NOW, NOW)
      .run();
  }
  const showWorld = (answer: (url: URL) => Response) =>
    replyToFetch((raw) => {
      const url = new URL(raw);
      return url.hostname === "api.themoviedb.org" ? Response.json(SHOW) : answer(url);
    });

  it("série annoncée sans saison, aucune saison complète : elle entre dans la bibliothèque", async () => {
    await saveSettings({ plex: PLEX });
    showWorld((url) =>
      url.pathname.endsWith("/allLeaves") ? Response.json({ MediaContainer: { Metadata: [{ parentIndex: 2, index: 1 }] } }) : plex(url),
    );
    await showHook();
    expect((await libraryRows()).map((r) => r.tmdb_id)).toEqual([4242]);
  });

  it("série annoncée sans saison : une saison incomplète sur Plex n'est pas « disponible »", async () => {
    await saveSettings({ plex: PLEX });
    await wantShow([2]);
    showWorld(plex);
    // Saison 1 complète, saison 2 à un épisode sur trois.
    await showHook();
    expect((await row("r-serie"))?.status).toBe("requested");
  });

  it("série annoncée sans saison : la saison voulue, complète sur Plex, est « disponible » tout de suite, même après une remise en attente", async () => {
    await saveSettings({ plex: PLEX });
    await wantShow([1], "in_progress");
    showWorld(plex);
    await showHook();
    expect((await row("r-serie"))?.status).toBe("available");
  });

  it("série annoncée sans saison, Plex injoignable : rien n'est deviné, la bibliothèque est relue au passage suivant", async () => {
    await saveSettings({ plex: PLEX });
    await wantShow([1]);
    await env.DB.prepare("UPDATE requests SET reopened_at = NULL WHERE id = 'r-serie'").run();
    await env.DB.prepare("UPDATE automation SET plex_synced_at = ?").bind(NOW - 60).run();
    showWorld(() => new Response("", { status: 502 }));
    expect(await showHook()).toBe("unverified");
    expect((await row("r-serie"))?.status).toBe("requested");

    showWorld(plex);
    await run();
    expect((await row("r-serie"))?.status).toBe("available");
  });

  it("une ancienne annonce de la série entière ne vaut plus pour toutes les saisons", async () => {
    await saveSettings({ plex: PLEX });
    await env.DB.prepare("INSERT INTO notified (event_key, media_type, tmdb_id, season, created_at) VALUES ('tv:4242', 'tv', 4242, NULL, ?)")
      .bind(NOW - 86_400)
      .run();
    await wantShow([2]);
    await env.DB.prepare("UPDATE requests SET reopened_at = NULL WHERE id = 'r-serie'").run();
    showWorld(plex);
    await run();
    expect((await row("r-serie"))?.status).toBe("requested");
  });

  const HELD_ID = "0c0c0c0c-1111-4222-8333-444444444444";
  it("une demande remise en attente à la main n'est pas repassée « disponible » par la lecture de Plex", async () => {
    await saveSettings({ plex: PLEX });
    await request(HELD_ID, "movie", 603, "Matrix");
    world({ plex });
    await run();
    expect((await row(HELD_ID))?.status).toBe("available");
    expect((await call("POST", `/v1/admin/requests/${HELD_ID}/reopen`, {}, admin.access_token)).status).toBe(200);
    await run(NOW + PLEX_INTERVAL);
    expect((await row(HELD_ID))?.status).toBe("requested");
    // « Déjà sur Plex » reste possible à la main.
    expect((await call("POST", `/v1/admin/requests/${HELD_ID}/available`, {}, admin.access_token)).status).toBe(200);
    expect((await row(HELD_ID))?.status).toBe("available");
  });

  const libraryRows = async () =>
    (await env.DB.prepare("SELECT media_type, tmdb_id, added_at FROM library ORDER BY tmdb_id").all<{ media_type: string; tmdb_id: number; added_at: number | null }>())
      .results;

  it("note la date d'ajout donnée par Plex et oublie un titre retiré de Plex", async () => {
    await saveSettings({ plex: PLEX });
    // Connus avant la lecture : Matrix (sans date), et un film que Plex n'a plus.
    await env.DB.batch([
      env.DB.prepare("INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at) VALUES ('movie', 603, ?1, ?1)").bind(NOW - 86_400),
      env.DB.prepare("INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at, added_at) VALUES ('movie', 11, ?1, ?1, ?1)").bind(NOW - 86_400),
    ]);
    world({
      plex: (url) =>
        url.pathname === "/library/sections/1/all"
          ? Response.json({ MediaContainer: { Metadata: [{ ratingKey: "11", title: "Matrix", addedAt: 1_700_000_000, Guid: [{ id: "tmdb://603" }] }] } })
          : plex(url),
    });
    await run();
    expect(await libraryRows()).toEqual([
      { media_type: "movie", tmdb_id: 603, added_at: 1_700_000_000 },
      // Sans date chez Plex : l'heure de la lecture.
      { media_type: "tv", tmdb_id: 4242, added_at: NOW },
    ]);
  });

  it("une lecture presque vide n'efface pas la bibliothèque connue", async () => {
    await saveSettings({ plex: PLEX });
    const known = [101, 102, 103, 104, 105].map((id) =>
      env.DB.prepare("INSERT INTO library (media_type, tmdb_id, first_seen_at, last_seen_at) VALUES ('movie', ?1, ?2, ?2)").bind(id, NOW - 86_400),
    );
    await env.DB.batch(known);
    world({ plex });
    await run();
    // Deux titres lus pour sept connus : rien n'est oublié.
    expect((await libraryRows()).map((r) => r.tmdb_id)).toEqual([101, 102, 103, 104, 105, 603, 4242]);
  });

  it("Plex injoignable : rien ne change et l'état est noté", async () => {
    await saveSettings({ plex: PLEX });
    await request("r-matrix", "movie", 603, "Matrix");
    world({ plex: () => new Response("", { status: 502 }) });
    await run();
    expect((await row("r-matrix"))?.status).toBe("requested");
    const status = (await (await call("GET", "/v1/admin/automation", undefined, admin.access_token)).json()) as Record<string, unknown>;
    expect(status).toMatchObject({ plex_status: "unreachable", plex_items: 0 });
  });
});
