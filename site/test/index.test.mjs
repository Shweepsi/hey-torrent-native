// Tests de la page de téléchargement : aucun appel réseau, Apple est simulé.
import { test } from "node:test";
import assert from "node:assert/strict";
import { classify, handle, PLAY_URL, PLAY_INTENT } from "../src/index.js";

const UA = {
  chromeAndroid:
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36",
  messengerAndroid:
    "Mozilla/5.0 (Linux; Android 14; SM-S911B Build/UP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0 Mobile Safari/537.36 [FB_IAB/Orca-Android;FBAV/480.0.0;]",
  safariIphone:
    "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.1 Mobile/15E148 Safari/604.1",
  desktop: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
};

const env = { APP_STORE_ID: "123" };
const apple = (resultCount, ok = true) => async () =>
  new Response(JSON.stringify({ resultCount }), { status: ok ? 200 : 503 });
const failing = async () => {
  throw new Error("réseau");
};

function get(path, ua, fetchFn = apple(0), e = env) {
  return handle(new Request(`https://exemple.test${path}`, { headers: { "User-Agent": ua } }), e, fetchFn);
}

test("reconnaît la plateforme et les navigateurs intégrés", () => {
  assert.deepEqual(classify(UA.chromeAndroid), { platform: "android", inApp: false });
  assert.deepEqual(classify(UA.messengerAndroid), { platform: "android", inApp: true });
  assert.deepEqual(classify(UA.safariIphone), { platform: "ios", inApp: false });
  assert.deepEqual(classify(UA.desktop), { platform: "other", inApp: false });
  assert.deepEqual(classify(null), { platform: "other", inApp: false });
});

test("Android dans Chrome : redirection vers Google Play", async () => {
  const r = await get("/", UA.chromeAndroid);
  assert.equal(r.status, 302);
  assert.equal(r.headers.get("Location"), PLAY_URL);
});

test("Android dans Messenger : bouton qui ouvre l'app Play Store", async () => {
  const r = await get("/", UA.messengerAndroid);
  assert.equal(r.status, 200);
  const html = await r.text();
  assert.ok(html.includes(PLAY_INTENT));
  assert.ok(html.includes("Ouvrir dans Google Play"));
});

test("iPhone, app pas encore publiée : « bientôt »", async () => {
  const r = await get("/", UA.safariIphone, apple(0));
  assert.equal(r.status, 200);
  const html = await r.text();
  assert.ok(html.includes("bientôt sur l’App Store"));
  assert.ok(!html.includes("apps.apple.com"));
});

test("iPhone, app publiée : redirection vers l'App Store", async () => {
  const r = await get("/", UA.safariIphone, apple(1));
  assert.equal(r.status, 302);
  assert.equal(r.headers.get("Location"), "https://apps.apple.com/fr/app/id123");
});

test("Apple injoignable ou en erreur : « bientôt », jamais d'erreur", async () => {
  for (const fetchFn of [failing, apple(1, false)]) {
    const r = await get("/", UA.safariIphone, fetchFn);
    assert.equal(r.status, 200);
    assert.ok((await r.text()).includes("bientôt"));
  }
});

test("ordinateur : les deux magasins", async () => {
  const html = await (await get("/", UA.desktop, apple(1))).text();
  assert.ok(html.includes(PLAY_URL));
  assert.ok(html.includes("https://apps.apple.com/fr/app/id123"));
});

test("liens directs /android et /iphone", async () => {
  assert.equal((await get("/android", UA.desktop)).headers.get("Location"), PLAY_URL);
  assert.equal((await get("/android/", UA.safariIphone)).headers.get("Location"), PLAY_URL);
  const html = await (await get("/iphone", UA.chromeAndroid, apple(0))).text();
  assert.ok(html.includes("bientôt"));
});

test("pages légales servies par le backend", async () => {
  const seen = [];
  const API = { fetch: async (req) => (seen.push(new URL(req.url).pathname), new Response("ok")) };
  const r = await get("/confidentialite", UA.desktop, apple(0), { ...env, API });
  assert.equal(await r.text(), "ok");
  assert.deepEqual(seen, ["/confidentialite"]);
});

test("adresse inconnue : 404", async () => {
  assert.equal((await get("/v1/me", UA.desktop)).status, 404);
});

test("sans identifiant Apple, Apple n'est pas interrogé", async () => {
  const r = await get("/", UA.safariIphone, failing, {});
  assert.equal(r.status, 200);
});

test("la page ne mentionne aucun service tiers hors des deux magasins", async () => {
  const html = (await (await get("/", UA.desktop)).text()).toLowerCase();
  assert.ok(!html.includes("plex"));
  assert.ok(!html.includes("<script"));
});
