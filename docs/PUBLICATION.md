# Publication : App Store non répertorié et test fermé Google Play

Décidé le 2026-11-27 (`docs/DECISIONS.md`) : HeyWatchlist reste **privée**,
réservée au cercle de l'administrateur. **Remplacé le 2026-12-01** (v0.22.0,
« App ouverte à tous ») : tout le monde peut créer un compte, actif tout de
suite ; l'administrateur associe les comptes de son cercle (mode Plex). Les
étapes ci-dessous restent valables ; Google Play peut passer en
**production** (compte développeur d'organisation : pas d'étape « 12 testeurs
pendant 14 jours »).

- **iPhone** : App Store en **distribution non répertoriée** (unlisted). L'app
  passe la revue d'Apple comme une autre, puis n'apparaît ni dans la recherche
  ni dans les classements : seul le lien direct l'ouvre. TestFlight interne ne
  sert qu'à vérifier un build avant de l'envoyer en revue.
- **Android** : Google Play, **test fermé** (piste « Alpha »), testeurs = membres
  d'un groupe Google ouvert (voir étape 6).
  L'app y reste : la règle « 12 testeurs pendant 14 jours » des nouveaux
  comptes personnels ne conditionne que l'accès à la **production**, dont on
  n'a pas besoin.
- **APK admin** : jamais sur Google Play. Il reste un artefact de la CI,
  installé à la main sur le téléphone de l'administrateur.

