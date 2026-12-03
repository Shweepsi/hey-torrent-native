// Page de téléchargement de HeyWatchlist : une adresse courte à partager.
// Android → Google Play ; iPhone → App Store dès que l'app y est publiée,
// sinon « bientôt ». Les navigateurs intégrés (Messenger, Instagram…) ne
// suivent pas un simple lien Play : la page y montre un bouton qui ouvre
// l'app Play Store. Aucun cookie, aucun traceur, rien n'est journalisé.

export const PACKAGE = "io.github.shweepsi.heywatchlist";
export const PLAY_URL = `https://play.google.com/store/apps/details?id=${PACKAGE}`;
// Ouvre l'app Play Store depuis un navigateur intégré ; sans elle, revient à
// la page web de Google Play.
export const PLAY_INTENT =
  `intent://details?id=${PACKAGE}#Intent;scheme=market;package=com.android.vending;` +
  `S.browser_fallback_url=${encodeURIComponent(PLAY_URL)};end`;

const APP_STORE_CACHE_SECONDS = 3600;

/** Plateforme et navigateur d'après l'en-tête User-Agent. */
export function classify(userAgent) {
  const ua = userAgent || "";
  // iPadOS se présente comme un Mac : on ne le devine pas, il a le bouton.
  const platform = /iPhone|iPad|iPod/.test(ua)
    ? "ios"
    : /Android/.test(ua)
      ? "android"
      : "other";
  // Navigateurs intégrés aux apps : Facebook, Messenger, Instagram, Snapchat,
  // TikTok, LinkedIn, Line, et les WebView Android (« ; wv) »).
  const inApp =
    /FBAN|FBAV|FB_IAB|Messenger|Instagram|Snapchat|musical_ly|BytedanceWebview|LinkedInApp|Line\//.test(ua) ||
    /; wv\)/.test(ua);
  return { platform, inApp };
}

export function appStoreUrl(id) {
  return `https://apps.apple.com/fr/app/id${id}`;
}

/**
 * Vrai si l'app est en vente sur l'App Store français. Réponse d'Apple gardée
 * une heure en cache : la page bascule seule après la publication.
 */
export async function isOnAppStore(env, fetchFn = fetch) {
  const id = env.APP_STORE_ID;
  if (!id) return false;
  try {
    const response = await fetchFn(
      `https://itunes.apple.com/lookup?id=${encodeURIComponent(id)}&country=fr`,
      { cf: { cacheTtl: APP_STORE_CACHE_SECONDS, cacheEverything: true } },
    );
    if (!response.ok) return false;
    const body = await response.json();
    return Number(body?.resultCount) > 0;
  } catch {
    return false;
  }
}

function redirect(url) {
  return new Response(null, {
    status: 302,
    headers: { Location: url, "Cache-Control": "no-store" },
  });
}

