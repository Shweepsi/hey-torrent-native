/**
 * Pages publiques exigées par les stores : politique de confidentialité
 * (`/confidentialite`, liée depuis les Réglages des apps et les fiches App Store
 * et Google Play) et suppression du compte (`/suppression-du-compte`, demandée
 * par la section « Sécurité des données » de Google Play).
 *
 * Elles décrivent ce que fait réellement le code : à relire à chaque nouvelle
 * donnée collectée (`docs/PUBLICATION.md`). Le contact du responsable vient de
 * la variable `PRIVACY_CONTACT` du Worker ; sans elle, la page renvoie vers
 * l'administrateur du serveur.
 */
import type { Env } from "./env";

export const PRIVACY_PATH = "/confidentialite";
export const ACCOUNT_DELETION_PATH = "/suppression-du-compte";

/** Date de la dernière modification du texte, affichée en tête des pages. */
const UPDATED = "2 décembre 2026";

function escape(text: string): string {
  return text
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

/**
 * Adresse e-mail de `PRIVACY_CONTACT`, si c'en est une : les apps la proposent.
 * Même règle que le cœur (`plausible_email`) : une seule `@`, un point dans le
 * domaine, ni au début ni à la fin, aucun blanc.
 */
export function contactEmail(env: Env): string | null {
  const value = env.PRIVACY_CONTACT?.trim();
  const plain = /^[^\s@\p{Cc}]+@(?!\.)[^\s@\p{Cc}]*\.[^\s@\p{Cc}]*(?<!\.)$/u;
  return value && value.length <= 254 && plain.test(value) ? value : null;
}

function contact(env: Env): string {
  const value = env.PRIVACY_CONTACT?.trim();
  if (!value) return "l’administrateur du service";
  const safe = escape(value);
  return contactEmail(env) ? `<a href="mailto:${safe}">${safe}</a>` : safe;
}

function page(title: string, body: string): Response {
  const html = `<!doctype html>
<html lang="fr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title} · HeyWatchlist</title>
<style>
:root { color-scheme: light dark; }
body { font: 16px/1.6 system-ui, sans-serif; max-width: 42rem; margin: 0 auto; padding: 2rem 1rem; }
h1 { font-size: 1.6rem; } h2 { font-size: 1.15rem; margin-top: 2rem; }
small { opacity: .7; }
</style>
</head>
<body>
<h1>${title}</h1>
<p><small>HeyWatchlist · mise à jour le ${UPDATED}</small></p>
${body}
</body>
</html>
`;
  return new Response(html, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "public, max-age=3600",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'",
      "x-content-type-options": "nosniff",
    },
  });
}

