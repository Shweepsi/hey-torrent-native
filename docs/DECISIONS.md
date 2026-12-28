# Décisions

Décisions prises par le propriétaire le **2026-11-25**, sauf mention contraire.
Le détail et les justifications sont dans `context_hey-torrent.md` (§9 surtout).
Un agent ne code pas une option « ouverte » ou « par défaut » sans que le
propriétaire l'ait choisie ; il peut préparer le code pour que le choix reste
facile.

## Produit

- **Nom public : HeyWatchlist.** Le dépôt garde le nom `hey-torrent-native`.
  Aucun « Torrent » ni marque tierce dans le nom, l'icône ou le sous-titre.
- **Un Overseerr natif, centré sur la découverte TMDB.** Les invités
  parcourent TMDB et ajoutent à leur watchlist ; chaque ajout est une demande
  que l'administrateur traite. Pas de Sonarr ni Radarr : le cœur fait lui-même
  la recherche Torznab, le scoring et l'envoi à qBittorrent (à partir du
  jalon 5, administrateur seulement).
- **Priorités, dans l'ordre** : découverte, puis watchlist, puis espace admin.
  Trois onglets : **Découvrir · Watchlist · Réglages**.
- **Langue : français uniquement**, textes dans les fichiers de ressources
  (`strings.xml`, `Localizable.xcstrings`).
- **Hors périmètre** : widgets, Live Activities, Dynamic Island, montre,
  tablette optimisée, Android TV.

## Architecture

- **Cœur Rust partagé** (`core/`) : toute la logique. Interfaces natives
  **SwiftUI** et **Jetpack Compose** : elles n'affichent que.
- **Pont : Mozilla UniFFI en macros** (`#[uniffi::export]`), pas de fichier
  UDL. Les liaisons générées ne sont jamais versionnées.
- **Le cœur ne produit aucun texte affiché** : il renvoie des types d'erreur
  que chaque interface traduit en français.
