# Page de téléchargement

Une adresse courte à partager pour installer HeyWatchlist :
`https://app.heyplex.fr`. Worker Cloudflare
`heywatchlist-site`, sans dépendance, déployé par
`.github/workflows/ci-site.yml` à chaque fusion dans `main` qui touche `site/`.

| Adresse | Comportement |
|---|---|
| `/` sur Android | Redirige vers Google Play. Dans un navigateur intégré (Messenger, Instagram…), qui ne suit pas ce lien, affiche un bouton « Ouvrir dans Google Play » qui ouvre l'app Play Store. |
| `/` sur iPhone | Bouton « Télécharger sur l'App Store » (lien à toucher) et consigne « Ouvrir dans Safari ». Pas de redirection : dans un navigateur intégré (Messenger, ou celui d'Apple), elle n'ouvre pas l'App Store, et Messenger bloque les liens `itms-apps://`. |
| `/` ailleurs | Les deux boutons. |
| `/android`, `/iphone` | Liens directs vers un magasin, quel que soit l'appareil (sur iPhone, `/iphone` montre le bouton App Store). |
| `/confidentialite`, `/suppression-du-compte` | Pages du backend (liaison de service vers `heywatchlist-api`). |

L'app est en vente sur l'App Store français depuis le 3 décembre 2026 : la
page y renvoie directement (`APP_STORE_ID` dans `wrangler.toml`), sans
interroger Apple.

Pas de script, pas de cookie, rien de journalisé par requête.

## Domaine

Une seule fois, dans le tableau de bord Cloudflare : Workers et Pages ›
`heywatchlist-site` › Paramètres › Domaines et routes › Ajouter › Domaine
personnalisé `app.heyplex.fr`. Cloudflare crée l'enregistrement DNS et le certificat. Le
déploiement par la CI ne retire pas ce domaine (`wrangler.toml` n'a pas de
`routes`).

## Tests

```sh
cd site && npm test
```
