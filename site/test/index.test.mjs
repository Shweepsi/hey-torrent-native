// Tests de la page de téléchargement : aucun appel réseau.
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
  messengerIphone:
    "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 [FBAN/MessengerForiOS;FBAV/480.0.0;FBBV/1;FBDV/iPhone16,1;FBMD/iPhone;FBSN/iOS;FBSV/26.1;FBSS/3;FBCR/;FBID/phone;FBLC/fr_FR;FBOP/5]",
  desktop: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
};

const env = { APP_STORE_ID: "123" };
function get(path, ua, e = env) {
  return handle(new Request(`https://exemple.test${path}`, { headers: { "User-Agent": ua } }), e);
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

test("iPhone : redirection vers l'App Store", async () => {
  const r = await get("/", UA.safariIphone);
  assert.equal(r.status, 302);
  assert.equal(r.headers.get("Location"), "https://apps.apple.com/fr/app/id123");
});

test("iPhone dans Messenger : bouton qui ouvre l'app App Store", async () => {
  for (const path of ["/", "/iphone"]) {
    const r = await get(path, UA.messengerIphone);
    assert.equal(r.status, 200);
    const html = await r.text();
    assert.ok(html.includes("itms-apps://apps.apple.com/fr/app/id123"));
    assert.ok(html.includes("Ouvrir dans l’App Store"));
  }
});

test("ordinateur : les deux magasins", async () => {
  const html = await (await get("/", UA.desktop)).text();
  assert.ok(html.includes(PLAY_URL));
  assert.ok(html.includes("https://apps.apple.com/fr/app/id123"));
});

test("liens directs /android et /iphone", async () => {
  assert.equal((await get("/android", UA.desktop)).headers.get("Location"), PLAY_URL);
  assert.equal((await get("/android/", UA.safariIphone)).headers.get("Location"), PLAY_URL);
  assert.equal(
    (await get("/iphone", UA.chromeAndroid)).headers.get("Location"),
    "https://apps.apple.com/fr/app/id123",
  );
});

test("pages légales servies par le backend", async () => {
  const seen = [];
  const API = { fetch: async (req) => (seen.push(new URL(req.url).pathname), new Response("ok")) };
  const r = await get("/confidentialite", UA.desktop, { ...env, API });
  assert.equal(await r.text(), "ok");
  assert.deepEqual(seen, ["/confidentialite"]);
});

test("adresse inconnue : 404", async () => {
  assert.equal((await get("/v1/me", UA.desktop)).status, 404);
});

test("la page ne mentionne aucun service tiers hors des deux magasins", async () => {
  const html = (await (await get("/", UA.desktop)).text()).toLowerCase();
  assert.ok(!html.includes("plex"));
  assert.ok(!html.includes("<script"));
});