- **Le cœur est tolérant** : une entrée illisible est ignorée, jamais fatale
  pour toute une liste. Pas de `unwrap`, `expect` ni `panic` (clippy l'impose),
  et jamais `panic = "abort"` en release : UniFFI s'appuie sur le déroulement
  de la pile pour attraper les paniques.
- **Backend sur Cloudflare** (Workers + D1), pas Supabase. Le cœur ne parle
  qu'à l'API du Worker, jamais à D1. Le Worker se déploie sous le nom
  `heywatchlist-api` (un autre nom perdrait son secret FCM).
- **Version unique** : `[workspace.package] version` du `Cargo.toml` racine ;
  Android (`versionName`) et iOS (`MARKETING_VERSION`) la lisent, personne ne
  la duplique. Toute PR qui change l'app la monte et ajoute son entrée en tête
  de `CHANGELOG.md`.

## Compte, synchronisation, identifiants

- **Connexion Apple et Google, accès validé par l'administrateur**
  (2026-11-27, choix du propriétaire : plus de code d'invitation). L'app est
  distribuée par un lien App Store non répertorié et un test fermé Play : le
  lien sert d'invitation. Comme un lien peut circuler, tout nouveau compte est
  créé « en attente » et ne voit qu'un écran d'attente ; l'administrateur
  l'accepte ou le refuse d'un geste dans l'onglet Accès de l'APK admin, et la
  personne est prévenue par une notification. Le serveur refuse tout le reste
  (catalogue, watchlist) à un compte en attente ou refusé. Une
  adresse peut être acceptée d'avance (proche prévenu, compte de démonstration
  pour la vérification d'Apple). Pas de mot de passe HeyWatchlist, pas de
  Cloudflare Access. Le Worker vérifie le jeton d'identité puis émet son
  propre jeton court et un jeton de rafraîchissement révocable. Le premier
  administrateur saisit le code d'amorçage sur l'écran d'attente de l'APK
  admin. Suppression du compte depuis l'app, y compris en attente.
- **Watchlist et demandes synchronisées, la dernière modification gagne**
  (champ par champ, horodatage posé par le Worker, suppression logique). D1 est
  la source de vérité ; SQLite sur le téléphone sert de cache hors ligne avec
  file d'attente des modifications.
- **Identifiants des serveurs : administrateur seulement, chiffrés sur
  Cloudflare** (AES-256-GCM, clé en secret Workers), avec copie locale dans le
  Keychain ou le Keystore. Un utilisateur n'en reçoit jamais aucun. La clé TMDB
  est celle de l'app, en secret Workers, relayée par le Worker.
- **Secrets sur le téléphone** : Keychain (iOS), Keystore via DataStore chiffré
  (Android). Le cœur ne persiste jamais un secret en clair.

## Notifications

- **Un seul push en v1 : « Disponible sur Plex »**, envoyé à chaque personne
  rattachée à la demande. Pas de push « téléchargement terminé ».
- **Source principale : webhook Plex** (`library.new`) ; **source de secours :
  webhook Tautulli**. Le Worker dédoublonne (une seule push par média).
- Chemin : Plex, puis Worker Cloudflare, puis APNs (iPhone) ou FCM (Android).
  Firebase (projet `heywatchlist-60448`) ne sert qu'à FCM : le compte de
  service est déjà rangé dans le secret `FCM_SERVICE_ACCOUNT` du Worker
  `heywatchlist-api` ; l'envoi des push se code au jalon 6.

## Deux apps, voie honnête vers les stores

- **HeyWatchlist** (App Store, Play Store) : utilisateurs seulement.
  **HeyWatchlist Admin** : APK Android privé, jamais publié. Un seul projet
  Android, deux variantes Gradle (`public`, `admin`).
- **Le code d'administration n'existe que dans l'édition admin** : sous
  `android/app/src/admin/` côté Android, derrière la fonctionnalité Cargo
  `admin` (désactivée par défaut) côté cœur. L'app publique n'en contient aucun
  symbole. Pas d'édition admin sur iOS.
- **Identifiants d'app (définitifs après publication)** :
  `io.github.shweepsi.heywatchlist` pour l'app publique Android et le bundle
  iOS, `io.github.shweepsi.heywatchlist.admin` pour l'édition admin
  (`applicationIdSuffix ".admin"`). Les deux apps Android sont déclarées dans
  le projet Firebase du propriétaire.
- **Aucun tracker nommé, intégré ou préconfiguré** : ni dans le code, ni dans
  les textes, ni dans la fiche store, les captures ou la démo.
  L'administrateur ajoute ses propres sources Torznab. Aucun scraping HTML.
- **Aucune fonction cachée** pendant la revue ; serveur de démonstration avec
  du contenu libre uniquement ; politique de confidentialité publiée.
- **Plans B** : TestFlight ou boutique alternative de l'Union européenne
  (iPhone) ; APK signé distribué directement (Android).

## Plateformes et compilation

- **iOS 26 minimum** (Liquid Glass natif partout, sans repli) ; **Android 10
  (API 29) minimum** (décidé le 2026-12-27, Android 12 avant ; flou natif à
  partir d'Android 12, verre translucide sans flou avant), cible la dernière API.
- Architectures : `aarch64-apple-ios`, `aarch64-apple-ios-sim`,
  `aarch64-linux-android`, `x86_64-linux-android`.
- **Pas de Mac : GitHub Actions compile l'app iPhone** et l'envoie à
  TestFlight. Le projet Xcode est **généré par XcodeGen** (`ios/project.yml`),
  jamais versionné. Un essai sur iPhone passe par la CI et TestFlight.
- **Dépôt privé** : le job iOS (minutes macOS, facturées dix fois) ne se lance
  que si `core/`, `ios/`, `scripts/` ou les fichiers Cargo changent.
- **Tests** : les tests n'appellent jamais les vrais services (TMDB, Plex,
  qBittorrent, sources Torznab) ; réponses simulées avec `wiremock`.

## Apparence

- **Verre dépoli moderne**, thème sur mesure, **pas de Material 3** (voir
  `docs/DESIGN.md`). iPhone : Liquid Glass natif. Android : `HeyTheme` sur
  Compose Foundation, flou par Haze.

## Décidé au jalon 2 (2026-11-25)

- **Connexion : Apple sur iPhone, Google sur Android et sur iPhone.** Pas
  d'Apple sur Android. Une même adresse e-mail **vérifiée** par Apple ou Google
  retrouve le même compte.
- **Backend en TypeScript** (Worker) ; le Rust reste dans le cœur.
- Google sur iPhone passe par la page web de Google (OAuth avec PKCE, conduit
  par le cœur), sans SDK Google dans l'app. Sur Android, le Credential Manager
  du système.
- L'adresse du Worker n'est pas dans le dépôt : variable GitHub
  `HEYWATCHLIST_API_URL`, inscrite dans les apps à la compilation. Les
  identifiants des clients Google viennent du Worker (`GET /v1/config`).
- Les tables D1 arrivent avec leur jalon : le jalon 2 ne crée que celles des
  comptes.

## Décidé au jalon 3 (2026-11-26)

- **Images : chargeurs natifs.** Le cœur fabrique les URL du CDN d'images de
  TMDB (`image.tmdb.org`, tailles fixées par le cœur) ; `AsyncImage` (iPhone) et
  Coil (Android) les téléchargent. C'est la seule exception à « pas de réseau en
  Swift ou Kotlin » : des images publiques, sans clé ni jeton. Tout le reste
  passe par le cœur et le Worker.
- **Cache du Worker : D1, pas la Cache API**, qui n'a aucun effet sur
  `workers.dev`. Table `tmdb_cache`, durées de vie par type de requête ; la
  recherche n'est jamais gardée.
- **Relais sur liste blanche** (chemins, paramètres, bornes) : jamais un
  proxy TMDB ouvert, la clé de l'app ne doit pas pouvoir être détournée. Langue
  `fr-FR` et région `FR` imposées par le Worker.
- **Hors ligne : SQLite dans le cœur** (`rusqlite`, SQLite embarqué). Une
  entrée de moins de 5 minutes est servie sans réseau ; au-delà, le réseau, et
  si l'échec est réseau, service indisponible ou erreur du serveur, l'entrée
  périmée est servie avec `stale = true` (bandeau discret). Élagage à 30 jours
  et 400 entrées.
- **Découvrir s'affiche d'abord depuis l'appareil** (v0.18.0, demandé par le
  propriétaire après l'audit de performance du 1er décembre 2026) : à
  l'ouverture, les rangées, les genres et « Arrivé récemment » sont rendus
  tels que gardés, quel que soit leur âge (`Catalog::cached_shelf` et
  voisines, sans réseau), puis la lecture normale les remplace. « Pour toi »
  reste hors de l'appareil. Le cœur demande des réponses compressées et parle
  HTTP/2 (options `gzip`, `brotli`, `http2` de `reqwest`).
- **Genres de séries** : l'interface passe toujours un identifiant de genre
  de film ; le cœur le traduit en genre de série par une table fixe (Action et
  Aventure vers « Action & Adventure », etc.) et renvoie une page vide quand
  il n'y a pas d'équivalent (Horreur, Romance…). Aucune règle de genre dans
  Swift ou Kotlin.
- **Pas de « Où regarder »** (0.13.2, choix de Loïc) : la fiche ne propose
  plus les plateformes de streaming ; le Worker ne les demande plus à TMDB.
  Le logo TMDB et sa phrase d'attribution restent pour « À propos » (jalon 7).
- **Saisons** : la saison 0 de TMDB (épisodes spéciaux) n'est pas proposée
  dans le choix des saisons (0.13.2, choix de Loïc) ; le cœur l'écarte.
- **Confidentialité iOS** : SQLite embarqué appelle `fstat` et `fstatfs` ;
  `PrivacyInfo.xcprivacy` déclare `FileTimestamp` (`C617.1`) et `DiskSpace`.
  **La raison `E174.1` de `DiskSpace` est provisoire** : à confirmer au premier
  envoi TestFlight (courriel ITMS-91053 éventuel).
- Pas de badge « Sur Plex » au jalon 3 : il dépend de la table `library` et du
  point à trancher n°2 ci-dessous, donc il n'est pas codé.

## Décidé au jalon 4 (2026-11-26)

- **Séries** (choix du propriétaire, ancien point n°6) : on demande la série
  entière ou des saisons au choix. Une liste de saisons vide est refusée ;
  `null` veut dire « série entière ». Le choix se modifie depuis la fiche.
  (Remplacé le 2026-12-15 : plus de « série entière », voir plus bas.)
- **Une demande par titre** (`requests`, unique sur type et identifiant TMDB).
  Ses demandeurs sont les lignes vivantes de `watchlist_items` : pas de table
  de rattachement séparée. Retirer un titre est une suppression logique
  (`deleted_at`) ; une demande `requested` ou `refused` que plus personne ne
  suit est supprimée, une demande `in_progress` ou `available` reste.
- **Le Worker lit le titre, l'affiche et l'année chez TMDB** (même cache que le
  relais) : le téléphone n'envoie que le type, l'identifiant et les saisons,
  qui sont vérifiées face à la liste de TMDB.
- **Hors ligne** : le cœur garde une copie de la liste et une file d'au plus un
  changement par titre (le dernier geste l'emporte), envoyée dans l'ordre au
  retour du réseau. La dernière écriture reçue par le Worker gagne. Un
  changement refusé par le serveur (titre introuvable, saisons invalides) est
  abandonné ; une panne réseau le garde. Changement de compte : la copie
  locale est effacée.
- **« Déjà disponible » n'est pas codé** : il dépend de la table `library`
  (point n°2), créée au jalon 6.
- Les invités ne voient jamais de torrent ni de source : seuls l'état et le
  motif de refus remontent.

## Décidé au jalon 5 (2026-11-26)

- **Espace admin = activité à part** (`AdminActivity`) de l'édition admin,
  ouverte depuis Réglages. Le Worker revérifie le rôle à chaque appel.
- **Réglages des serveurs** (sources Torznab, qBittorrent, catégories, termes
  exclus) : texte opaque produit par le cœur, chiffré en AES-256-GCM par le
  Worker (`CREDENTIALS_KEY`, jamais remplacée) dans `credentials`, et gardé
  chiffré par le Keystore sur le téléphone pour travailler hors ligne.
  Adresses en HTTPS uniquement, 20 sources au plus. Aucune source n'est
  préconfigurée.
- **qBittorrent** : connexion par identifiant et mot de passe (cookie) ou par
  jeton (`Authorization: Bearer`). Version lue au premier appel : routes
  `stop`/`start` en v5, `pause`/`resume` en v4. Chaque torrent porte les
  étiquettes `heywatchlist` et `hw-<demande>` ; la catégorie (`films` ou
  `series` par défaut) est créée si elle manque.
- **Tri des releases** : port des règles de l'ancien dépôt pour la pertinence
  (titre, année, saison ; seuil 20), puis qualité : langue d'abord (VFF et
  MULTi VFF 40, VF 35, MULTi 32, VFQ 15, VOSTFR −25, inconnue −40), définition
  (2160p 30, 1080p 28, 720p 15), source (Remux 12, BluRay et WEB-DL 10…),
  codec (x265 et AV1 8, x264 5), HDR +3, seeders (−80 sans seeder, sinon
  jusqu'à +20). Les CAM, livres, albums et épisodes isolés sont écartés. Poids
  à ajuster après les premiers essais.
- **Envoi** : le torrent part d'abord dans qBittorrent, puis la demande passe
  « en cours ». Si ce second appel échoue, l'app le dit et propose de
  réessayer l'enregistrement seul, sans renvoyer le torrent.
- **Vérification des développeurs Android** (ancien point n°4) : Google
  l'a annoncée à partir du 30 septembre 2026 dans quelques pays (pas la France), puis partout à
  partir de 2027. L'installation par ADB reste possible pour un APK non
  vérifié, et un compte gratuit « distribution limitée » (20 appareils, sans
  pièce d'identité) suffira pour l'APK admin si l'installation directe est un
  jour bloquée en France.

## Retenu au jalon 6 (2026-11-26, à confirmer par le propriétaire)

- **Une push par arrivée** : film, série, saison ou épisode. Les épisodes d'une
  même saison arrivés à moins de **6 heures** d'écart ne font qu'une push (une
  saison entière téléchargée d'un coup ne sonne pas dix fois).
- Pour une série, seules les personnes qui attendent **cette saison** (ou la
  série entière) sont prévenues ; la demande passe en `disponible` dès le
  premier épisode arrivé.
- **iPhone par APNs directement** (pas de SDK Firebase dans l'app iOS) ;
  **Android par FCM**, Firebase initialisé par l'app avec les valeurs de
  `google-services.json` lues à la compilation, sans le plugin Google Services.
- **Le texte vient des apps** : le serveur envoie le titre du média et une clé
  de traduction (`push_available_movie`…), traduite par `strings.xml` et
  `Localizable.xcstrings`.
- Le jeton secret est dans le chemin de l'URL (Plex ne sait pas envoyer
  d'en-tête) ; il est régénérable depuis l'APK admin.
- Un épisode Plex ne porte que les identifiants de **l'épisode** : le Worker
  retrouve la série par TMDB (`/find`, identifiant TVDB ou IMDb).

## Choisi le 2026-11-27 : rapports de plantage

- **Firebase Crashlytics** dans les deux APK Android (demande du
  propriétaire) : les plantages remontent seuls dans la console Firebase
  (projet de `google-services.json`), piles lisibles grâce à la table R8
  envoyée par la CI. Pas sur iOS pour l'instant (pas de SDK Firebase).
- Le plugin Crashlytics exige le plugin Google Services pour envoyer la table
  R8 : il est désormais appliqué quand les réglages Firebase existent (le
  secret de la CI est écrit en `app/google-services.json`, ignoré par git).
  Cela remplace « sans le plugin Google Services » du jalon 6 ; l'app garde
  son initialisation manuelle, sans effet quand Firebase s'est déjà initialisé.
- En secours, l'app garde le rapport du dernier plantage et l'affiche au
  lancement suivant, à copier (rien n'est envoyé par ce rapport-là).
- À déclarer dans la politique de confidentialité et « Data safety »
  (diagnostics : plantages, modèle d'appareil, version).

## Décidé le 2026-11-27 : distribution privée

- **iPhone : App Store, distribution non répertoriée** ; **Android : Google
  Play, test fermé** sur invitation, sans passage en production. Choix du
  propriétaire. TestFlight interne sert seulement à vérifier un build.
  Détail et étapes : `docs/PUBLICATION.md`.
- L'APK admin n'est jamais envoyé sur Google Play.
- Envoi automatique sur la piste « Test fermé » (`alpha`) par la CI, sur un
  tag `v*` ou à la demande, avec un script Node sans dépendance (API Google
  Play Developer v3) plutôt que fastlane : pas de Ruby sur la machine Linux.
- Politique de confidentialité et page de suppression du compte servies par le
  Worker (`/confidentialite`, `/suppression-du-compte`) : pas d'hébergement à
  part. Lien dans les Réglages et mention TMDB sur les deux plateformes.
- **Décidé par le propriétaire le 2026-11-27** : pour la revue, pas de serveur de démonstration
  (§9.4) ; le relecteur reçoit un compte Google de démonstration accepté
  d'avance (accès validé par l'administrateur, PR #16). L'app publique n'a
  aucun écran qui touche aux serveurs de l'administrateur : un serveur de démo
  ne montrerait rien de plus.
- **Décidé par le propriétaire le 2026-11-30** : le compte Google de
  démonstration est remplacé par un **code de démonstration** saisi dans l'app
  (lien « J'ai un code de démonstration » sur l'accueil, secret `DEMO_CODE`
  créé par hey-kit, compte `demo` accepté d'emblée). Google demandait de
  vérifier l'identité du compte sur l'appareil inconnu du relecteur, ce qui
  pouvait bloquer la revue.
- **Décidé par le propriétaire le 2026-11-30** : fiches des stores **tout
  public** : ni Plex, ni administrateur, ni système de demandes, la
  personnalisation par l'IA en premier (textes : `docs/PUBLICATION.md`).
  L'accès sur validation n'est expliqué que dans les notes de revue.
- Le 2026-11-30 : testeurs du test fermé = membres d'un **groupe Google**
  ouvert (chacun le rejoint seul) ; écran de consentement OAuth publié en
  production, pour ne plus ajouter chaque proche en « utilisateur test ».

## Corrigé après la relecture du 2026-11-27 (accord du propriétaire le 2026-11-28)

- **Session** : le jeton de rafraîchissement précédent reste accepté 24 h
  après un renouvellement (`REFRESH_GRACE_SECONDS`), pour qu'une réponse perdue
  ne déconnecte plus. Au-delà, il coupe la session comme avant. Android écrit
  la session avec `commit()`.
- **Séries** : une demande de série ne passe « disponible » que quand chaque
  saison voulue est sur Plex en entier (épisodes déjà diffusés d'après TMDB ;
  « toute la série » = saisons commencées, sans les spéciaux ; plus de « toute
  la série » depuis le 2026-12-15). Ajouter une
  saison absente à une série disponible la remet « demandée ». L'administrateur
  a un bouton « Déjà sur Plex » pour ce que les webhooks n'ont pas vu.
- **APK admin** : plus jamais en artefact public ; envoyé par Firebase App
  Distribution (`docs/CI.md`, « APK admin privé »).
- **Journaux Cloudflare** : pas de journal d'appel par requête (l'URL des
  webhooks contient leur jeton).

## Décidé le 2026-11-28 : Claude et recherche automatique

- **Claude conseille, l'administrateur décide** : après une recherche, Claude
  (`claude-opus-5-5`, choisi par le propriétaire) désigne la release qui
  respecte le mieux ses règles, avec une phrase de raison. Rien ne part vers
  qBittorrent sans un appui de l'administrateur (remplacé le 2026-12-16 :
  envoi automatique, voir plus bas). Un seul appel par recherche,
  40 releases au plus, sans lien ni clé de source (noms, tailles, sources).
- **Clé et règles** : la clé d'API Anthropic du propriétaire et ses règles
  (une phrase libre) se saisissent dans Serveurs et sont chiffrées avec les
  autres réglages (`CREDENTIALS_KEY`), jamais dans le chat ni le dépôt.
- **Recherche automatique** : le Worker (déclencheur horaire) cherche chaque
  demande en attente toutes les 6 h, 8 par passage ; les films pas
  encore sortis attendent. Sans résultat, les essais s'espacent pour ménager
  les sources (24 h après 4 essais, 3 jours après 8). Elle ne tourne qu'avec
  une clé et une source active. Une demande n'est « À traiter » qu'une fois
  qu'une release convient, ou quand sa recherche n'a pas pu se faire (Claude
  en échec, toutes les sources en échec depuis Cloudflare, clé refusée) :
  une panne ne cache jamais une demande. Les invités voient toujours
  « Demandé ». Pas de push quand une release est
  trouvée ; une push à l'administrateur après 3 semaines sans rien.
- **Sources** : le Worker lit lui-même les sources Torznab (noms et tailles
  seulement, pas les liens). Une source qui refuse les adresses de Cloudflare
  est signalée dans Serveurs et reste cherchable depuis le téléphone.
- **Plex** : en plus des webhooks, une connexion directe facultative
  (adresse HTTPS joignable depuis Internet + jeton) ; le Worker lit la
  bibliothèque toutes les 6 h et passe « disponible » ce qui y est déjà, même
  arrivé avant d'être demandé. Une demande remise en attente à la main n'est
  pas repassée « disponible » par cette lecture.

## Décidé le 2026-11-28 : Découvrir selon la langue d'origine

- TMDB n'a pas de popularité par pays : les tendances et listes sont
  mondiales. Pour ne pas proposer ce que les sources n'ont presque jamais en
  français, Découvrir (rangées, grandes images, genres) et les titres
  similaires d'une fiche ne gardent que les titres en **langue d'origine
  européenne** (anglais compris) et l'**animation japonaise** (animés). Le
  reste de l'Asie en sort. La **recherche reste complète**, et une fiche
  s'ouvre quelle que soit sa langue. Tri fait par le cœur
  (`core/src/tmdb.rs`, `Origin`).

## Décidé le 2026-11-29 : découverte personnalisée

Choisi par le propriétaire, en deux PR. La première (v0.14.0) est sans IA :

- **« Sur Plex »** (jamais « Sur le Plex ») : badge sur les affiches, lu dans
  la table `library` (`GET /v1/library`, identifiants seulement ; le cœur
  marque les titres qu'il affiche et garde la liste cinq minutes en mémoire).
  Un **film** déjà sur Plex ne se demande plus : « Disponible sur Plex »
  remplace le bouton. Une **série** garde son bouton (elle est sur Plex dès
  son premier épisode).
- `library` suit Plex : la lecture complète (toutes les 6 h) note la date
  d'ajout (`added_at`, le `addedAt` de Plex) et supprime les titres qu'elle n'a
  pas revus. Elle ne supprime rien si elle n'a rien lu ou moins de la moitié
  de ce qui était connu (bibliothèque momentanément injoignable). Limite
  connue : un titre connu seulement par le webhook, sans identifiant TMDB dans
  Plex, est oublié à la lecture suivante.
- **« Pour toi »** : recommandations TMDB des cinq derniers ajouts de la
  watchlist, classées par le Worker (un titre recommandé par plusieurs ajouts
  passe devant), sans les titres déjà dans la watchlist, sans affiche ou à
  moins de 50 votes. Rangée masquée quand elle est vide ou en échec.
- **« Arrivé récemment sur Plex »** : les 20 derniers `added_at`, même liste
  pour tous, gardée une heure.
- **Titres similaires** : recommandations TMDB d'abord, « similar » seulement
  pour compléter sous 10 titres ; 20 au plus, ceux sur Plex en premier.
  **« De la même saga »** pour un film d'une collection TMDB.
- **Pas de rangée « cercle »** (ce que les autres invités attendent) : écartée.
- Reportés : recherche en langage naturel, mode « Ce soir ».

La seconde (v0.15.0) ajoute l'historique Plex et Claude :

- **Lien invité ↔ compte Plex** : fait par le propriétaire dans l'APK admin
  (Accès), en choisissant dans la liste des comptes du serveur Plex. Aucun
  identifiant Plex demandé aux invités, aucun rapprochement par e-mail. Un
  même compte Plex peut servir à plusieurs invités (choix du propriétaire,
  2026-12-23) : Plex ne dit pas qui regarde, donc chacun reçoit tout
  l'historique de ce compte, « Vu » importés compris.
- **Historique** : lu par le Worker avec le jeton Plex du propriétaire, après
  chaque lecture complète réussie de la bibliothèque (toutes les 6 h), à partir
  de la dernière date connue, page par page (5 000 lectures au plus par
  passage). Seuls les titres présents dans `library` sont
  retenus (`rating_key` → identifiant TMDB) ; un épisode compte pour sa série.
  Il sert **sans IA à tout invité relié** : les titres vus sortent de « Pour
  toi », et les cinq derniers vus servent de point de départ avec la watchlist.
- **Accord** : demandé à chaque invité relié, dans Réglages, seulement pour
  l'envoi à Claude (exigé par Apple, gardé sur Android). Le retirer efface les
  choix gardés.
- **« Choisi pour toi »** : avec l'accord, Claude Opus 5.5 choisit et classe
  15 titres au plus parmi 80 candidats (recommandations TMDB des 10 derniers
  titres vus et des 5 derniers ajouts de la watchlist), une fois par jour,
  deux invités au plus par passage horaire. Il reçoit les titres vus, la
  watchlist et les candidats, sans nom, e-mail ni identifiant. Affiches seules,
  aucune phrase. Sans accord, sans lien, sans clé Anthropic ou si Claude
  échoue (nouvel essai 6 h plus tard) : recommandations TMDB. Claude ne passe
  pas tant que l'historique de l'invité n'a pas été lu une première fois.
- « Pour toi » (et « Choisi pour toi ») est propre au compte : le cœur garde
  la dernière lue sur l'appareil sous une clé qui porte l'identifiant du
  compte (jamais lue par un autre compte, ni sans compte connecté). Elle est
  toujours relue sur le réseau (accord, watchlist et choix du jour changent).
- Découvrir (toutes les rangées, genres compris) : ce que l'appareil a gardé
  s'affiche à l'ouverture et **reste à l'écran** ; la lecture du serveur ne
  fait que mettre la copie à jour pour la prochaine ouverture, pour que rien
  ne change sous les yeux (demande du propriétaire, 2026-12-01). Une rangée
  sans copie affiche sa lecture ; tirer pour rafraîchir affiche la lecture.
- **Non vérifié sur un vrai serveur** : la liste des comptes (`/accounts`) et
  l'historique (`/status/sessions/history/all`) de Plex ne sont pas documentés
  officiellement ; les noms de champs viennent d'usages connus et le décodage
  est tolérant. À confirmer sur le serveur du propriétaire. L'historique de
  Plex contient aussi les lectures commencées : « vu » veut dire « vu ou
  commencé ».
- Limite connue : l'accord se donne dans Réglages ; rien ne le signale sur
  Découvrir (design validé inchangé).

## Décidé le 2026-12-01 : statistiques et surveillance

Plan : <https://claude.ai/artifact/PRGE1a5DBk62bPtEVeHdWt>. Le propriétaire a
suivi les six recommandations, coût de Claude **sans seuil d'alerte**.

- Onglet **Stats** de l'espace admin (APK admin seulement) : état des
  services, demandes sur 30 jours ou depuis le début (ajoutées, arrivées sur
  Plex, délai médian, films/séries, refusées), titres les plus suivis, file
  d'attente, cercle (actifs sur 7 et 30 jours, Android/iPhone) et coût estimé
  de Claude du mois. Calculé à la demande (`GET /v1/admin/stats`) depuis ce
  que le Worker garde déjà ; seuls ajouts : la date d'arrivée sur Plex d'une
  demande, des états de services et des compteurs de jetons. Aucune nouvelle
  donnée personnelle : politique de confidentialité et fiches des stores
  inchangées.
- Services suivis par la tâche horaire : Plex, sources, Claude et la tâche
  elle-même ; qBittorrent est testé depuis le téléphone à l'ouverture de
  l'onglet (le Worker ne le joint pas). Une panne de plus de 2 h (tout de
  suite pour une clé Claude refusée) envoie **une** notification à
  l'administrateur, puis plus rien jusqu'à la panne suivante. Un état
  « en partie » (une source sur plusieurs, Claude indisponible une fois) ne
  prévient pas.
- Coût de Claude : jetons de chaque réponse, au tarif public du modèle qui a
  répondu (`backend/src/aiusage.ts`, à tenir à jour), par mois UTC et par
  usage. Une estimation : le montant exact reste celui de la console Anthropic.
- Non retenu : statistiques pour les invités (plus tard peut-être), mesure de
  l'usage dans l'app (Firebase Analytics : déclarations des stores, « aucun
  pistage »). Crashlytics sur iPhone : après la décision d'Apple sur la version
  en revue.
## Décidé le 2026-12-01 : app ouverte à tous

Plan « HeyWatchlist ouverte à tous », réponses du propriétaire :

- Tout nouveau compte est **actif tout de suite** (compte libre) : Découvrir,
  « Choisi pour toi » (tiré de la watchlist), recherche avec l'IA, watchlist
  personnelle. Rien de Plex : ni demandes, ni « Sur Plex », ni notifications.
- L'administrateur **associe** un compte (onglet Accès de l'APK admin) :
  mode Plex (`users.plex_mode`), comme le cercle avant. À l'association, toute
  la watchlist devient des demandes ; à la dissociation, elle redevient
  personnelle (demandes des autres intactes) et le lien Plex est retiré.
- L'IA pour tous, **sans plafond** de dépense.
- Garde-fou : le bouton **Bloquer**. Pas de limite d'inscriptions : aucune
  adresse IP n'est récoltée, même en condensé (choix du propriétaire).
  « Vider les demandes » n'efface pas les watchlists personnelles.
- La migration `0013` associe tous les comptes actifs et active les comptes en
  attente ; l'état « en attente » ne sert plus.
- Le code de démonstration reste (la connexion reste obligatoire) ; le compte
  Démo est associé, pour que les relecteurs voient tout.
- Google Play : compte d'organisation, la production est possible sans test
  fermé préalable.

## Décidé le 2026-12-02 : expérience tout public

Audit des comptes libres après la 0.22.0, réponses du propriétaire :

- Un compte libre ne voit **jamais rien de Plex** : ni « Sur Plex », ni
  « Arrivé récemment », ni état « Demandé », et rien ne remonte à
  l'administrateur. Le cœur garde la bibliothèque Plex par compte, plus par
  appareil ; les écrans sont recréés quand on change de compte ou de mode.
- **« Où regarder »** sur la fiche, pour les comptes libres seulement : trois
  rangées « Avec un abonnement », « Gratuit » (gratuit et avec publicité),
  « Location ou achat », France seulement, mention de JustWatch. Logos non
  cliquables. Aucune offre : « Pas disponible en streaming en France pour le
  moment. »
- Découvrir, watchlist vide : une carte explique comment avoir des
  suggestions ; l'accord pour l'IA n'est demandé qu'après le premier ajout (ou
  à un compte relié à Plex).
- **Contact** : l'adresse `PRIVACY_CONTACT`, donnée par `/v1/config`, dans les
  Réglages, sur l'écran « Compte suspendu » et dans le rapport de plantage
  (Android).
- **Mise à jour obligatoire** : `/v1/config` donne `min_app_version`
  (`MIN_APP_VERSION` dans `backend/src/index.ts`) ; en dessous, l'app n'affiche
  que l'écran de mise à jour. Les versions d'avant la 0.23.0 ne le lisent pas.
- L'état « en attente » disparaît : un compte est actif ou bloqué (écran
  « Compte suspendu »). Le serveur traite un ancien état inconnu comme bloqué.
- Accès (APK admin) : recherche par nom ou adresse ; Stats : membres associés
  et comptes libres comptés à part.
- **Remise à zéro** de la base avant l'ouverture au public, une seule fois
  (`0014_remise_a_zero.sql`) : « Garder mes réglages » (compte administrateur,
  serveurs, clé Claude, webhook Plex, coût de Claude, adresses associées
  d'avance). Ensuite, aucune migration n'efface plus de données.
- Plus tard (PR suivante) : bouton « Vu » qui nourrit l'IA, notifications des
  comptes libres (titre arrivé en streaming en France, nouvelle saison).
  Idée gardée : « Mes plateformes ».

## Décidé le 2026-12-02 : « Vu » et notifications des comptes libres

- **« Vu »** (comptes libres) : sur la fiche (« Marquer comme vu ») et sur
  chaque ligne à voir de la watchlist. Un titre vu reste dans
  la watchlist, dans une section **« Déjà vus »** (choix du propriétaire),
  après les titres à voir. Il nourrit l'IA comme un historique Plex (« Choisi
  pour toi », « Pour toi ») et n'est plus proposé. (Étendu au mode Plex le
  même jour : voir plus bas.) Une association ne transforme pas les titres vus
  en demandes.
- Versions antérieures de l'app : le serveur ne leur montre pas les titres
  vus, et un ajout qui ne dit rien de « Vu » ne le change pas.
- **Notifications** des comptes libres, d'après les fiches TMDB relues au plus
  toutes les 12 h : « Maintenant en streaming sur … » quand un titre à voir
  arrive en streaming en France (abonnement, gratuit ou avec publicité ; une
  fois par mois au plus), « La saison … est sortie » pour une série suivie,
  vue ou non. Rien au premier passage : l'état est seulement noté. La
  permission est demandée au premier titre ajouté, après l'accord pour l'IA.

## Décidé le 2026-12-02 : « Vu » pour tous, vitesse, notifications

- **« Vu » pour tous les comptes**, mode Plex compris (choix du propriétaire).
  En mode Plex, un titre vu **quitte sa demande** : l'entrée reste (avec sa
  date) sans demande, et la demande disparaît si plus personne ne l'attend
  (une demande déjà lancée reste, comme après un retrait). Retirer le titre
  puis le rajouter refait la demande. L'IA compte les titres vus avec l'historique Plex.
  L'association d'un compte garde ses titres vus à part ; « Vider les
  demandes » ne les efface pas. Cela remplace « Pas de « Vu » en mode Plex » de
  la décision précédente.
- **Un titre vu n'a que « Retirer »** sur sa fiche (propriétaire, le
  2026-12-02) : plus de bouton « Remettre à voir », qui doublait « Retirer ».
  Le remettre à voir, c'est le retirer puis le rajouter.
- **Découvrir ne propose plus les titres vus**, pour tous les comptes : rangées,
  carrousel et genres. La recherche et les fiches les gardent, avec la
  pastille « Vu ». (Le propriétaire l'a demandé pour les comptes libres ;
  appliqué à tous par cohérence, à défaire d'une ligne.)
- **Pastilles** : « Vu » > « Sur Plex » > « Demandé » (« En attente » avant la v0.28.0) > marque-page (compte
  libre seulement). Le marque-page est discret : une petite pastille ronde, pas
  un mot.
- **Vitesse** : ajouter, retirer et marquer « Vu » ne passent plus par le
  réseau avant de répondre. Le cœur écrit dans sa file locale et rend la liste
  aussitôt ; `refresh()` est le seul appel réseau, lancé en arrière-plan par
  l'app (une seule synchronisation à la fois, une de plus si un changement
  arrive pendant l'envoi). Si le serveur refuse un changement, le titre
  disparaît et un message le dit.
- **Notifications** (Réglages) : la carte dit si le téléphone les autorise et
  ouvre les réglages du système quand elles sont refusées. Pas de notification
  d'essai.
- **Marque de l'IA** : le **libellé « IA »** (choix du propriétaire, le
  2026-12-02), en Plus Jakarta Sans ExtraBold, identique sur Android et
  iPhone, sans icône. Il s'éclaircit puis se rallume seulement pendant la
  recherche avec l'IA. Écartés : l'étoile, la bulle de discussion, un cerveau
  dessiné par nous (« peu convaincant ») et le cerveau système (« pas beau »,
  v0.26.0, propriétaire).

## Décidé le 2026-12-02 : import de l'historique Plex en « Vu »

- **Qui** : les comptes en mode Plex dont l'administrateur a relié un compte
  Plex (Accès). Les apps ne changent pas : les titres arrivent comme s'ils
  avaient été marqués « Vu » (pastille, section « Déjà vus », absents de
  Découvrir), à la prochaine lecture de la watchlist.
- **Ce qui compte comme vu** : un **film** présent dans l'historique du compte
  Plex ; une **série** quand la personne a lu **tous ses épisodes présents sur
  Plex** (choix du propriétaire, parmi « dès le premier épisode » et « films
  seulement »). Les épisodes spéciaux (saison 0) ne comptent pas. Une série
  commencée reste comme elle est ; une fois vue en entier, elle le reste même
  si Plex reçoit de nouveaux épisodes.
- **Quand** : le Worker relit l'historique après chaque lecture de la
  bibliothèque (6 h), puis importe au plus 40 titres par heure (les plus
  récents d'abord, pour ne pas surcharger TMDB). Un compte déjà relié est relu
  en entier une fois, pour compter aussi les épisodes. L'historique de Plex est
  lu sur 5 000 lectures au plus.
- **Date** : celle de la dernière lecture sur Plex.
- **Jamais de retour en arrière** : un titre déjà « Vu », ou que la personne a
  retiré de sa watchlist, n'est pas touché ; un titre à voir (ou en demande)
  que la personne a vu sur Plex passe en « Vu » et quitte sa demande, comme
  si elle l'avait marqué elle-même.
- **Changer de compte Plex** (autre compte, pas un simple renommage) retire les
  entrées créées par l'import (elles ne sont plus les siennes) et repart de
  zéro ; retirer le lien Plex ou repasser en compte libre garde les « Vu ».
- **Limite connue** : l'historique de Plex peut compter une lecture commencée
  et abandonnée (selon la version du serveur) ; un film ainsi marqué se corrige
  avec « Retirer ». Les points d'accès Plex de l'historique et des saisons ne
  sont pas encore vérifiés sur le vrai serveur du propriétaire (voir
  `TODO.md`).
- Rien ne part chez Anthropic pour cet import, et il ne dépend pas de l'accord
  pour l'IA (l'historique est déjà lu pour « Pour toi »).
## Décidé le 2026-12-02 : audit de simplicité

Audit à regard neuf (compte libre puis invité Plex), rapport :
https://claude.ai/artifact/SLjrNFdoUinPooTvQgfVsU, maquettes :
https://claude.ai/artifact/5DUVoDn9Nu7bLX9bSEakiR. Choix du propriétaire,
coupe par coupe (v0.28.0) :

- **Mots** : « vous » partout. Rangée personnelle « Pour vous », quel que soit
  celui qui a choisi (l'IA ou TMDB) ; accord et carte des Réglages
  « Suggestions de l'IA ». « Sur Plex » pour tout ce qui y est (encart,
  bouton, état de la demande arrivée). Pastille « Demandé » (au lieu
  d'« En attente ») sur les affiches demandées ou en cours ; « Envoi… » pour
  un changement pas encore parti. « Ajouter » pour tous les comptes, choix des
  saisons compris : la watchlist vide d'un invité dit déjà qu'un ajout est une
  demande. Remplace, pour ces points, les noms des décisions précédentes.
- **Découvrir** : 6 rangées. « Films populaires » et « Séries populaires »
  partent ; « Tendances » reste, avec le carrousel (le propriétaire a gardé la
  rangée).
- **« Vu » sur une demande qui attend** (demandée ou en cours) : bouton caché,
  fiche et watchlist. Il revient quand le titre est arrivé ou refusé.
- **Icônes** : œil = « Vu », marque-page = dans ma watchlist, lecture = « Sur
  Plex ». La coche ne sert plus qu'à confirmer.
- Gardés tels quels (choix du propriétaire) : les questions du premier
  lancement (accord IA, notifications). La fiche sur une seule rangée
  d'actions attend sa réponse.

## Décidé le 2026-12-03 : zone d'actions de la fiche

Maquettes : https://claude.ai/artifact/R8pWxhVf89fCPoufFzqp1h (page « B en
détail »). Choix du propriétaire, proposition B « Deux bascules » :

- **Deux bascules côte à côte**, « Vu » à gauche, « Watchlist » à droite, sur
  iPhone et Android (le design validé change pour cette zone, à sa demande).
  « Watchlist » éteinte = bouton principal ; allumée = teintée de bleu. « Vu »
  allumé = vert. Même zone en compte libre et en mode Plex.
- **État en pastille sous le titre** : « Envoi… », « Demandé », « En cours »,
  « Sur Plex », « Refusé : motif », sinon « Vu le 2 déc. », sinon « Sur Plex »
  pour un titre présent sur Plex.
- **Confirmations seulement quand on perd quelque chose** : éteindre
  « Watchlist » (« Retirer de ma watchlist ? », ou « Retirer votre demande ? »
  en mode Plex) ; allumer « Vu » sur une demande qui attend. Éteindre « Vu »
  remet le titre à voir sans question (« Remettre à voir » revient sous cette
  forme).
- **« Vu » sur une demande qui attend** : visible, avec confirmation, sur la
  fiche et dans la Watchlist. Remplace « bouton caché » du 2026-12-02.
- **Film déjà sur Plex, en mode Plex** : « Watchlist » le garde de côté, sans
  créer de demande (le serveur n'en crée pas). Une série sur Plex se demande
  toujours (nouvelles saisons).
- **Bande-annonce et « Regarder sur Plex »** : sur l'image de la fiche, à
  droite de l'affiche, sur iPhone ; sous les bascules sur Android (le titre est
  déjà posé sur l'image).
- **Recherche avec l'IA sur iPhone** : « Demander à l'IA » est un bouton au-dessus
  des résultats, visible dès qu'une phrase est saisie ; iOS masque la barre de
  navigation pendant la recherche, l'ancien bouton « IA » y était hors d'atteinte.

### Retours du 2026-12-03 (v0.30.1)

- **Une bascule allumée au plus** : « Vu » n'allume pas « Watchlist ». Rien, à
  voir (« Watchlist »), vu (« Vu »). « Watchlist » sur un titre vu le remet à
  voir ; éteindre « Vu » retire le titre (remplace « Vu » éteint = remis à voir).
- **Bande-annonce et « Regarder sur Plex »** : dans « Où regarder », sur les deux
  apps (remplace « sur l'image » sur iPhone et « sous les bascules » sur Android).

## Décidé le 2026-12-15 : saisons sans « Série entière »

- **Plus de « Série entière »** (choix du propriétaire) : le choix des saisons
  n'a plus qu'une case par saison et « Tout cocher » / « Tout décocher » en
  tête. « Ajouter » demande au moins une saison.
- **Jamais de suivi automatique** : seules les saisons cochées comptent. Une
  nouvelle saison s'ajoute avec « Modifier les saisons ». (Déjà avant, une
  série « Sur Plex » ne repassait « Demandé » que lors d'un ajout ou d'un
  changement de saisons.)
- **Saisons annoncées** : proposées et cochées par « Tout cocher ». Une saison
  cochée pas encore sortie garde la demande « Demandé » jusqu'à son arrivée
  sur Plex, même des mois (accepté) ; la recherche automatique continue et
  l'alerte « sans release » peut se déclencher.
- **Le serveur fige** : un ajout de série sans saisons (anciennes versions de
  l'app, fiche sans saisons) prend les saisons de la fiche TMDB, hors 0. Les
  anciennes entrées `seasons = NULL` sont figées de même, une fois, par la
  tâche horaire (40 titres par passage, toutes les entrées d'un titre à la
  fois ; une fiche en échec est retentée). `NULL` ne reste que pour une fiche
  sans aucune saison. La conversion ne relance pas la recherche, mais change
  l'empreinte : un nouvel avis de Claude par série en attente, une fois.

## Décidé le 2026-12-16 : envoi automatique du choix de Claude

- **Le choix de Claude part seul** (demande du propriétaire) : la release
  retenue par la recherche automatique est envoyée par le Worker à
  qBittorrent, puis la demande passe « en cours », comme un envoi depuis le
  téléphone. Le lien n'est gardé qu'en mémoire le temps de l'envoi : ni
  enregistré, ni journalisé, ni montré à Claude.
- **Interrupteur** dans Serveurs > Claude (choix du propriétaire), activé par
  défaut (`auto_send`, absent = activé).
- **Échec** (qBittorrent injoignable, identifiants refusés, torrent refusé) :
  la demande reste « à traiter » avec le choix de Claude, sans nouvel essai
  automatique ; plus aucun envoi dans le même passage.
- **Catégorie** (2026-12-16, demande du propriétaire) : Claude la choisit
  dans la liste des catégories existantes de qBittorrent, lue une fois par
  passage, dans le même appel que la release. Sans liste, ou avec une réponse
  hors liste : celle des films ou des séries des réglages (la dernière
  choisie au téléphone). Si la liste ne se lit pas, rien ne part dans ce
  passage.

## Décidé le 2026-12-16 : recherche saison par saison

- **Pack d'abord, puis saisons** (choix du propriétaire) : la recherche
  automatique cherche d'abord une release qui couvre les saisons voulues.
  Faute de pack, elle cherche chaque saison manquante déjà diffusée (6 au plus
  par passage), Claude choisit une release par saison en un seul appel
  (`recommendSeasons`), et tout part dans qBittorrent. La demande passe « en
  cours » dès le premier envoi.
- **Saisons envoyées** : `requests.sent_seasons` (migration 0017). Une série
  « en cours » dont des saisons manquent encore (ni sur Plex, ni parties) reste
  cherchée pour elles, avec le même espacement ; une saison pas encore
  diffusée attend sa sortie.
- **Seulement avec l'envoi automatique** : interrupteur coupé ou qBittorrent
  absent, rien ne change (pas de recherche par saison).
- Choix laissés au développeur et acceptés : 6 saisons au plus par passage ;
  `release_title` = noms envoyés séparés par « + », `torrent_hash` = la
  première ; un envoi depuis le téléphone vaut pour toute la demande ; après
  un refus de qBittorrent, les saisons non envoyées sont recherchées au
  passage suivant.

## Décidé le 2026-12-23 : « Vu » et « Sur Plex » saison par saison

Accord du propriétaire, après une saison 2 absente de Plex mais marquée comme
si elle y était.

- **Import des « Vu »** : une série de la watchlist avec des saisons voulues ne
  passe en « Vu » que si la personne a aussi lu tous les épisodes déjà diffusés
  de **ces saisons** (d'après TMDB ; une saison pas encore diffusée n'est
  jamais vue). Une série absente de la watchlist suit la règle du 2026-12-02.
  Une série laissée de côté est revue après une nouvelle lecture, sinon au
  bout de 24 h.
- **Série annoncée sans saison** (Plex le fait quand plusieurs épisodes
  arrivent d'un coup ; Tautulli aussi) : le Worker lit ses saisons complètes sur
  Plex et ne traite que celles-là. Plex ou TMDB injoignable : rien n'est
  deviné, la bibliothèque est relue au passage horaire suivant. Sans connexion
  Plex, l'annonce reste sans effet (bouton « Déjà sur Plex »).
- Les anciennes annonces de ce type (`tv:<id>` dans `notified`) ne comptent
  plus. Les séries déjà passées en « Vu » ou « Sur Plex » à tort ne sont pas
  corrigées d'elles-mêmes : il faut redemander la saison.

## Décidé le 2026-12-23 : séries envoyées en partie

Demande du propriétaire : « En cours » laissait croire que toute la série se
téléchargeait.

- **État par saison** (`season_progress`, calculé par le Worker à la lecture) :
  sur Plex, en téléchargement, en attente (sortie, pas envoyée), en cours de
  diffusion, à venir. Absent quand tout se télécharge, ou si TMDB ne répond
  pas : l'app montre alors l'état seul, comme avant.
- **Affichage simplifié** (« Simplifier pour ne pas perturber l'utilisateur ») :
  une pastille, deux quand une partie de la série est déjà là, aucune phrase. Le détail par saison et les problèmes d'envoi ne
  se lisent que dans l'espace admin (`docs/DESIGN.md`).
- **La demande est partagée, l'état est personnel** : chacun voit celui des
  saisons qu'il a choisies. Toutes sur Plex : « Sur Plex » ; aucune envoyée :
  « Demandé ». L'état de la demande elle-même ne change pas.
- **Lien avec « Vu »** (« Corréler avec Vus », migration 0020) : une saison est
  vue si la personne l'a marquée (`watchlist_items.seen_seasons`) ou si elle en
  a lu sur Plex tous les épisodes déjà diffusés. « Vu » sur une série dont des
  saisons sont à voir et la suite attendue ne marque que les saisons sur Plex ;
  la demande reste (choix du propriétaire). Si tout ce qui est sur Plex est
  déjà vu, « Vu » vaut pour toute la série et retire la demande, après
  confirmation. Une app d'avant la v0.36.0 garde l'ancien effet, que son
  message annonce.
- **Série « Vu », nouvelle saison** : « Watchlist » ouvre le choix des saisons
  si la fiche en a une de plus. Une saison ajoutée : les précédentes restent
  vues. Les mêmes saisons : la série est à revoir depuis le début. Retirer le
  titre oublie ce qui était marqué.
- **Saisons parties** (`sentSeasons`) : notées à chaque envoi, du Worker ou du
  téléphone (d'après le nom de la release) ; un nom sans saison vaut pour toute
  la demande, un épisode seul pour aucune saison. Remplace « un envoi depuis le
  téléphone vaut pour toute la demande » (2026-12-16).
- **Recherche** : une série « en cours » est cherchée pour ce qui manque, quel
  que soit l'envoi (avec l'envoi automatique allumé, comme avant).
- **Suivi des envois** (`src/downloads.ts`, migration 0019) : chaque heure, le
  Worker relit dans qBittorrent les torrents étiquetés par l'app. Bloqué (24 h
  sans avancer, ou en erreur), supprimé avant la fin, ou fini depuis 12 h sans
  arriver sur Plex : une push à l'administrateur, une fois par problème. Un
  torrent en pause n'est pas bloqué ; un torrent jamais vu ne déclenche rien.
- **Saison arrivée pendant sa diffusion** : `notified.episodes` garde le nombre
  d'épisodes alors diffusés. À la fin de la saison, Plex est relu ; s'il manque
  des épisodes, la demande repart en recherche. Pendant la diffusion, elle
  reste disponible (Claude ne retient que des saisons entières). Les saisons
  annoncées avant cette version ne sont pas reprises.

## Relance de l'accord IA (2026-12-23)

- **Une seule relance, dans l'app, sans push** : la migration 0018 oublie la
  réponse des comptes actifs sans accord (refus, ou IA désactivée depuis) ;
  l'app repose alors sa question à l'ouverture. Un nouveau « Non merci » est
  gardé. Qui avait seulement fermé la feuille la revoit déjà à chaque
  lancement. Le compte de démonstration n'est pas concerné.
- **Pas de push** : inviter à activer une fonction s'apparente à de la
  promotion, qu'Apple (règle 4.5.4) réserve aux personnes qui l'ont acceptée
  explicitement dans l'app, avec un moyen de l'arrêter. L'app n'a pas ce choix.

## Décidé le 2026-12-27 : espace admin simplifié

Demande du propriétaire (« Peut-on simplifier l'interface admin ? »), quatre
choix sur maquettes. Serveurs, Accès et Stats, cités plus haut, sont depuis
dans Réglages.

- **Trois onglets** : Demandes, Suivi, Réglages. Réglages réunit les comptes,
  les statistiques et une ligne par service ; les notifications Plex sont dans
  la feuille de Plex, les termes exclus dans celle de Claude, les adresses
  associées d'avance derrière une ligne.
- **Un seul état par service** : le test fait du téléphone, plus frais, passe
  avant la surveillance horaire du Worker ; pour les sources, le pire des deux.
  La tâche horaire du serveur n'apparaît que si elle a un problème.
- **Demandes** : « À faire » (problèmes, puis versions à valider), « Bientôt
  sur Plex », et la liste complète à part, avec le nombre de demandes qui
  attendent une version.
- **Fiche** : la version conseillée et « Envoyer à qBittorrent » en premier ;
  la catégorie se confirme toujours avant l'envoi.
- **Statistiques** : ajoutées, arrivées, délai, trois titres les plus suivis,
  coût de Claude. Le Worker envoie encore les autres chiffres : les APK déjà
  installés les lisent.

## Décidé le 2026-12-28 : interface utilisateur simplifiée

Demande du propriétaire (« Peut-on simplifier l'interface utilisateur ? »),
quatre choix sur maquettes, pour Android et iPhone. Le détail visuel est dans
`docs/DESIGN.md` (v0.39.0).

- **Découvrir et Recherche** : les genres passent dans la recherche, avec trois
  envies à demander à l'IA. « Tendances » ne répète pas le carrousel.
- **Watchlist** : « À voir » et « Vus » séparés, car l'historique Plex remplit
  les vus. En mode Plex, ce qui se regarde déjà passe avant ce qui attend. Un
  titre en attente ne se marque « Vu » que depuis sa fiche, après confirmation.
  Un titre refusé reste dans « En attente ».
- **Fiche** : retiré ce qui n'aide pas à choisir (accroche, nombre de votes,
  nombre d'épisodes, titre « Synopsis »).
- **Réglages** : lignes groupées ; notifications en une ligne, qui pose la
  question du système ou ouvre ses réglages.

## Par défaut, à confirmer par le propriétaire

2. « Sur Plex » pour les invités : **tranché le 2026-11-29**, voir « Décidé le
   2026-11-29 : découverte personnalisée ».
3. Dépôt privé (budget de minutes macOS à surveiller).
