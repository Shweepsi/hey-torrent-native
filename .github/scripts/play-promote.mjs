#!/usr/bin/env node
// Passe en production, sur Google Play, une version déjà envoyée sur une piste
// de test (play-upload.mjs), par l'API Google Play Developer v3, sans
// dépendance : Node seul. Aucun AAB n'est renvoyé.
//
// Usage : node play-promote.mjs [--verifier]
//   --verifier  fait valider la modification par Google, puis l'abandonne.
// Environnement :
//   PLAY_SERVICE_ACCOUNT_JSON  clé JSON du compte de service. Secret, jamais affiché.
//   PLAY_PACKAGE_NAME          nom du paquet
//   APP_VERSION                version à publier (0.35.1)
//   NOTES_FILE                 nouveautés de cette version, en français
//
// Pays de distribution : ceux déjà choisis dans la Play Console, inchangés.
import { readFile } from "node:fs/promises";
import { pathToFileURL } from "node:url";
import { API, PlayError, accessToken, expectOk, readServiceAccount } from "./play-upload.mjs";

const NOTES_MAX = 500;

/** Même calcul que android/ : 0.35.1 -> 3501. */
export function versionCodeOf(version) {
  const match = /^(\d+)\.(\d+)\.(\d+)$/.exec(String(version ?? "").trim());
  if (!match) throw new PlayError(`Version illisible : ${version}.`);
  const [major, minor, patch] = match.slice(1).map(Number);
  return major * 10000 + minor * 100 + patch;
}

const holds = (track, code, statuses) =>
  (track.releases ?? []).some(
    (release) => statuses.includes(release.status) && (release.versionCodes ?? []).includes(String(code)),
  );

/** Renvoie le numéro et l'issue : `already`, `checked` ou `sent`. */
export async function promoteToProduction({ serviceAccount, packageName, version, notes, checkOnly = false, fetchFn = fetch, now }) {
  if (!packageName) throw new PlayError("PLAY_PACKAGE_NAME est vide.");
  const text = String(notes ?? "").trim();
  if (!text) throw new PlayError("Nouveautés vides.");
  if (text.length > NOTES_MAX) throw new PlayError(`Nouveautés trop longues : ${text.length} caractères, ${NOTES_MAX} au plus.`);
  const versionCode = versionCodeOf(version);

  const token = await accessToken(readServiceAccount(serviceAccount), fetchFn, now);
  const auth = { authorization: `Bearer ${token}` };
  const app = `${API}/${encodeURIComponent(packageName)}`;
  const edit = await expectOk(await fetchFn(`${app}/edits`, { method: "POST", headers: auth }), "Ouverture de la modification");
  const editUrl = `${app}/edits/${encodeURIComponent(edit.id)}`;

  const { tracks = [] } = await expectOk(await fetchFn(`${editUrl}/tracks`, { headers: auth }), "Lecture des pistes");
  const production = tracks.find((track) => track.track === "production");
  if (production && holds(production, versionCode, ["completed"])) return { versionCode, outcome: "already" };
  if (!tracks.some((track) => track.track !== "production" && holds(track, versionCode, ["completed", "inProgress"]))) {
    throw new PlayError(`La version ${versionCode} n'est sur aucune piste de test : lancer d'abord CI Android avec l'envoi sur Google Play.`);
  }
  // Jamais de retour en arrière : une version plus récente resterait bloquée.
  const live = (production?.releases ?? []).flatMap((release) => release.versionCodes ?? []).map(Number);
  if (live.some((code) => code > versionCode)) {
    throw new PlayError(`La production a déjà une version plus récente que ${versionCode} (${Math.max(...live)}).`);
  }

  await expectOk(
    await fetchFn(`${editUrl}/tracks/production`, {
      method: "PUT",
      headers: { ...auth, "content-type": "application/json" },
      body: JSON.stringify({
        track: "production",
        releases: [{ versionCodes: [String(versionCode)], status: "completed", releaseNotes: [{ language: "fr-FR", text }] }],
      }),
    }),
    "Passage en production",
  );
  if (checkOnly) {
    await expectOk(await fetchFn(`${editUrl}:validate`, { method: "POST", headers: auth }), "Contrôle par Google");
    await expectOk(await fetchFn(editUrl, { method: "DELETE", headers: auth }), "Abandon de la modification");
    return { versionCode, outcome: "checked" };
  }
  await expectOk(await fetchFn(`${editUrl}:commit`, { method: "POST", headers: auth }), "Envoi à Google");
  return { versionCode, outcome: "sent" };
}

const SUMMARY = {
  already: (code) => `La version ${code} est déjà en production : rien à faire.`,
  checked: (code) => `Contrôle réussi : la version ${code} peut passer en production. Rien n'a été envoyé.`,
  sent: (code) => `Version ${code} envoyée en production ; elle sort dès que Google l'a examinée.`,
};

async function main() {
  const { versionCode, outcome } = await promoteToProduction({
    serviceAccount: process.env.PLAY_SERVICE_ACCOUNT_JSON,
    packageName: process.env.PLAY_PACKAGE_NAME,
    version: process.env.APP_VERSION,
    notes: await readFile(process.env.NOTES_FILE ?? "", "utf8"),
    checkOnly: process.argv.includes("--verifier"),
  });
  console.log(`::notice title=Google Play::${SUMMARY[outcome](versionCode)}`);
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  main().catch((error) => {
    const message = error instanceof PlayError ? error.message : `erreur inattendue (${error?.name ?? typeof error})`;
    console.log(`::error title=Google Play::${message}`);
    process.exitCode = 1;
  });
}
