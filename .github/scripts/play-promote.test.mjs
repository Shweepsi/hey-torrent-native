// Tests de play-promote.mjs : Google est simulé (fetch injecté), jamais appelé.
import assert from "node:assert/strict";
import { generateKeyPairSync } from "node:crypto";
import { test } from "node:test";
import { promoteToProduction, versionCodeOf } from "./play-promote.mjs";
import { PlayError } from "./play-upload.mjs";

const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const KEY = JSON.stringify({
  type: "service_account",
  client_email: "ci@projet-factice.iam.gserviceaccount.com",
  private_key: privateKey.export({ type: "pkcs8", format: "pem" }),
  token_uri: "https://oauth2.example.test/token",
});
const reply = (status, body) => new Response(body === undefined ? null : JSON.stringify(body), { status });
const track = (name, code, status = "completed") => ({ track: name, releases: [{ status, versionCodes: [String(code)] }] });

function fakeGoogle(tracks, refuse = {}) {
  const calls = [];
  const fetchFn = async (url, init = {}) => {
    const path = new URL(url).pathname;
    const key = `${init.method ?? "GET"} ${path.replace(/^.*\/edits/, "/edits")}`;
    calls.push({ key, body: init.body });
    if (refuse[key]) return reply(refuse[key].status, { error: { message: refuse[key].message } });
    if (path === "/token") return reply(200, { access_token: "jeton-factice" });
    if (key === "POST /edits") return reply(200, { id: "e1" });
    if (key === "GET /edits/e1/tracks") return reply(200, { tracks });
    if (key === "DELETE /edits/e1") return reply(204);
    return reply(200, {});
  };
  return { calls, fetchFn, keys: () => calls.map((call) => call.key) };
}

const base = { serviceAccount: KEY, packageName: "io.example.app", version: "0.35.1", notes: "Du nouveau.\n", now: 1_800_000_000 };

test("calcule le versionCode comme l'app Android", () => {
  assert.equal(versionCodeOf("0.35.1"), 3501);
  assert.equal(versionCodeOf("1.2.3"), 10203);
  assert.throws(() => versionCodeOf("0.35"), PlayError);
});

test("passe la version du test fermé en production avec les nouveautés", async () => {
  const google = fakeGoogle([track("alpha", 3501), track("production", 3002)]);
  assert.deepEqual(await promoteToProduction({ ...base, fetchFn: google.fetchFn }), { versionCode: 3501, outcome: "sent" });
  const put = google.calls.find((call) => call.key === "PUT /edits/e1/tracks/production");
  assert.deepEqual(JSON.parse(put.body), {
    track: "production",
    releases: [{ versionCodes: ["3501"], status: "completed", releaseNotes: [{ language: "fr-FR", text: "Du nouveau." }] }],
  });
  assert.equal(google.keys().at(-1), "POST /edits/e1:commit");
});

test("le contrôle valide puis abandonne, sans rien envoyer", async () => {
  const google = fakeGoogle([track("alpha", 3501)]);
  assert.equal((await promoteToProduction({ ...base, checkOnly: true, fetchFn: google.fetchFn })).outcome, "checked");
  assert.deepEqual(google.keys().slice(-2), ["POST /edits/e1:validate", "DELETE /edits/e1"]);
  assert.ok(!google.keys().some((key) => key.endsWith(":commit")));
});

test("ne fait rien si la version est déjà en production", async () => {
  const google = fakeGoogle([track("production", 3501)]);
  assert.equal((await promoteToProduction({ ...base, fetchFn: google.fetchFn })).outcome, "already");
  assert.ok(!google.keys().some((key) => key.startsWith("PUT")));
});

test("refuse une version jamais envoyée en test, en brouillon ou plus ancienne", async () => {
  for (const tracks of [[], [track("alpha", 3200)], [track("alpha", 3501, "draft")], [track("alpha", 3501), track("production", 3600)]]) {
    const google = fakeGoogle(tracks);
    await assert.rejects(promoteToProduction({ ...base, fetchFn: google.fetchFn }), PlayError);
    assert.ok(!google.keys().some((key) => key.startsWith("PUT")));
  }
});

test("refuse des nouveautés vides ou trop longues avant tout appel", async () => {
  for (const notes of [" ", "a".repeat(501)]) {
    const google = fakeGoogle([]);
    await assert.rejects(promoteToProduction({ ...base, notes, fetchFn: google.fetchFn }), PlayError);
    assert.equal(google.calls.length, 0);
  }
});

test("rapporte le refus de Google, sans la clé", async () => {
  const google = fakeGoogle([track("alpha", 3501)], { "POST /edits/e1:commit": { status: 403, message: "The caller does not have permission" } });
  await assert.rejects(promoteToProduction({ ...base, fetchFn: google.fetchFn }), (error) => {
    assert.match(error.message, /Envoi à Google : The caller does not have permission/);
    assert.ok(!error.message.includes("PRIVATE KEY"));
    return true;
  });
});