export function privacyPolicy(env: Env): Response {
  const who = contact(env);
  return page(
    "Politique de confidentialité",
    `<p>HeyWatchlist permet de découvrir des films et des séries, de tenir sa watchlist et de recevoir des
suggestions personnalisées. Tout le monde peut créer un compte. L’administrateur peut en plus associer
le compte d’un proche à son serveur Plex : la watchlist de ce proche devient alors des demandes, et il
est prévenu quand un titre est disponible. Le responsable des données est l’administrateur du service ;
pour toute question : ${who}.</p>

<h2>Données collectées</h2>
<ul>
<li><strong>Compte</strong> : l’identifiant que Apple ou Google transmet à la connexion, votre adresse
e-mail si le fournisseur l’a vérifiée (elle sert seulement à relier un compte Apple et un compte Google
de la même personne) et votre prénom, ainsi que l’état du compte (actif ou bloqué) et, s’il y a lieu,
son association au serveur Plex de l’administrateur. L’administrateur peut aussi enregistrer d’avance
l’adresse e-mail d’un proche pour associer son compte dès sa création.</li>
<li><strong>Watchlist</strong> : les titres que vous ajoutez, les saisons choisies et les dates d’ajout ;
pour un compte associé, l’état de chaque demande ; pour un compte libre, les titres marqués « Vu » et la
date.</li>
<li><strong>Notifications</strong> : le jeton de notification de votre appareil (Apple ou Google), pour
vous prévenir qu’un titre demandé est arrivé (compte associé), ou qu’un titre de votre watchlist arrive en
streaming en France ou sort une nouvelle saison (compte libre).</li>
<li><strong>Historique Plex</strong> (comptes associés) : si l’administrateur a relié votre compte à votre
compte sur son serveur Plex, la liste des films et des séries que vous y avez regardés ou commencés, avec la date. Elle
sert à ne pas vous proposer ce que vous avez déjà vu et à calculer vos suggestions.</li>
<li><strong>Diagnostics de plantage</strong> (Android) : en cas de plantage, Firebase Crashlytics (Google)
reçoit la trace technique de l’erreur, le modèle de l’appareil, la version d’Android et de l’app. Aucune
donnée de compte n’y est jointe.</li>
</ul>
<p>Aucune publicité, aucun pistage entre apps ou sites, aucune revente de données.</p>

<h2>Suggestions par intelligence artificielle</h2>
<p>La rangée « Choisi pour toi » est facultative et demande votre accord, dans les Réglages de l’app.
Si vous le donnez, une fois par jour, la liste de votre watchlist (titres marqués « Vu » compris), celle
des titres que vous avez regardés sur Plex (compte associé et relié seulement) et une liste de titres candidats sont envoyées à Claude, l’intelligence artificielle
d’Anthropic, qui choisit parmi ces candidats. Ni votre nom, ni votre adresse e-mail, ni aucun identifiant
ne lui sont transmis. Sans accord, rien ne lui est envoyé : les suggestions viennent de TMDB. Vous
pouvez retirer l’accord à tout moment au même endroit ; les choix gardés sont alors effacés.</p>
<p>La recherche avec l’IA, sur Découvrir, n’est utilisée que si vous la lancez : seule la phrase que
vous tapez est envoyée à Claude, qui propose des titres ensuite retrouvés sur TMDB. Ni votre nom, ni
votre adresse e-mail, ni votre historique ne lui sont transmis, et la phrase n’est pas gardée.</p>

<h2>Où sont-elles gardées</h2>
<p>Sur les serveurs Cloudflare (Worker et base D1) de l’administrateur, transmises chiffrées (HTTPS).
Les sessions sont protégées par des jetons dont seul un condensé est gardé. Les affiches et les fiches
des films viennent de TMDB : votre appareil les télécharge directement depuis TMDB, qui voit alors son
adresse IP. Les notifications passent par Apple (APNs) ou Google (Firebase Cloud Messaging). Avec votre
accord seulement, Anthropic reçoit les listes de titres décrites ci-dessus ; une recherche avec l’IA lui
envoie seulement la phrase tapée.</p>

<h2>Qui y a accès</h2>
<p>L’administrateur voit les comptes (prénom, adresse e-mail, nombre de titres de la watchlist) et, pour
les comptes associés, les demandes de titres avec le prénom de qui les a faites. Personne d’autre, sauf les
prestataires techniques cités ci-dessus, pour le seul fonctionnement du service.</p>

<h2>Durée et suppression</h2>
<p>Les données sont gardées tant que le compte existe. « Supprimer mon compte », dans les Réglages de
l’app, efface immédiatement le compte, sa watchlist, son historique Plex gardé par l’app, ses
suggestions, ses sessions et ses appareils ; les demandes que
plus personne n’attend sont effacées avec lui. Voir aussi
<a href="${ACCOUNT_DELETION_PATH}">la suppression du compte</a>.</p>

<h2>Vos droits</h2>
<p>Vous pouvez demander l’accès à vos données, leur rectification ou leur effacement en écrivant à ${who}.
Vous pouvez aussi saisir la CNIL (cnil.fr).</p>

<h2>Contenu</h2>
<p>HeyWatchlist n’héberge, ne fournit et ne recommande aucun contenu à télécharger. Les informations sur
les films et séries viennent de TMDB. Cette app utilise l’API de TMDB sans être approuvée ni certifiée
par TMDB.</p>`,
  );
}

export function accountDeletion(env: Env): Response {
  const who = contact(env);
  return page(
    "Supprimer votre compte HeyWatchlist",
    `<h2>Depuis l’app</h2>
<ol>
<li>Ouvrez HeyWatchlist et allez dans l’onglet <strong>Réglages</strong>.</li>
<li>Touchez <strong>Supprimer mon compte</strong>, puis confirmez.</li>
</ol>
<h2>Sans l’app</h2>
<p>Écrivez à ${who} en indiquant l’adresse e-mail de votre compte Apple ou Google : le compte est supprimé
sous 30 jours.</p>
<h2>Ce qui est supprimé</h2>
<p>Le compte (identifiant Apple ou Google, adresse e-mail, prénom), la watchlist, l’historique Plex gardé
par l’app, les suggestions, les sessions et les jetons de notification, immédiatement et définitivement. Les demandes que plus personne n’attend sont
supprimées aussi. Une demande qu’une autre personne attend toujours reste, sans lien avec vous.</p>`,
  );
}