Sources lues le 2026-11-27 :
[Unlisted app distribution](https://developer.apple.com/support/unlisted-app-distribution),
[Exigences de test des nouveaux comptes personnels](https://support.google.com/googleplay/android-developer/answer/14151465),
[Tests ouverts, fermés ou internes](https://support.google.com/googleplay/android-developer/answer/9845334),
[fastlane supply](https://docs.fastlane.tools/actions/supply/) (premier envoi
manuel, compte de service).

## Ce qui est automatique

| Quoi | Quand | Où |
|---|---|---|
| Build iPhone signé envoyé sur TestFlight | chaque fusion dans `main` qui touche l'app, ou **Run workflow** | `ci-ios.yml` (déjà en place, premier envoi réussi le 2026-11-26) |
| AAB public signé envoyé sur Google Play, piste « Test fermé » | chaque tag `v*`, ou **Run workflow** avec « Envoyer aussi l'AAB sur Google Play » | `ci-android.yml`, script `.github/scripts/play-upload.mjs` |
| Notes de version Google Play (fr-FR) | à chaque envoi | première entrée de `CHANGELOG.md`, 500 caractères au plus |
| Politique de confidentialité et page de suppression du compte | toujours | Worker : `/confidentialite`, `/suppression-du-compte` |
| Lien « Politique de confidentialité » et mention TMDB | toujours | Réglages, iPhone et Android |

Chaque envoi sur Google Play demande un **numéro de version nouveau** : il vient
de `Cargo.toml` (0.7.0 donne 700). Une version = un tag. Si l'app n'a encore
jamais été publiée, Google n'accepte qu'un brouillon : le script l'envoie en
brouillon et le dit dans le journal.

## Publier une version

Demandé le 2026-12-23 : sans PC ni console, chaque fois que le propriétaire le
demande. Une session Claude peut tout lancer.

1. La version à publier est sur TestFlight (fusion dans `main`) et sur le
   test fermé Google Play (**CI Android** > **Run workflow**, case Google Play).
2. Écrire `store/nouveautes/<version>.txt` : 500 caractères au plus, tout
   public, ni Plex, ni demandes, ni administration. Sans ce fichier, rien ne
   part. `store/description.txt` est la description de l'App Store.
3. **Publier** > **Run workflow** avec « Contrôler seulement », puis sans.
   Donner la version si `Cargo.toml` a avancé depuis (changement du serveur seul).
   Google Play : production, dans les pays déjà choisis. App Store : revue, puis
   sortie automatique.

À faire une seule fois : Play Console > **Utilisateurs et autorisations** >
compte de service > app HeyWatchlist > autoriser la publication en
**production**. La clé App Store Connect doit avoir le rôle **App Manager** ou
Admin.

Restent à la main, car absents de l'API ou volontairement laissés de côté :
l'étiquette de confidentialité d'Apple, les notes de revue, les captures et la
description Google Play.

## Ce que l'administrateur fait, dans l'ordre

Les secrets passent **toujours par hey-kit** (onglet « Mes apps »), jamais par
le chat ni par un fichier du dépôt.

### 1. Serveur

1. hey-kit > Mes apps > HeyWatchlist : envoyer `PRIVACY_CONTACT` (l'adresse
   e-mail de contact affichée sur la politique de confidentialité).
2. Ouvrir `https://heywatchlist-api.<sous-domaine>.workers.dev/confidentialite`
   et `/suppression-du-compte` : relire. Ce sont les deux URL à donner aux
   stores. La page promet une suppression sous 30 jours sur demande écrite :
   c'est un engagement de l'administrateur.

### 2. iPhone : vérifier sur TestFlight

1. hey-kit > Mes apps : créer et envoyer la clé **Sign in with Apple** et la
   clé **APNs** (guides du kit). Sans elles, la connexion Apple et les
   notifications ne marchent pas, et Apple refusera l'app.
2. App Store Connect > HeyWatchlist > **TestFlight** > Test interne > **+** :
   un groupe, ses testeurs et le dernier build. Installer l'app
   **TestFlight** sur l'iPhone, puis HeyWatchlist. TestFlight n'existe pas sur
   Windows : l'administrateur n'ayant pas d'iPhone, un proche teste à sa place,
   invité d'abord comme utilisateur App Store Connect (Utilisateurs et accès,
   rôle **Marketing**, le plus limité parmi ceux qui peuvent être testeurs
   internes ; accès à HeyWatchlist seule). Pas de revue Apple pour les
   testeurs internes.
3. Essayer : connexion Apple et connexion Google (un nouveau compte est actif
   tout de suite ; l'associer dans Réglages, Comptes de l'APK admin pour le mode
   Plex),
   Découvrir, ajout à la watchlist,
   suppression d'un compte de test.

### 3. iPhone : fiche App Store

App Store Connect > HeyWatchlist > **Distribution** :

- Textes : voir « Textes des fiches » plus bas. Catégorie : Divertissement.
- URL de la politique de confidentialité : `…/confidentialite`.
- **Confidentialité de l'app** : voir « Réponses de confidentialité ».
- Classification par âge : répondre au questionnaire, puis **remplacer par
  12+** (le calcul donne 4+, mais l'app montre affiches et bandes-annonces de
  films pour adultes).
- Prix : gratuit. Disponibilité : **France seulement** (et les pays du cercle) ;
  la Chine continentale exige des dossiers (évaluation de sécurité, contenu
  généré par IA) qui bloquent l'envoi en revue.
- **Confidentialité de l'app** : après les réponses, cliquer sur **Publier**,
  sinon l'envoi est refusé.
- **Captures** : depuis fin 2026, la page demande l'« iPhone avec Dynamic Island
  (écran moyen) », 6,1 / 6,3 pouces : 1206 × 2622 ou 1179 × 2556. Fichiers
  prêts dans `store-captures/app-store-6.3/` (dossier du projet), réduits
  depuis les 1320 × 2868. L'encadré « En-tête et résultats de recherche »
  (paysage) est facultatif.
- Version : le même numéro que le build (ex. `0.17.7`), sinon le build
  n'apparaît pas. Chiffrement : aucun algorithme hors HTTPS standard.
- Informations pour la revue : **décocher « Connexion requise »** (sinon
  identifiant obligatoire), texte et code dans Notes : voir « Notes de revue ».
- Build : celui vérifié sur TestFlight.

### 4. iPhone : revue puis distribution non répertoriée

**Le 2026-12-01**, la 0.17.7 (build 160) a été envoyée en revue, publication
manuelle. Le propriétaire a choisi de **tenter d'abord la publication
publique** (répertoriée), sans demande « non répertoriée ». Si Apple refuse
parce que l'app est réservée à un cercle : même build en non répertorié
(étapes ci-dessous), et plus tard la version ouverte à tous (plan :
<https://claude.ai/artifact/9tDb5cVMdZC87NnPUgKMKF>).

1. **Ajouter à la revue** puis **Envoyer**. Choisir une publication
   **manuelle** (pas automatique), pour que l'app ne sorte pas publique.
2. Juste après l'envoi : remplir la demande de distribution non répertoriée,
   <https://developer.apple.com/contact/request/unlisted-app/>. Apple la refuse
   si l'app n'a pas été envoyée en revue ou si elle est présentée comme une
   bêta.
3. Une fois les deux acceptés : la méthode de distribution devient « App non
   répertoriée » (Tarifs et disponibilité), publier la version, partager le
   lien App Store reçu. Le changement vaut pour toutes les versions suivantes.
4. Mises à jour : la CI envoie chaque build sur TestFlight ; le vérifier, puis
   créer la nouvelle version dans App Store Connect et l'envoyer en revue.

### 5. Android : compte et app Google Play

1. Créer un compte **personnel** de développeur Google Play
   (<https://play.google.com/console/signup>) : frais d'inscription uniques,
   vérification de l'identité (nom et adresse légale du profil de paiement),
   puis vérification d'un téléphone Android avec l'app **Play Console**.
2. **Créer une application** : nom `HeyWatchlist`, langue par défaut français
   (France), application, gratuite.
3. **Contenu de l'application** (menu « Règles et programmes ») :
   - Règles de confidentialité : `…/confidentialite`.
   - Accès à l'application : « Certaines fonctionnalités sont soumises à
     restrictions », avec le code de démonstration et les instructions (voir
     « Notes de revue »).
   - Annonces : aucune. Public cible : 18 ans et plus.
   - Classification du contenu : questionnaire, catégorie « Divertissement »
     ou « Référence » ; pas d'échange entre utilisateurs, pas d'achat.
   - Sécurité des données : voir « Réponses de confidentialité ».
     URL de suppression du compte : `…/suppression-du-compte`.
   - Applications gouvernementales, fonctionnalités financières, santé,
     actualités : non.
4. **Fiche principale du Play Store** : textes plus bas, icône 512 × 512,
   image de présentation 1024 × 500, au moins 2 captures de téléphone (celles
   du téléphone de l'administrateur conviennent).

### 6. Android : premier envoi sur le test fermé

1. Tester et publier > Tests > **Test fermé** > piste par défaut > Testeurs :
   un **groupe Google** que chacun rejoint seul (le compte Play Console étant
   une organisation, le groupe est créé depuis un compte Gmail personnel pour
   pouvoir l'ouvrir à tous). Pays : France.
2. **Premier AAB à la main** (Google l'exige avant tout envoi par l'API) :
   GitHub > Actions > CI Android > dernière exécution de `main` >
   artefact `heywatchlist-public-release-aab`, le dézipper, le déposer dans
   « Créer une version ». Accepter la **signature d'application par Google
   Play** : le keystore de la CI devient la clé d'importation.
3. Envoyer en examen. Une fois l'app publiée sur la piste, copier le **lien
   d'activation** (onglet Testeurs) et l'envoyer au cercle.
4. **Connexion Google sur la version Play** : Google re-signe l'app avec sa
   propre clé (la clé de la CI n'est que la clé d'importation). Il faut un
   client OAuth **Android** pour chaque signature, dans le projet
   `heywatchlist-60448` (celui du client Web « HeyWatchlist serveur ») :
   - APK de la CI (clé d'importation) : SHA-1 `7A:98:81:A7:1E:A2:9E:D8:09:A1:99:77:1B:0C:85:64:5B:86:E0:39` ;
   - version Play (clé de signature d'application, créée par Google le
     2026-11-29) : SHA-1 `F3:30:F4:B9:5E:6A:E6:60:3F:1D:92:34:81:7B:6D:0E:58:68:E9:B3`,
     SHA-256 `16:E1:7F:8B:18:EC:77:24:1E:19:84:D1:C7:65:EF:2D:C5:E8:DF:CA:33:75:EB:39:0F:5D:52:C9:BD:20:A0:C3`.

   Les deux empreintes sont aussi dans Firebase (paramètres de l'app Android).
   Elles sont publiques : Claude peut faire la partie Firebase.

   **Vérifier sur l'APK lui-même**, pas en recopiant une page : le
   2026-11-30, une empreinte mal relevée (`40:DB:…:8B`, présente dans aucun
   APK) a cassé la connexion Google de la version Play pendant une journée.
   Play Console > **Explorateur d'app bundle** > version > Téléchargements >
   **APK universel signé**, puis `apksigner verify --print-certs` (ou la
   lecture du bloc de signature v2 ; l'APK n'a pas de signature v1, donc
   `keytool -printcert -jarfile` ne montre rien).

   Symptôme d'une empreinte absente : la fenêtre Google s'ouvre, puis l'app dit
   « La connexion avec Google n'est pas disponible » ; Crashlytics enregistre
   `GetCredentialCancellationException: [16] Account reauth failed` (erreur non
   fatale, depuis la v0.17.6).
5. **Écran de consentement OAuth** (Google Auth Platform) : **publié en
   production** le 2026-11-30, sinon seuls les « utilisateurs tests » ajoutés à
   la main peuvent se connecter. Branding : nom, e-mail d'assistance, page
   d'accueil et règles de confidentialité = `…/confidentialite`, domaine
   autorisé = le sous-domaine `workers.dev`. Ne pas importer de logo ni ajouter
   de champ d'accès sensible : Google exigerait une validation.
6. Les personnes qui ont installé l'APK public à la main le **désinstallent**
   avant d'installer la version Play (signatures différentes).

### 7. Android : envois automatiques

1. Google Cloud, projet `heywatchlist-60448` : activer l'**API Google Play
   Android Developer**, créer un compte de service (sans rôle), lui créer une
   clé **JSON**. hey-kit > Mes apps : déposer le fichier
   (`PLAY_SERVICE_ACCOUNT_JSON`), le kit l'envoie en secret GitHub ; supprimer
   ensuite le fichier téléchargé.
2. Play Console > **Utilisateurs et autorisations** > Inviter : l'adresse du
   compte de service, accès à l'app HeyWatchlist, seule autorisation
   « Déployer les applications sur des canaux de test » (pas de production).
   Fait le 2026-11-30 ; premier envoi automatique réussi (1703).
3. Ensuite : GitHub > Actions > **CI Android** > **Run workflow** sur `main`,
   case « Envoyer aussi l'AAB sur Google Play » (ou un tag `v*`). La version
   part sur la piste « Alpha » ; Google l'examine avant de la proposer.
   Une session Claude dans le cloud peut aussi lancer ce workflow.

## Notes de revue

Depuis la v0.22.0, tout nouveau compte est actif tout de suite (compte
libre) ; l'administrateur associe ceux de son cercle (mode Plex : demandes,
« Sur Plex », notifications). Le compte Démo est associé, pour que le relecteur
voie tout. Un compte Google de
démonstration ne suffit pas : Google demande une vérification (SMS au
téléphone de récupération) à chaque connexion depuis un appareil inconnu,
celui du relecteur. Depuis la v0.17.0, la revue passe donc par un **code de
démonstration** :

1. hey-kit > Mes apps > HeyWatchlist > Envoyer : le kit crée `DEMO_CODE` et
   l'envoie au Worker. « Afficher » le montre ; « Renvoyer » le remplace (l'ancien
   cesse de marcher).
2. Sur l'accueil de l'app, « J'ai un code de démonstration » ouvre une feuille ;
   le code y ouvre le compte **Démo**, associé d'emblée, sans Apple ni Google.
   L'essayer une fois (iPhone ou Android) et ajouter un ou deux titres à sa
   watchlist, pour que le relecteur voie des demandes. La remise à zéro de la
   v0.23.0 efface ce compte : il est recréé à la connexion suivante, l'essai
   est donc à refaire après sa mise en ligne.
3. Coller le code **directement** dans les formulaires des stores, jamais dans
   un chat ni le dépôt : Apple, Informations pour la vérification de l'app >
   décocher « Connexion requise », texte et code dans **Notes** ; Google,
   Contenu de l'app > Accès à l'app > « Tout ou partie des fonctionnalités
   sont restreintes » > instructions nommées « Code de démonstration »,
   identifiant et mot de passe vides, texte et code dans « Autres
   informations ».

Couper la démonstration : renvoyer `DEMO_CODE` (nouveau code), ou refuser le
compte « Démo » dans Accès (ses sessions s'arrêtent aussitôt).

Le code reste utile : la connexion est obligatoire, et le relecteur n'a pas
forcément de compte Apple ou Google à prêter à l'app.

Texte pour Apple et Google (en anglais, la langue des relecteurs ; remplacer
`CODE_ICI` par le code affiché par hey-kit) :

> Anyone can sign in with Apple or Google: the account is ready at once, with
> Discover, AI picks, AI search and a personal watchlist. The administrator can
> also link accounts of family and friends to a home media server; for those
> accounts, adding a title to the watchlist sends him a request, and they get a
> notification when it becomes available.
> To review it without an Apple or Google account, tap "J'ai un code de
> démonstration" at the bottom of the welcome screen and enter this code:
> CODE_ICI
> This opens a demo account that is already linked, so every feature is
> visible (Discover, Watchlist, Settings).
> The app does not host, provide or link to any content to download. Film and
> series information comes from TMDB.
> Account deletion: Settings > "Supprimer mon compte".

## Textes des fiches

Décidé le 2026-11-30 : fiches **tout public**. Ni Plex, ni administrateur,
ni système de demandes ; la personnalisation par l'IA en premier. Le mode
Plex des comptes associés n'est expliqué qu'aux relecteurs, dans les notes de
revue (non publiques) : rien n'est caché aux stores.

| Champ | Limite | Texte |
|---|---|---|
| Nom (les deux stores) | 30 | HeyWatchlist |
| Sous-titre (Apple) | 30 | Vos films et séries, par l'IA |
| Description courte (Google) | 80 | Films et séries choisis pour vous par l'IA, et votre watchlist au même endroit. |
| Mots-clés (Apple) | 100 | watchlist,films,séries,IA,recommandations,cinéma,bandes-annonces,que regarder |
| Texte promotionnel (Apple) | 170 | Que regarder ce soir ? Une sélection de films et séries choisie pour vous par l'IA, et votre watchlist toujours à portée de main. |

Description (Google Play ; celle de l'App Store est dans
`store/description.txt`) :

> Que regarder ce soir ? HeyWatchlist vous propose des films et séries choisis
> pour vous par l'IA, selon vos goûts et ce que vous avez déjà vu.
>
> • Choisi pour toi : une sélection renouvelée régulièrement, rien que pour vous.
> • Découvrir : tendances, nouveautés, sorties à venir et genres, avec des
> fiches complètes (casting, saisons, bandes-annonces).
> • Recherche avec l'IA : décrivez une envie (« un thriller des années 90 qui
> fait peur ») et laissez-vous guider.
> • Watchlist : gardez les films, séries ou saisons qui vous tentent, sur
> tous vos appareils.
>
> HeyWatchlist ne fournit ni n'héberge aucun contenu. Les informations sur les
> films et séries viennent de TMDB ; cette app utilise l'API de TMDB sans être
> approuvée ni certifiée par TMDB.

## Réponses de confidentialité

Elles suivent `backend/src/legal.ts` ; à revoir si l'app collecte autre chose.

### Apple, « Confidentialité de l'app » (app iPhone)

Suivi (tracking) : **non**. Données collectées, toutes **liées à l'identité**,
pour le seul **fonctionnement de l'app** :

| Catégorie Apple | Donnée | Pourquoi |
|---|---|---|
| Coordonnées > Adresse e-mail | e-mail vérifié par Apple ou Google | relier deux connexions d'une même personne |
| Coordonnées > Nom | prénom | affiché dans l'app et à l'administrateur |
| Identifiants > Identifiant utilisateur | identifiant Apple ou Google, identifiant du compte | compte |
| Contenu utilisateur > Autre contenu | watchlist (titres vus compris) et demandes | fonction principale |

L'app iPhone n'embarque pas Crashlytics : rien à déclarer en « Diagnostics ».
Le jeton de notification sert au seul envoi des notifications (titre
disponible pour un compte associé ; arrivée en streaming ou nouvelle saison
pour un compte libre).

### Google, « Sécurité des données » (app publique)

Données chiffrées en transit : **oui**. Suppression sur demande : **oui**
(dans l'app et par `…/suppression-du-compte`). Aucune donnée **partagée** (les
prestataires techniques ne comptent pas comme un partage). Données
**collectées**, toutes obligatoires :

| Catégorie Google | Donnée | Finalités |
|---|---|---|
| Informations personnelles > Nom | prénom | fonctionnement de l'app, gestion du compte |
| Informations personnelles > Adresse e-mail | e-mail vérifié | gestion du compte |
| Informations personnelles > ID utilisateur | identifiant Google ou Apple | gestion du compte |
| Activité dans l'application > Autre contenu généré par l'utilisateur | watchlist et demandes | fonctionnement de l'app |
| Activité dans l'application > Autres actions | titres marqués « Vu » ; historique Plex (titres vus), si l'administrateur a relié le compte | fonctionnement de l'app, personnalisation |
| Activité dans l'application > Historique des recherches dans l'application | recherche, et phrase de la recherche avec l'IA ; traitée sans être gardée (éphémère), facultative | fonctionnement de l'app |
| Appareil ou autres ID | jeton de notification | fonctionnement de l'app |
| Infos et performances de l'application > Journaux de plantage, Diagnostics | Firebase Crashlytics | analyse (corriger les plantages) |

Anthropic (suggestions et recherche avec l'IA), TMDB, Firebase et Cloudflare
traitent les données pour le compte de l'administrateur : ce sont des
prestataires, pas un partage. Ces réponses existent aussi en fichier à
importer dans la Play Console (Sécurité des données > Importer), préparé le
2026-11-30 à partir de l'export de la console.
