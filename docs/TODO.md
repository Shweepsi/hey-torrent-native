# Reste à faire

Travail restant après l'écriture du squelette du jalon 1. Le détail de chaque
jalon est dans `docs/PLAN.md` ; les décisions dans `docs/DECISIONS.md`. Cocher
une ligne ici seulement quand elle est faite **et vérifiée**.

## Pour clore le jalon 1

Le jalon 1 est fini quand le propriétaire installe l'app iPhone par TestFlight
et l'APK sur Android, et que les deux affichent « pong » venu du Rust. Rien de
cela n'a encore été compilé : seul le cœur Rust se teste en local, Android et
iOS ne se compilent que sur GitHub Actions.

- [ ] Premiers tours de CI : corriger les versions et réglages (Gradle, AGP,
      Compose, XcodeGen, Xcode, fastlane) qui n'ont pas pu être vérifiés sans
      SDK Android ni Mac.
- [ ] Créer l'identifiant d'app `io.github.shweepsi.heywatchlist` chez Apple
      (`docs/CI.md`, étape 2), avant le premier envoi : il est définitif après
      publication. Le code l'utilise déjà (`applicationId` Android, bundle iOS).
- [ ] Secrets GitHub : signature Android, certificats et clé d'API App Store
      Connect pour fastlane, `GOOGLE_SERVICES_JSON` (voir `docs/CI.md`).
- [ ] Signature iOS configurée (workflow manuel « iOS - configurer la
      signature », voir `docs/CI.md`), premier envoi TestFlight réussi, puis
      installation sur iPhone.
- [ ] APK admin récupéré en artefact de la CI, installé sur Android.
- [ ] Accessibilité du verre : « Réduire la transparence » (iOS) et
      « Supprimer les animations » (Android), voir `docs/DESIGN.md`.

## Jalon 2 : backend Cloudflare et connexion

Le code est écrit (`backend/`, `core/src/account.rs`, écrans d'accueil et de
Réglages) ; le Worker et le cœur sont testés en local. Reste à le vérifier en
vrai :

- [ ] Lancer `node backend/scripts/configurer-backend.mjs` sur le PC du
      propriétaire (jeton Cloudflare, secrets du Worker, réglages GitHub).
- [ ] Premier déploiement du Worker et migrations D1 par la CI (fusion dans
      `main`), puis `GET /v1/health` qui répond.
- [ ] Premiers tours de CI Android et iOS du jalon : Credential Manager,
      `WebAuthenticationSession`, Keychain, Keystore n'ont jamais été compilés.
- [ ] Capacité « Sign in with Apple » ajoutée par la CI à l'identifiant d'app,
      profil régénéré.
- [ ] Fini quand : un proche se connecte avec Apple sur iPhone, le
      propriétaire accepte sa demande dans l'onglet Accès de l'APK admin, et
      le proche voit son prénom dans Réglages.
- [ ] App Review : envoyer `DEMO_CODE` depuis hey-kit, essayer le code dans
      l'app, puis le coller avec le texte des notes de revue dans App Store
      Connect et la Play Console (`docs/PUBLICATION.md`).
- [x] Clients Google (Web, Android ×3 avec SHA-1 : APK public, APK admin,
      version Play ; iOS) et écran de consentement en production
      (2026-11-30), puis relancer le script pour les poser.
- [ ] Clé « Sign in with Apple » pour la révocation à la suppression du compte
      (exigée par Apple avant la publication).

## Jalon 3 : Découvrir (priorité n°1)

Écrit (v0.3.0). La CI de la PR #9 est verte : les apps Android et iPhone se
compilent et leurs tests passent (le 2026-11-26). Rien n'a encore été vu sur
appareil.