export async function handle(request, env, fetchFn = fetch) {
  const url = new URL(request.url);
  const { platform, inApp } = classify(request.headers.get("User-Agent"));
  const path = url.pathname.replace(/\/+$/, "") || "/";

  // Pages légales du backend, sous l'adresse courte.
  if ((path === "/confidentialite" || path === "/suppression-du-compte") && env.API) {
    return env.API.fetch(new Request(new URL(path, "https://api.invalid"), { method: "GET" }));
  }

  const routes = { "/": platform, "/android": "android", "/iphone": "ios" };
  if (!(path in routes)) {
    return new Response("Page introuvable.", {
      status: 404,
      headers: { "Content-Type": "text/plain; charset=utf-8" },
    });
  }
  const target = routes[path];
  const iosLive = await isOnAppStore(env, fetchFn);

  // Redirection directe quand le magasin s'ouvrira à coup sûr.
  if (target === "android" && platform === "android" && !inApp) return redirect(PLAY_URL);
  if (target === "android" && platform !== "android") return redirect(PLAY_URL);
  if (target === "ios" && iosLive) return redirect(appStoreUrl(env.APP_STORE_ID));

  return new Response(renderPage({ target, inApp, iosLive, appStoreId: env.APP_STORE_ID }), {
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
      "Content-Security-Policy":
        "default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
      "Referrer-Policy": "no-referrer",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

/** Page affichée : `target` est la plateforme visée (android, ios, other). */
export function renderPage({ target, inApp, iosLive, appStoreId }) {
  const playButton = (primary) =>
    `<a class="btn${primary ? " primary" : ""}" href="${target === "android" && inApp ? PLAY_INTENT : PLAY_URL}">` +
    `${target === "android" && inApp ? "Ouvrir dans Google Play" : "Télécharger sur Google Play"}</a>`;
  const iosButton = (primary) =>
    iosLive
      ? `<a class="btn${primary ? " primary" : ""}" href="${appStoreUrl(appStoreId)}">Télécharger sur l’App Store</a>`
      : `<p class="soon">iPhone : bientôt sur l’App Store.</p>`;

  let actions;
  if (target === "android") {
    actions = playButton(true);
    if (inApp) {
      actions += `<p class="hint">Si rien ne s’ouvre, touchez ⋮ puis « Ouvrir dans le navigateur ».</p>`;
    }
  } else if (target === "ios") {
    actions = iosButton(true);
    if (!iosLive) {
      actions += `<p class="hint">Le bouton apparaîtra ici dès sa sortie.</p>`;
    }
  } else {
    actions = `${playButton(true)}${iosButton(false)}` +
      `<p class="hint">Ouvrez cette adresse sur votre téléphone pour l’installer.</p>`;
  }

  return `<!doctype html>
<html lang="fr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>HeyWatchlist</title>
<meta name="description" content="Que regarder ce soir ? Films et séries à découvrir, suggestions de l’IA et votre watchlist.">
<meta property="og:title" content="HeyWatchlist">
<meta property="og:description" content="Que regarder ce soir ? Films et séries à découvrir, suggestions de l’IA et votre watchlist.">
<meta property="og:image" content="/apercu.png">
<meta property="og:type" content="website">
<meta name="theme-color" content="#f3f5fa" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#0c0c0f" media="(prefers-color-scheme: dark)">
<link rel="icon" href="/icone.png">
<link rel="apple-touch-icon" href="/apple-touch-icon.png">
<style>
@font-face { font-family: Titre; src: url(/titre.ttf) format("truetype"); font-weight: 800; font-display: swap; }
:root {
  --bg: #f3f5fa; --text: #0f1115; --muted: rgba(15,17,21,.68); --primary: #1a66cc;
  --fill-a: #1a66cc; --fill-b: #1757b0; --glass: rgba(255,255,255,.55); --border: rgba(0,0,0,.12);
  --halo-1: rgba(26,102,204,.22); --halo-2: rgba(124,92,255,.16);
}
@media (prefers-color-scheme: dark) {
  :root {
    --bg: #0c0c0f; --text: #f5f5f8; --muted: rgba(245,245,248,.72); --primary: #4f9cf7;
    --fill-a: #2e74db; --fill-b: #2462c8; --glass: rgba(255,255,255,.09); --border: rgba(255,255,255,.2);
    --halo-1: rgba(79,156,247,.28); --halo-2: rgba(124,92,255,.22);
  }
}
* { box-sizing: border-box; }
html, body { margin: 0; min-height: 100%; }
body {
  background: var(--bg); color: var(--text);
  font: 17px/1.45 -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  display: grid; place-items: center; min-height: 100vh; min-height: 100dvh; padding: 24px 16px;
  background-image: radial-gradient(60% 45% at 15% 10%, var(--halo-1), transparent 70%),
                    radial-gradient(55% 45% at 90% 95%, var(--halo-2), transparent 70%);
}
main {
  width: 100%; max-width: 380px; text-align: center; padding: 36px 24px 28px;
  background: var(--glass); border: 1px solid var(--border); border-radius: 28px;
  -webkit-backdrop-filter: blur(24px); backdrop-filter: blur(24px);
}
img { width: 96px; height: 96px; border-radius: 22px; display: block; margin: 0 auto 18px; }
h1 { font-family: Titre, sans-serif; font-weight: 800; font-size: 34px; letter-spacing: -.02em; margin: 0 0 6px; }
h1 span { color: var(--primary); }
.tagline { color: var(--muted); margin: 0 0 26px; }
.btn {
  display: block; padding: 15px 20px; border-radius: 999px; text-decoration: none; font-weight: 600;
  color: var(--text); background: var(--glass); border: 1px solid var(--border); margin-top: 10px;
}
.btn.primary {
  color: #fff; border-color: transparent;
  background: linear-gradient(180deg, var(--fill-a), var(--fill-b));
  box-shadow: inset 0 1px 0 rgba(255,255,255,.35), 0 8px 24px var(--halo-1);
}
.soon { margin: 14px 0 0; font-weight: 600; }
.hint { color: var(--muted); font-size: 14px; margin: 14px 0 0; }
</style>
</head>
<body>
<main>
<img src="/icone.png" alt="" width="96" height="96">
<h1><span>Hey</span>Watchlist</h1>
<p class="tagline">Que regarder ce soir ? Films et séries à découvrir, suggestions de l’IA et votre watchlist.</p>
${actions}
</main>
</body>
</html>`;
}

export default {
  fetch(request, env) {
    return handle(request, env);
  },
};