- [x] Le Worker relaie TMDB (clé de l'app) avec cache D1 ; 130 tests Vitest
      passent en local.
- [x] Cœur : client TMDB et cache SQLite hors ligne ; tests `wiremock` passent
      en local.
- [ ] Poser le secret `TMDB_API_KEY` sur le Worker (relancer
      `backend/scripts/configurer-backend.mjs`), puis déployer : sans lui le
      relais répond `provider_unavailable`.
- [x] Android : écrans Découvrir, Genre, recherche et fiche vus sur le
      téléphone du propriétaire ; design validé en v0.13.9 (`docs/DESIGN.md`).
- [ ] iPhone : voir ces écrans sur un vrai appareil (TestFlight) et les
      aligner sur le design validé d'Android.
- [ ] Confirmer la raison `E174.1` de `DiskSpace` dans `PrivacyInfo.xcprivacy`.
- [x] Badge « Sur Plex », rangées « Pour toi » et « Arrivé récemment sur
      Plex », « De la même saga » et titres similaires revus (v0.14.0,
      `docs/DECISIONS.md`, « découverte personnalisée »). Tests du Worker et du
      cœur passés en local ; Android et iPhone compilés par la CI seulement.
- [ ] Voir ces nouveautés sur le téléphone du propriétaire (badge lisible sur
      affiche claire, rangées, fiche d'un film déjà sur Plex).
- [x] Historique Plex par invité et « Choisi pour toi » par Claude (v0.15.0,
      `docs/DECISIONS.md`). Tests du Worker et du cœur passés en local ;
      Android et iPhone compilés par la CI seulement.
- [ ] Vérifier sur le serveur Plex du propriétaire : la liste des comptes
      s'affiche dans Accès, l'historique d'un invité relié est bien lu (les
      titres vus sortent de « Pour toi »), puis « Choisi pour toi » apparaît
      dans la journée après l'accord. Depuis v0.27.0, vérifier aussi l'import
      en « Vu » : les films de l'historique arrivent dans « Déjà vus » en
      quelques heures, une série seulement quand tous ses épisodes sont lus
      (le Worker lit `/library/metadata/{clé}/children` ; si Plex ne donne pas
      `leafCount` par saison, aucune série n'est importée). Une lecture
      commencée puis abandonnée peut-elle figurer dans l'historique ?
- [ ] Régler le Liquid Glass et le contraste des affiches claires sur appareil
      (allers et retours TestFlight) ; vérifier R8 avec Coil (`assemblePublicRelease`).
- [ ] Vérifier sur iOS 26 : `.searchable` dans `Tab(role: .search)`, transition
      zoom de la fiche, pluriels des chaînes.
- [ ] Vider la pile de navigation de Découvrir à l'expiration de session ?
      (choix produit, non tranché ; comme la déconnexion volontaire, on la garde).

## Jalon 4 : watchlist et demandes

- [x] Ajout depuis la fiche, création de la demande, rattachement à une
      demande existante (Worker, cœur, Android, iPhone).
- [x] États : demandée, en cours, disponible, refusée.
- [x] Synchronisation avec D1, file d'attente hors ligne, dernière
      modification gagnante.
- [x] Séries : série entière ou saisons au choix (décidé le 2026-11-26). Remplacé le 2026-12-15 : saisons cochées seulement (0.31.0).
- [ ] CI verte sur Android et iPhone, puis essai sur appareil : Camille
      demande un film sur iPhone et la demande apparaît dans D1.
- [x] État « déjà disponible » : un film présent dans `library` affiche
      « Disponible sur Plex » au lieu du bouton d'ajout (v0.14.0).
- [ ] Ajout en un geste depuis une affiche (appui long dans Découvrir).

## Jalon 5 : espace admin (APK Android)

- [x] Cœur, derrière `admin` : client Torznab (recherche en parallèle, délai de
      6 s par source, résultats au fil de l'eau), tri des releases
      francophones (cas de test dans `core/tests/fixtures/`), client
      qBittorrent v4 et v5 avec catégories et étiquettes.
- [x] Worker : routes `/v1/admin/…` (demandes, réglages chiffrés,
      invitations), migration `0005_admin.sql`, secret `CREDENTIALS_KEY`
      posé par `configurer-backend.mjs`.
- [x] Écrans admin dans `android/app/src/admin/` : demandes, fiche avec
      recherche et envoi à qBittorrent, refus avec motif, réouverture, suivi
      des téléchargements, réglages des serveurs, invitations.
- [ ] Relancer `configurer-backend.mjs` pour poser `CREDENTIALS_KEY`, puis
      déployer le Worker (migration 0005).
- [ ] CI verte, puis essai de bout en bout sur l'APK admin : saisir Prowlarr
      et qBittorrent dans Serveurs, traiter une demande jusqu'à qBittorrent.
- [ ] Ajuster les poids du tri après les premiers vrais essais
      (`core/src/admin/scoring.rs`).
- [x] Vérification des développeurs Android (point n°4) : voir
      `docs/DECISIONS.md`, « Décidé au jalon 5 ».

## Claude et recherche automatique (v0.12.0)

Écrit. Worker et cœur testés en local (réponses simulées, aucun vrai appel à
Anthropic, aux sources ni à Plex) ; l'APK admin ne se compile que sur la CI.

- [x] Recommandation par Claude après une recherche, release conseillée en tête.
- [x] Recherche automatique toutes les 6 h, « À traiter » seulement quand une
      release convient, alerte après 3 semaines.
- [x] Connexion directe à Plex, « disponible » automatique.
- [x] Corrections de l'audit du cœur du 2026-11-28 (v0.13.1) : Plex, pannes
      de Claude, espacement des recherches, saisons, délai, catégories, file
      de la watchlist. Migration `0008_recherche_fiable.sql`.
- [ ] Fusion sur `main` : la CI applique `0007_recherche_auto.sql` et déploie
      le Worker, avec son déclencheur horaire.
- [ ] Saisir la clé d'API Anthropic, les règles et la connexion Plex dans
      Serveurs (APK admin), puis vérifier « Dernier passage » le lendemain.

## Jalon 6 : notifications « Disponible sur Plex »

Écrit (v0.6.0). Worker et cœur testés en local (réponses simulées) ; Android et
iPhone ne se compilent que sur la CI. Rien n'a encore été reçu sur un téléphone.

- [x] Envoi par APNs (jeton ES256) et FCM HTTP v1 (compte de service), textes
      traduits par les apps (`loc-key`, `body_loc_key`).
- [x] Enregistrement des appareils (`PUT /v1/devices`), rattachés à leur
      session ; jetons périmés oubliés.
- [x] Webhooks Plex (`library.new`) et Tautulli, URL secrète régénérable
      (section Plex de l'onglet Serveurs de l'APK admin), dédoublonnage.
- [x] Mise à jour de `library`, passage des demandes en `disponible`, push vers
      les personnes qui attendent (filtrées par saisons voulues).
- [ ] Secret GitHub `GOOGLE_SERVICES_JSON` (base64 de `google-services.json`) :
      sans lui, les APK se compilent sans notifications.
- [ ] Clé APNs sur le Worker : relancer `configurer-backend.mjs` (étape 7/7).
- [ ] Capacité « Notifications push » ajoutée par la CI à l'identifiant d'app,
      profil régénéré (premier envoi TestFlight).
- [ ] Coller les URL dans Plex (Réglages, Webhooks) et dans Tautulli (agent
      Webhook, « Recently Added », corps JSON fourni par la carte).
- [ ] Fini quand : le film arrive sur Plex et Camille reçoit la notification
      (le bouton de notification d'essai a été retiré en 0.13.2).
- [ ] Ouvrir la fiche du titre à l'appui sur la notification (les données
      `media_type` et `tmdb_id` voyagent déjà avec elle).
- [ ] Supprimer les projets Google Cloud vides `heywatchlist` et
      `heywatchlist-push` créés lors des essais.

## Jalon 7 : préparation des stores

Choix du 2026-11-27 : App Store non répertorié et test fermé Google Play.
Étapes du propriétaire : `docs/PUBLICATION.md`.

- [x] Politique de confidentialité et page de suppression du compte (Worker),
      lien dans les Réglages, mention TMDB (v0.7.0).
- [x] Envoi automatique de l'AAB sur le test fermé Google Play (tag `v*`).
- [x] Textes des fiches, réponses « App Privacy » et « Data safety », notes de
      revue : `docs/PUBLICATION.md`, Firebase Crashlytics (Android) déclaré.
- [ ] `PRIVACY_CONTACT` sur le Worker (hey-kit), puis relire les deux pages.
- [x] Clés Sign in with Apple et APNs (hey-kit, 2026-12-01).
- [ ] Essai complet sur TestFlight interne (un proche testeur interne).
- [x] Captures iPhone, fiche App Store, envoi en revue de la 0.17.7
      (2026-12-01, publication manuelle, tentative en public).
- [ ] Réponse d'Apple ; si refus pour public restreint, demande de
      distribution non répertoriée ; puis publication et lien.
- [x] Compte Google Play, fiche tout public, déclarations, premier AAB à la
      main (1700), test fermé « Alpha » publié le 2026-11-30, testeurs par
      groupe Google ; empreinte de la clé de signature Google (`F3:30:…:B3`)
      déclarée (OAuth et Firebase), connexion Google vérifiée sur la version
      Play.
- [x] Compte de service Google Play (`PLAY_SERVICE_ACCOUNT_JSON`, hey-kit) ;
      premier envoi automatique (1703) réussi le 2026-11-30.
- [x] Démonstration pour la revue : code dans l'app (`DEMO_CODE`, v0.17.0) au
      lieu d'un compte Google (`docs/PUBLICATION.md`, « Notes de revue »).

## Points à trancher (par défaut, à confirmer)

1. [x] Connexion Google sur iPhone et Apple sur Android (jalon 2 : Apple sur
       iPhone, Google partout).
2. [ ] Comment savoir ce qui est « Sur Plex » pour les invités (table
       `library` et synchronisation nocturne proposées).
3. [ ] Dépôt privé ou public (minutes macOS de GitHub Actions).
4. [x] APK admin et vérification des développeurs Android (jalon 5 : rien à
       faire pour un APK installé par ADB ; compte gratuit si besoin).
5. [x] Backend en TypeScript.

## Risques à surveiller

- Pas de Mac : pas d'aperçus SwiftUI ni de simulateur en direct. Si les allers
  et retours TestFlight deviennent pénibles, louer un Mac dans le cloud
  quelques heures.
- Revue Apple : textes neutres et démo propre, même sans espace admin.
