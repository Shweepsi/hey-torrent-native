# Journal des changements

Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/) ;
numérotation [sémantique](https://semver.org/lang/fr/). La version de l'app est
`[workspace.package] version` du `Cargo.toml` racine. Les entrées les plus
récentes sont en tête.

## [0.39.0] - 2026-12-28

### Modifié

- **Découvrir et Recherche** : les genres sont dans la recherche, avec trois
  envies à demander à l'IA d'un geste. « Tendances » ne répète plus les titres
  du carrousel.
- **Watchlist** : « À voir » et « Vus » au choix en tête. En mode Plex, « Prêts
  à regarder » passe avant « En attente ». Les titres vus sont en grille
  d'affiches, avec leur date.
- **Fiche d'un titre** plus courte : genres en une ligne, sans phrase
  d'accroche ni nombre de votes ; « Modifier » les saisons à côté de
  « Saisons ».
- **Réglages** : des lignes groupées au lieu de gros boutons.

## [0.38.0] - 2026-12-27

### Ajouté

- **Android 10 et 11** : l'app s'installe à partir d'Android 10 (Android 12
  avant). Sur ces deux versions, le verre est translucide sans flou et la fiche
  d'un titre a un fond uni ; rien ne change à partir d'Android 12.

### Corrigé

- Avant Android 13, une notification reçue app ouverte ne s'affichait pas.

## [0.37.0] - 2026-12-27

### Modifié

- **Espace admin simplifié** (APK admin) : trois onglets au lieu de cinq,
  Demandes, Suivi et Réglages. Réglages réunit les comptes, les statistiques et
  une ligne par service, avec un seul état chacun ; les notifications Plex sont
  dans la feuille de Plex, les termes exclus dans celle de Claude.
- **Demandes** : « À faire » (envois à vérifier, puis versions à valider),
  « Bientôt sur Plex », et « Toutes les demandes » derrière une ligne.
- **Fiche d'une demande** : la version conseillée par Claude et un seul gros
  bouton, « Envoyer à qBittorrent » ; autres versions, recherche avec un autre
  titre, « Déjà sur Plex » et refus en lignes dessous.
- **Statistiques** : seulement l'essentiel (ajoutées, arrivées sur Plex, délai,
  trois titres les plus suivis, coût de Claude).
- Textes de l'espace admin tous au « vous ». Les alertes de panne renvoient à
  l'onglet Réglages (Android et iPhone).

## [0.36.0] - 2026-12-23

### Ajouté

- **États plus simples** : « En cours de téléchargement » devient « Bientôt sur
  Plex ». Pour une série envoyée en partie, la pastille nomme la saison
  (« Saison 1 bientôt sur Plex »). Quand des saisons sont déjà là, une
  seconde pastille dit la suite (« Saisons 1, 2 sur Plex », « Saison 3
  demandée »). L'espace admin
  dit la même chose, plus « À vérifier » quand un envoi a un problème.
- Chacun voit l'état des saisons qu'il a choisies, même si d'autres en
  attendent davantage.
- **Saisons et « Vu » reliés** : la première pastille dit ce qu'il reste à
  regarder (« Saison 2 sur Plex »), ou « Saisons 1, 2 vues ». « Vu » sur une
  série dont la suite est attendue ne marque que les saisons sur Plex : la
  suite reste demandée. « Watchlist » sur une série vue qui a d'autres saisons
  ouvre leur choix, et les saisons déjà vues le restent.
- **Suivi des envois** : le serveur relit chaque heure dans qBittorrent les
  téléchargements des demandes en cours. Bloqué depuis 24 h, supprimé, ou fini
  depuis 12 h sans arriver sur Plex : l'administrateur est prévenu une fois.

### Corrigé

- **Envoi depuis le téléphone** : le serveur lit les saisons dans le nom de la
  release et continue de chercher celles qui manquent. Avant, il considérait
  toute la demande comme servie.
- **Recherche automatique d'une série** : seules les saisons sorties et
  absentes de Plex sont cherchées ; une saison à venir ne bloque plus les
  autres.
- **Saison arrivée avant la fin de sa diffusion** : à la fin de la saison, si
  des épisodes manquent sur Plex, la demande repart en recherche. Avant, elle
  restait « Disponible » pour toujours.

## [0.35.3] - 2026-12-23

### Modifié

- **Suggestions de l’IA** : la question est reposée une fois, à l'ouverture de
  l'app, aux personnes qui ne les ont pas activées. Rien n'est activé sans leur
  accord. Serveur uniquement.

## [0.35.2] - 2026-12-23

### Modifié

- **Compte Plex partagé** : un même compte Plex peut être relié à plusieurs
  comptes HeyWatchlist (une famille, un couple). Chacun reçoit l'historique de
  ce compte Plex, « Vu » compris. Serveur uniquement.

## [0.35.1] - 2026-12-23

### Corrigé

- **« Vu » par erreur** : une série dont vous attendez une nouvelle saison ne
  passe plus en « Vu » (et sa demande ne disparaît plus) parce que les saisons
  déjà sur Plex sont vues. Elle le devient quand les saisons voulues sont vues.
- **« Sur Plex » par erreur** : quand Plex annonce une série sans dire quelle
  saison est arrivée, le serveur vérifie sur Plex les saisons complètes au lieu
  de les croire toutes là. Serveur uniquement.

## [0.35.0] - 2026-12-16

### Ajouté

- **Catégorie dans Suivi** (APK admin) : chaque téléchargement montre sa
  catégorie qBittorrent (après la taille, ou après l'avancement).
- **Changer de catégorie** : en glissant une ligne (ou en la touchant),
  « Catégorie » rejoint « Supprimer » et ouvre la liste des catégories de
  qBittorrent, l'actuelle marquée. qBittorrent déplace les fichiers si la
  catégorie a son propre dossier.

## [0.34.0] - 2026-12-16

### Modifié

- **Claude choisit la catégorie de qBittorrent** pour l'envoi automatique,
  parmi les catégories qui existent déjà (films, séries, animation…), dans le
  même appel que la release, en suivant vos règles de Serveurs > Claude si
  elles en parlent. Sans liste ou avec une réponse hors liste, la
  catégorie des réglages reste utilisée.

## [0.33.0] - 2026-12-16

### Ajouté

- **Recherche saison par saison** : quand aucune release ne couvre toutes les
  saisons voulues d'une série, la recherche automatique cherche chaque saison
  manquante, Claude choisit une release par saison et tout part dans
  qBittorrent. Les saisons encore introuvables ou pas encore sorties sont
  recherchées aux passages suivants, même quand la série est « en cours ».
  Seulement avec l'envoi automatique ; serveur uniquement.

## [0.32.0] - 2026-12-16

### Ajouté

- **Envoi automatique du choix de Claude** : quand la recherche automatique
  trouve une version qui convient, le serveur l'envoie aussitôt dans
  qBittorrent (catégorie des films ou des séries, étiquettes de l'app) et la
  demande passe « En cours ». Si qBittorrent refuse ou ne répond pas, la
  demande reste « À traiter » avec le choix de Claude, à envoyer depuis le
  téléphone ; le passage n'insiste pas sur les demandes suivantes.
- **Interrupteur « Envoi automatique à qBittorrent »** dans Serveurs > Claude
  (APK admin), activé par défaut.

## [0.31.0] - 2026-12-15

### Modifié

- **Plus de « Série entière »** : on coche les saisons voulues, avec « Tout
  cocher » / « Tout décocher » (iPhone et Android). Une nouvelle saison ne
  s'ajoute plus jamais seule.
- **Serveur** : une série ajoutée sans choix (anciennes versions) prend les
  saisons de sa fiche, hors épisodes spéciaux ; les anciennes « séries
  entières » sont figées de même, une fois, par la tâche horaire.

## [0.30.2] - 2026-12-03

### Corrigé

- **« Regarder sur Plex » coupé** dans « Où regarder » à côté de la
  bande-annonce : sur iPhone, les deux boutons passent l'un sous l'autre
  quand ils ne tiennent pas côte à côte ; sur Android, ils sont toujours l'un
  sous l'autre, en pleine largeur.

## [0.30.1] - 2026-12-03

Retours du propriétaire sur la v0.30.0.

### Corrigé

- **« Vu » ne met plus le titre dans la watchlist** (iPhone et Android) : une
  seule bascule allumée au plus. Un titre vu laisse « Watchlist » éteinte ;
  l'allumer le remet à voir. Éteindre « Vu » retire la marque (le titre quitte
  la watchlist), sans question.
- **Plus de clignotement des bascules** : pendant un envoi, elles ne grisent
  plus ; un appui est simplement ignoré.
- **Fond de la fiche ouverte depuis la Watchlist** : plus de pictogramme puis
  d'image ; le fond apparaît une fois l'image arrivée.

### Modifié

- **Bande-annonce et « Regarder sur Plex »** rejoignent « Où regarder », côte à
  côte en haut de la section (iPhone et Android) ; la section existe aussi en
  mode Plex quand il y a l'un des deux. Fini le bloc de quatre boutons.
- iPhone : captures de revue (`revue-*`) en plus des captures des stores.

## [0.30.0] - 2026-12-03

Zone d'actions de la fiche refaite (proposition B « Deux bascules », choisie
par le propriétaire après maquettes) et trois bugs iPhone corrigés : la
bande-annonce mal placée, la recherche avec l'IA hors d'atteinte, et un titre
vu qu'on ne pouvait que retirer. Décisions : `docs/DECISIONS.md`, 2026-12-03.

### Modifié

- **Fiche** (iPhone et Android) : deux bascules côte à côte, « Vu » à gauche
  et « Watchlist » à droite. « Watchlist » ajoute (ou demande) puis, allumée,
  propose de retirer après confirmation ; « Vu » range dans les « Déjà vus »
  puis, allumé, remet à voir sans question. Même zone en compte libre et en
  mode Plex. L'encart « Dans ma watchlist » / « Déjà vu » et l'encart « Sur
  Plex » disparaissent : l'état est une pastille sous le titre (« Demandé »,
  « En cours », « Sur Plex », « Refusé », « Vu le 2 déc. »).
- **Bande-annonce et « Regarder sur Plex »** : sur l'image de la fiche, à
  droite de l'affiche, sur iPhone ; sous les bascules sur Android.
- **« Vu » sur une demande qui attend** (fiche et Watchlist, les deux apps) :
  visible, avec une confirmation (« Votre demande sera retirée »), au lieu
  d'être caché.
- **Recherche avec l'IA sur iPhone** : un bouton « Demander à l'IA »
  au-dessus des résultats dès qu'une phrase est saisie ; l'ancien bouton de la
  barre de navigation disparaissait pendant la recherche.
- **Serveur** : en mode Plex, un film déjà sur Plex ajouté à la watchlist est
  gardé de côté sans créer de demande ; il rejoint une demande qui existe
  déjà, et une association de compte ne le demande pas.

## [0.29.0] - 2026-12-03

Audit de finition visuelle (groupes A, B, E, F, G et H, choisis par le
propriétaire après maquettes). Aucun écran ne change de disposition ; règles
fixées dans `docs/DESIGN.md`, « Finition ».

### Modifié

- **Pastilles du carrousel** (Android et iPhone) : à 16 du coin au lieu de
  12, comme la légende ; elles suivent l'arrondi de la carte.
- **Filet des images** (Android et iPhone) : un filet de 1 dp/pt à
  l'intérieur de toute image à bord, couleur des bordures du thème
  (vignettes de la Watchlist et des résultats, saisons, épisodes,
  distribution, logos, mur d'accueil, espace admin). Android : posé par
  `HeyPoster` ; la grande affiche de la fiche perd son filet blanc fixe et
  son ombre passe de 18 à 8 dp. iPhone : modificateur `imageEdge`.
- **Boutons iPhone à 44 pt minimum** : les 22 boutons en verre en grande
  taille d'Apple (50 pt, contre 34 pour « Bande-annonce » et environ 46 pour
  les boutons à hauteur forcée), rond « Vu » de la Watchlist en 44 × 44 ; sous
  « Continuer avec Apple » (accueil, suppression du compte), les boutons ont
  désormais ses 50 pt.
- **Icônes** : sur Android, trait constant de 1,75 dp quelle que soit la
  taille (de 1 à 3 dp avant), cinq tailles au lieu de douze, triangle de la
  pastille « Sur Plex » recalé sur l'horloge et l'œil ; sur iPhone, « Sur
  Plex » a le même dessin partout.
- **Appui (Android)** : un voile léger de 8 % sur tout ce qui se touche, au
  lieu du voile noir de Compose ; pastilles, boutons ronds, carrousel,
  saisons et résultats rétrécissent aussi un peu.
- **Feuilles du bas (Android)** : elles montent en 300 ms et redescendent en
  200 ms au lieu de disparaître d'un coup, aussi par « Annuler » et les
  raccourcis de l'appui long.
- **Watchlist qui charge** (Android et iPhone) : des lignes squelettes au lieu
  de la roue. « Vu » Android grisé pendant l'envoi.
- **Durées** (Android) : 150 ms (appui, onglet), 200 ms (images), 300 ms
  (passages), 500 ms (arrivée dans l'app). Animations coupées dans
  l'accessibilité : la loupe de Découvrir (Android) et le message d'erreur
  de la Watchlist (iPhone) ne bougent plus.
- **Échelles iPhone** : sept tailles de texte (titres de section, « Bonjour »
  et accroches en 22, plus rien sous 12), marge d'écran de 20 (Recherche,
  Genre, Réglages), cartes en verre de rayon 28 et marge 20, carte d'erreur
  de rayon 20.

## [0.28.1] - 2026-12-02

### Modifié

- **Coins concentriques** (Android et iPhone, choix du propriétaire après
  maquette) : une affiche posée dans une carte à petite marge prend le rayon
  de la carte moins la marge, pour que l'écart reste égal dans les coins.
  Watchlist iPhone 16 → 10 et lignes de saison 10 → 8 (forme native
  `ConcentricRectangle` d'iOS 26) ; watchlist Android 14 → 18 et, dans le
  Suivi de l'espace admin, affiche de la première et de la dernière ligne
  d'un groupe 8 → 12 du côté du coin arrondi (`concentric` dans `HeyTheme`).

## [0.28.0] - 2026-12-02

Audit de simplicité (coupes 2, 3, 5 et 6, choisies par le propriétaire).

### Modifié

- **Un seul mot par chose, « vous » partout** (Android et iPhone) : la rangée
  personnelle de Découvrir s'appelle toujours « Pour vous » (plus de
  « Pour toi » / « Choisi pour toi » selon que l'IA a choisi) ; l'accord et
  la carte des Réglages s'appellent « Suggestions de l'IA » ; « Sur Plex »
  remplace « Disponible », « Disponible sur Plex » et « Ouvrir dans Plex » ;
  la pastille des affiches demandées dit « Demandé » au lieu
  d'« En attente » ; un changement pas encore envoyé dit « Envoi… » ; le
  bouton d'ajout et le choix des saisons disent « Ajouter » pour tous les
  comptes (plus de « Demander ») ; les rangées notées et le bandeau hors
  ligne ont le même texte sur les deux téléphones. Admin : la statistique
  suit (« Suggestions de l'IA »).
- **Découvrir passe de 8 à 6 rangées** : « Films populaires » et
  « Séries populaires », qui recoupaient « Tendances », disparaissent
  (cœur, Android, iPhone). « Tendances » et le carrousel restent. Le nom de
  la rangée « Pour vous » est connu d'avance : plus de barre d'attente à sa
  place pendant le premier chargement.
- **Une icône par sens** : œil pour « Vu » (bouton de la fiche et de la
  watchlist, encart « Déjà vu »), marque-page pour « Dans ma watchlist »,
  triangle de lecture pour « Sur Plex » (pastille, encart, état). La coche ne
  sert plus qu'à confirmer. Android garde ses icônes maison déjà présentes,
  iPhone les SF Symbols `eye`, `bookmark.circle.fill`, `play.fill`.

### Corrigé

- **« Vu » ne retire plus une demande sans prévenir** : sur un titre
  « Demandé » ou « En cours », le bouton « Vu » est caché (fiche et
  watchlist) ; « Retirer » reste. Il revient une fois le titre arrivé ou
  refusé.
## [0.27.0] - 2026-12-02

### Ajouté

- **Import de l'historique Plex en « Vu »** pour les comptes en mode Plex dont
  un compte Plex est relié (Worker, aucune mise à jour d'app) : les films de
  l'historique, et les séries dont tous les épisodes présents sur Plex ont été
  lus (hors épisodes spéciaux, choix du propriétaire), arrivent dans « Déjà
  vus », avec la pastille « Vu » et hors de Découvrir, à la date de la dernière
  lecture. Un titre déjà « Vu », ou retiré par la personne, n'est pas touché ; un
  titre à voir ou en demande, vu sur Plex, passe en « Vu » et quitte sa
  demande. L'historique est relu après chaque lecture de la bibliothèque
  (6 h), 40 titres au plus sont importés par heure, un compte déjà relié est
  relu en entier une fois (pour compter les épisodes). Changer de compte Plex
  retire les entrées que l'import avait créées ; retirer le lien garde les
  « Vu ». Migration `0016` sans effacement.

## [0.26.1] - 2026-12-02

### Modifié

- **Le libellé « IA » remplace le cerveau** (choix du propriétaire) : les deux
  lettres, en Plus Jakarta Sans ExtraBold, marquent tout ce que fait l'IA,
  pareil sur Android et iPhone : le bouton « Demander à l'IA » de la
  recherche, la pastille « Conseillée par Claude » d'une demande, l'assistant
  des Serveurs et des Statistiques (APK admin). Pendant la recherche avec l'IA,
  le libellé s'éclaircit puis se rallume, sans autre mouvement (rien sous
  « Réduire les animations »). Plus aucune icône d'IA. Le texte de la page de
  recherche vide dit aussi de toucher le bouton « IA » (il parlait de l'étoile
  sur Android).
- **Un titre déjà vu n'a plus que « Retirer »** sur sa fiche (Android et
  iPhone) : le bouton « Remettre à voir » doublait « Retirer ». Pour le remettre
  à voir, on le retire puis on le rajoute.

### Corrigé

- **Le compte « Démo » se passe enfin en mode libre** (Accès, APK admin) : son
  identifiant fixe (`demo`) n'est pas un UUID, et le cœur comme le Worker
  refusaient tout chemin de compte qui n'en était pas un. L'écran répondait
  « Cette demande n'existe plus. » à chaque essai (associer, dissocier,
  approuver, refuser, relier à un compte Plex). Il faut la nouvelle version de
  l'APK admin : le refus partait de l'app, avant tout envoi au Worker.

## [0.26.0] - 2026-12-02

### Ajouté

- **« Vu » pour tous les comptes**, y compris associés (mode Plex) : le bouton
  « Marquer comme vu » sur la fiche et sur chaque titre à voir de la
  watchlist, la section « Déjà vus ». Un titre vu quitte sa demande (la demande
  disparaît si plus personne ne l'attend, ou reste si elle est lancée) ;
  « Remettre à voir » la refait. L'IA le compte avec l'historique Plex.
- **Pastille « Vu »** sur les affiches de tous les titres vus (Découvrir,
  recherche, watchlist, carrousel) : elle l'emporte sur « Sur Plex ». Un compte
  libre voit en plus un **petit marque-page** sur les titres de sa watchlist.
- **Découvrir ne propose plus les titres vus** (rangées, carrousel, genres) ; la
  recherche et les fiches les gardent, avec la pastille.
- **Notifications** (Réglages) : la carte dit si le téléphone autorise les
  notifications et propose « Activer dans les réglages » quand elles sont
  refusées (pas de notification d'essai).

### Modifié

- **Icône de l'IA** : un cerveau (« neurology » des Material Symbols sur
  Android, « brain » des SF Symbols sur iPhone) remplace l'étoile et les
  étincelles : bouton « Demander à l'IA » et sa légende, « Conseillée par
  Claude », assistant des Serveurs et des Statistiques. Il respire doucement
  pendant que l'IA cherche, et reste fixe sinon ou si les animations sont
  coupées.
- **Ajouts, retraits et « Vu » aussitôt à l'écran** (Android et iPhone) : le
  cœur écrit en local et rend la liste sans attendre le réseau ; l'envoi au
  Worker part ensuite en arrière-plan, et un titre que le serveur refuse
  disparaît avec un message.
- `PUT /v1/watchlist/{type}/{id}` accepte `watched: true` en mode Plex (il
  était refusé) ; `GET /v1/watchlist?watched=1` rend aussi les titres vus d'un
  compte associé (`status: "saved"`).
- « Vider les demandes » (Serveurs, Données) garde les titres « Vu ».

## [0.25.0] - 2026-12-02

### Modifié

- Espace admin, onglet **Suivi** refait (maquette « piste A » validée) : une
  ligne compacte par téléchargement au lieu d'une grande carte, avec
  l'affiche, un **titre lisible** (celui de la demande, sinon lu dans le nom
  du fichier : titre, année, saison et épisode), la qualité en petites
  étiquettes (4K, DV, HDR, 1080p…) et la taille. Les terminés sont rangés par
  **Aujourd'hui**, **Cette semaine** et **Plus ancien**, avec le nombre et la
  taille de chaque groupe ; les groupes longs montrent dix lignes puis
  « Afficher les N autres ». Recherche (accents et casse ignorés, titre ou nom
  du fichier) et filtre Tout / Films / Séries.
- Supprimer : on glisse la ligne vers la gauche (ou on la touche), ou appui
  long ; TalkBack propose « Supprimer » dans les actions de la ligne. La
  confirmation montre le nom brut du fichier et la place libérée ; un message
  confirme la suppression. En cours : bouton rond pause, reprise ou nouvel essai
  (erreur en rouge).
- Cœur : `Download` porte `title`, `year`, `season`, `episode`, `media_type`,
  `poster_url`, `resolution`, `dynamic_range` et `completed_at`
  (`completion_on` de qBittorrent). Les demandes servant au titre et à
  l'affiche sont relues au plus toutes les 10 minutes (une minute si une
  demande inconnue apparaît), pas à chaque relecture de la liste ; si elles
  ne se lisent pas, la liste s'affiche quand même.

## [0.24.0] - 2026-12-02

### Ajouté

- **« Vu »** pour les comptes libres : « Marquer comme vu » sur la fiche et
  sur chaque titre à voir de la watchlist. Le titre passe dans la section
  **« Déjà vus »** de la watchlist (« Remettre à voir » sur sa fiche), nourrit
  l'IA comme un titre vu sur Plex et n'est plus proposé.
- **Notifications des comptes libres** : un titre à voir de la watchlist
  arrive en streaming en France (« Maintenant en streaming sur … »), une série
  suivie sort une nouvelle saison (« La saison … est sortie »). Tâche horaire
  du Worker (`alerts.ts`), même sans réglages de l'administrateur. La
  permission est demandée au premier titre ajouté.
- Migration `0015_vus_et_alertes.sql` : `watchlist_items.watched_at` et
  `title_alerts` (dernier état connu des titres suivis). Aucune donnée effacée.

### Modifié

- `GET /v1/watchlist` ne rend les titres vus qu'avec `?watched=1` ; `PUT`
  accepte `watched` (absent : inchangé ; refusé en mode Plex).
- Réglages : la carte des notifications s'affiche aussi pour un compte libre.
  Le canal de notification Android s'appelle « Votre watchlist ».
- iPhone : « L'IA n'a rien trouvé » à la place de « Claude n'a rien trouvé »
  dans la recherche, comme sur Android.

## [0.23.0] - 2026-12-02

### Ajouté

- **« Où regarder »** sur la fiche d'un film ou d'une série, pour les comptes
  libres : plateformes en France avec un abonnement, gratuites (avec ou sans
  publicité), en location ou à l'achat, d'après JustWatch (via TMDB). Sans
  offre : « Pas disponible en streaming en France pour le moment. »
- Découvrir, watchlist vide : une carte explique comment recevoir des
  suggestions.
- **Mise à jour obligatoire** : `/v1/config` donne la version minimale de
  l'app (`min_app_version`) ; en dessous, seul l'écran « Mise à jour
  nécessaire » s'affiche.
- **Contact** (adresse `PRIVACY_CONTACT`, donnée par `/v1/config`) : bouton
  « Nous contacter » dans les Réglages, « Nous écrire » sur l'écran du compte
  suspendu, envoi du rapport de plantage par e-mail (Android).
- Accès (APK admin) : recherche d'un compte par nom ou adresse, sans tenir
  compte de la casse ni des accents (`GET /v1/admin/members?q=`).
- Migration `0014_remise_a_zero.sql` : **remise à zéro** avant l'ouverture au
  public. Tous les comptes sauf l'administrateur, toutes les watchlists et
  demandes sont effacés ; les réglages de l'administrateur restent. Le cercle
  se reconnecte et l'administrateur l'associe de nouveau.

### Modifié

- Stats (APK admin) : le cercle compte à part les membres associés et les
  comptes libres.
- L'accord pour « Choisi pour toi » n'est demandé à un compte libre qu'après
  son premier ajout à la watchlist.
- L'écran d'attente devient « Compte suspendu » : il ne sert plus qu'aux
  comptes bloqués. La carte du premier administrateur passe dans les Réglages
  de l'APK admin.

### Corrigé

- Un compte libre ne voit plus jamais « Sur Plex », « Arrivé récemment » ni
  l'état « Demandé » : la bibliothèque Plex et les ajouts récents étaient
  gardés par appareil et restaient après un changement de compte, et l'app
  supposait un compte en mode Plex tant que le profil n'était pas lu.
- Changer de compte ou de mode recrée les écrans (Découvrir, watchlist, fiches
  ouvertes) : plus rien de l'ancien compte ne reste affiché ni en mémoire.
- Une coupure de réseau ne fait plus disparaître l'écran de mise à jour ni les
  boutons de contact : le cœur garde les derniers réglages lus.

### Supprimé

- L'état « en attente » d'un compte et la notification « accès validé » : un
  compte est actif ou bloqué.

## [0.22.0] - 2026-12-01

### Ajouté

- **App ouverte à tous** : tout nouveau compte est actif tout de suite, en
  compte libre (Découvrir, « Choisi pour toi » tiré de la watchlist, recherche
  avec l'IA, watchlist personnelle ; rien de Plex). L'administrateur associe
  les comptes de son cercle (mode Plex) depuis l'onglet Accès : leur
  watchlist devient des demandes, comme avant. Dissocier remet la watchlist
  en personnel.
- Migration `0013_ouverte_a_tous.sql` : comptes actifs associés, comptes en
  attente activés, titres gardés dans la watchlist même sans demande.

### Modifié

- Accès (APK admin) : sections « Mode Plex » et « Comptes libres », boutons
  Associer, Dissocier, Bloquer et Débloquer ; plus de validation à l'entrée.
- L'accord pour « Choisi pour toi » est proposé à tous ; les notifications ne
  sont demandées qu'aux comptes associés.
- Accueil, suppression du compte et politique de confidentialité : textes de
  l'app ouverte à tous.

## [0.21.0] - 2026-12-01

### Ajouté

- Espace admin : onglet **Stats**. En haut, l'état des services (Plex,
  qBittorrent, sources, Claude, tâche horaire du serveur), puis les demandes
  sur 30 jours ou depuis le début (ajoutées, arrivées sur Plex, délai médian,
  films et séries, refusées), les titres les plus suivis, la file d'attente,
  le cercle (membres actifs sur 7 et 30 jours, Android et iPhone) et le coût
  estimé de Claude du mois, par usage. Le Worker le calcule à la demande
  (`GET /v1/admin/stats`) avec ce qu'il garde déjà ; le cœur le lit avec
  tolérance. qBittorrent est testé depuis le téléphone à part, pour qu'un
  qBittorrent injoignable ne retarde pas le reste de l'écran.
- Notification à l'administrateur quand Plex ou les sources ne répondent plus
  depuis 2 heures, ou quand Claude refuse la clé d'API : une seule par panne.
- Le Worker compte les jetons de chaque réponse de Claude (recommandation,
  « Choisi pour toi », recherche avec l'IA) et note la date d'arrivée sur
  Plex des demandes (migration `0012`).

## [0.20.3] - 2026-11-30

### Modifié

- Accueil (Android et iPhone) : les textes ne parlent plus de Plex, de
  serveur ni de demandes ; l'app y est présentée comme réservée aux
  personnes invitées.

### Ajouté

- Captures des fiches Google Play et App Store : Découvrir avec « Choisi
  pour toi » par l'IA, fiche d'une série, recherche avec l'IA, et accueil
  sur Android. Rien de Plex, aucun état de
  demande, aucun écran admin : `StoreScreenshots` (Android, 1242 × 2484,
  thème clair) et `StoreScreenshotTests` (iPhone 6,9 pouces, sans barre
  d'état), lancées à la main par la CI, qui les écrit en pleine taille dans
  le journal. Vrais titres ; la CI télécharge leurs affiches par l'API TMDB
  (secret `TMDB_API_KEY`, envoyé par hey-kit ; titres dans
  `tools/store-images/tmdb.txt`), sinon affiches inventées.

## [0.20.2] - 2026-12-01

### Modifié

- La pastille « En attente » ne vaut plus que pour ses propres demandes,
  comme avant la 0.19.0 : la voir sur les demandes des autres dissuadait
  d'ajouter le titre à sa watchlist, et donc d'être prévenu de son arrivée
  sur Plex. `GET /v1/library` ne rend plus `waiting`, le cœur ne marque plus
  les titres attendus. Les pastilles du carrousel restent.

## [0.20.1] - 2026-12-01

### Modifié

- iPhone : la barre d'onglets, réduite en faisant défiler vers le bas, se
  redéploie dès qu'on remonte un peu (Découvrir, Watchlist, Réglages,
  Recherche, genres), au lieu d'attendre le haut de la liste. On reste sur la
  barre du système (`tabBarMinimizeBehavior`). Android n'a pas changé : sa
  barre d'onglets ne se masque pas.

## [0.20.0] - 2026-12-01

### Ajouté

- Espace admin, Accès : la fiche d'un compte dit aussi avec quoi la personne
  se connecte (Apple, Google), sa dernière visite, ses appareils inscrits aux
  notifications, sa watchlist (titres, sur Plex, en attente) et l'état de
  « Choisi pour toi ». Le Worker l'ajoute à `GET /v1/admin/members` (des
  nombres et des dates, jamais les titres) ; le cœur le lit avec tolérance.
- Espace admin : une fenêtre « Envoyé à qBittorrent » confirme l'envoi d'une
  release (la carte d'action, en haut de la fiche, était souvent hors écran).
- Icône rouge pour l'app HeyWatchlist Admin (même dessin).

### Modifié

- « Choisi pour toi » (ou « Pour toi ») s'affiche tout de suite à l'ouverture
  de Découvrir, comme les autres rangées : le cœur garde la dernière lue sur
  l'appareil, au nom du compte connecté (`Catalog::cached_for_you`). Android
  et iPhone.
- Découvrir ne remplace plus sous les yeux ce qui vient de l'appareil : la
  copie gardée reste affichée, la lecture du serveur la met à jour pour la
  prochaine ouverture. Tirer pour rafraîchir affiche la lecture.
- Espace admin, Suivi : deux sections, « En cours » (les erreurs et blocages
  d'abord) et « Terminés » ; une ligne d'état avec le pourcentage, des
  détails courts, et pour un téléchargement fini seulement « Supprimer ».
- Réglages (app Admin) : l'entrée de l'espace admin n'est plus qu'un bouton,
  sans titre ni description.

## [0.19.0] - 2026-12-01

### Ajouté

- Pastille « En attente » partagée avec tout le cercle : un titre demandé par
  n'importe qui (demande ni disponible ni refusée) la porte chez tout le monde.
  Le Worker l'ajoute à `GET /v1/library` (`waiting`, titres seulement, jamais
  qui les a demandés) ; le cœur marque `waiting` sur chaque titre.
- Pastilles « Sur Plex » et « En attente » aussi sur le carrousel de
  Découvrir (Android et iPhone).

### Corrigé

- « Choisi pour toi » faisait sauter Découvrir à l'ouverture : les autres
  rangées s'affichent depuis l'appareil, puis elle s'insérait au-dessus. Sa
  place est maintenant réservée (affiches et nom en attente) jusqu'à sa
  première lecture.

### Modifié

- Espace admin, Accès : plus de texte d'explication sous « Accepter une
  adresse d'avance ».

## [0.18.4] - 2026-12-01

### Modifié

- Android, conventions du système : retour prédictif (pendant le geste
  retour, l'écran précédent apparaît en suivant le doigt) ; appui long sur une
  affiche pour l'ajouter à la watchlist (film pas encore sur Plex) ou l'en
  retirer, comme sur iPhone ; politique de confidentialité ouverte dans un
  onglet Custom Tabs, sans quitter l'app ; le retour depuis Watchlist ou
  Réglages revient à Découvrir avant de quitter l'app ; retour haptique quand
  un titre entre dans la watchlist ou en sort.

## [0.18.3] - 2026-12-01

### Corrigé

- iPhone, d'après la première capture de la 0.18.2 en thème clair : le titre
  du carrousel repose de nouveau sur un dégradé sombre avec un texte clair,
  comme sur Android (il passait sur un voile clair, l'image semblait délavée).
  Point actif du carrousel en bleu ; pastilles de genre, cartes et filets avec
  le verre blanc et le filet d'Android. Le grand titre et la typographie
  restent ceux d'iOS.

### Ajouté

- iPhone, finitions natives : appui long sur une affiche pour l'aperçu et les
  raccourcis « Ajouter à ma watchlist » (films) ou « Retirer de ma watchlist » ;
  retour haptique à l'ajout, au retrait et quand la watchlist échoue.

## [0.18.2] - 2026-12-01

L'iPhone s'aligne sur Android, qui sert désormais de référence, avec les
composants natifs d'iOS (Liquid Glass, barre d'onglets du système, zoom vers la
fiche, feuilles). Android ne change pas.

### Ajouté

- iPhone : l'accueil et l'écran d'attente ont enfin le mur d'affiches en
  tendance qui défile lentement derrière le verre, comme sur Android (il
  n'avait jamais été fait sur iPhone). Sans réseau, le mur est dessiné ; avec
  « Réduire les animations », il reste fixe. Le contenu est posé en bas de
  l'écran, comme sur Android. Android ne change pas.
- iPhone : l'accueil reprend le contenu d'Android (accroche, trois atouts, note
  sur l'accès) et l'attente sa pastille horloge qui respire et ses trois
  étapes. Android devient la référence de l'iPhone, avec les composants natifs
  d'iOS (bouton Apple, Liquid Glass).

### Modifié

- iPhone : l'app suit le thème clair ou sombre du téléphone, comme Android,
  avec les mêmes couleurs (jetons de `HeyTheme.kt` repris en couleurs
  dynamiques) et le même fond à deux halos. Le bouton Apple passe en noir en
  thème clair. Avant, l'iPhone restait toujours en sombre.
- iPhone, Découvrir, Recherche et fiche alignés sur Android : une rangée
  vide disparaît, le carrousel montre la note et allonge le point de la page
  affichée, les légendes suivent Android (date de sortie pour « À venir »,
  type et année pour les tendances, année ailleurs). La recherche affiche une
  liste (affiche, nom, note, début du synopsis) au lieu d'une grille. La fiche
  prend l'affiche très floutée en fond, et le fond d'écran du titre s'y efface.
- iPhone, Watchlist et Réglages alignés sur Android : l'état d'une demande est
  une pastille avec icône et teinte (demandée, en cours, disponible, refusée),
  la watchlist vide montre une icône, un échec s'affiche en message bref au
  lieu d'une alerte, Réglages montre la pastille à l'initiale et place « Choisi
  pour toi » avant les notifications.

## [0.18.0] - 2026-12-01

### Modifié

- Découvrir s'ouvre tout de suite (iPhone et Android) : les rangées, les genres
  et « Arrivé récemment sur Plex » s'affichent d'abord tels que l'appareil les
  a gardés de la dernière fois, puis la lecture du serveur les met à jour, sans
  squelette. Avant, l'app attendait le serveur dès que la copie avait plus de
  5 minutes. « Pour toi » n'est jamais gardé sur l'appareil et arrive comme
  avant. Tirer pour rafraîchir ne change pas.
- Cœur : les réponses du serveur sont demandées compressées (gzip, brotli) et
  toutes les lectures passent par une seule connexion (HTTP/2) au lieu d'une
  connexion par lecture. Moins de données et un lancement plus rapide, sans
  changement à l'écran.

## [0.17.7] - 2026-11-30

### Modifié

- Une seule icône partout : le signet de verre avec ▶. L'icône iPhone (signet
  blanc sans ▶) est redessinée comme celle d'Android, et l'écran d'accueil
  affiche l'icône de l'app au lieu d'un carré dégradé. Le signet est un peu
  réduit pour ne plus toucher le bord des icônes rondes sur Android.
- Titre de l'accueil (iPhone et Android) : l'icône à gauche du nom, « Hey »
  dans le bleu de l'icône et « Watchlist » dans la couleur du texte, en
  Plus Jakarta Sans ExtraBold (police du studio, licence OFL, jointe aux
  deux apps).
## [0.17.6] - 2026-11-30

### Ajouté

- Android : un refus de Google à la connexion est envoyé à Crashlytics comme
  erreur non fatale (type et message des services Google, sans jeton ni
  adresse). L'écran ne change pas ; on peut enfin lire la vraie cause d'un
  échec, par exemple sur la version Google Play.

## [0.17.3] - 2026-11-30

### Ajouté

- Android : l'AAB de publication contient la table des symboles du cœur Rust
  (`debugSymbolLevel = "SYMBOL_TABLE"`). Google Play n'avertit plus de
  l'absence de symboles et nomme les fonctions natives dans les plantages.

## [0.17.2] - 2026-11-30

### Modifié

- « Choisi pour toi » est renouvelé chaque jour au lieu de chaque semaine
  (toujours deux invités au plus par passage horaire). Après un échec de
  Claude, nouvel essai 6 h plus tard. Textes de l'accord, des Réglages, de
  l'espace admin et de la politique de confidentialité mis à jour.

## [0.17.0] - 2026-11-30

Code de démonstration pour les relecteurs d'Apple et de Google.

### Ajouté

- Accueil (iPhone et Android) : lien discret « J'ai un code de démonstration ».
  Le code donné dans les notes de revue ouvre le compte « Démo », déjà
  accepté, sans compte Apple ni Google : Google demandait de vérifier
  l'identité d'un compte de démonstration utilisé sur l'appareil du
  relecteur.
- Worker : route `POST /v1/auth/demo` et secret `DEMO_CODE` (12 caractères au
  moins, sinon fermée, comparé en temps constant). Refuser le compte « Démo »
  dans Accès coupe ses sessions.
- Cœur : `Account::sign_in_with_demo_code`.
- `docs/PUBLICATION.md` : nouvelles notes de revue (texte en anglais) et où
  les coller dans App Store Connect et la Play Console.

## [0.16.4] - 2026-11-29

Relecture complète du code (Worker, cœur, apps).

### Sécurité

- Un accès retiré ne revient plus tout seul : refuser un compte retire aussi
  son adresse des adresses acceptées d'avance. Sinon la personne supprimait
  son compte, se reconnectait, et était acceptée d'office.
- Un compte dont l'accès a été retiré ne reçoit plus de notification.
- Le Worker ne suit plus les redirections quand il appelle Plex ou une
  source, comme le cœur : le jeton Plex ne peut pas partir vers une autre
  adresse.

### Corrigé

- Clé Anthropic refusée : la recherche automatique s'arrête vraiment. Elle
  rappelait les sources et Claude toutes les heures, pour rien, jusqu'au
  nouvel enregistrement des réglages.
- Une source dont un nom de release contient une entité numérique invalide
  n'est plus comptée en échec : le nom est gardé tel quel.
- L'app ne déconnecte plus quelqu'un quand un portail Wi-Fi ou un proxy
  répond « 401 » à la place du serveur : seul le Worker met fin à une session.

## [0.16.3] - 2026-11-29

### Corrigé

- La fiche d'un titre sautait et clignotait en se chargeant. Elle se mettait
  en page trois fois (aperçu, fiche, puis lien Plex), et chaque fois des
  éléments apparaissaient au-dessus du reste (genres, bande-annonce, bouton
  Plex) ; ses images étaient rechargées en plus grand, avec un nouveau fondu
  (un fond vide sur iPhone). Désormais la fiche et le lien Plex arrivent
  ensemble, la place des genres et des boutons est gardée pendant le
  chargement, et les images de la liste restent jusqu'au bout.

### Modifié

- Libellé « Sur Plex » à côté de la bande-annonce.
- Rechercher : « Proposés par l'IA ».
- Mention TMDB : « Informations et affiches fournies par TMDB. »
- Réglages : « Choisi pour toi » sur une rangée, avec une phrase simple qui
  parle d'IA ; la demande d'accord dit qu'un service d'IA reçoit la liste.

## [0.16.2] - 2026-11-29

### Modifié

- « Ouvrir dans Plex » remplace « Disponible sur Plex » et se place à droite
  de la bande-annonce. Sur Android, il ouvre d'abord l'app Plex (lien `plex:`),
  puis le navigateur si l'app n'est pas là. Worker : `app_url` dans
  `GET /v1/library/link`.
- Réglages : le rôle (administrateur, invité) n'est plus affiché.
- Mention TMDB reformulée, plus chaleureuse.
- Rechercher : légende « Proposé par l'IA ».
- Accès (APK admin) : un compte par ligne ; la ligne ouvre sa feuille.

## [0.16.1] - 2026-11-29

### Corrigé

- « Ouvrir dans Plex » n'apparaissait qu'après la lecture suivante de la
  bibliothèque (toutes les 6 h) : sans identifiant du serveur gardé, le Worker
  le lit tout de suite chez Plex, puis le garde.

## [0.16.0] - 2026-11-29

### Ajouté

- Rechercher (Android et iPhone) : bouton « Demander à l'IA ». La phrase saisie
  (et elle seule) part chez Claude avec la clé de l'administrateur, qui propose
  jusqu'à 12 titres retrouvés sur TMDB. 20 recherches par personne et par
  24 h. Worker : `POST /v1/discover/ask`.
- Fiche d'un titre sur Plex : bouton « Ouvrir dans Plex » (app Plex si elle
  prend le lien, sinon le navigateur). Worker : `GET /v1/library/link`, qui
  retient l'identifiant du serveur Plex à chaque lecture de la bibliothèque.
- Pastille « En attente » sur l'affiche d'un titre demandé.
- Réglages : adresse e-mail du compte et compte Plex relié.
- Demande d'accord « Choisi pour toi » ouverte d'elle-même dès que le compte
  est relié à Plex, jusqu'à une réponse ; le profil est relu au retour dans
  l'app. Migration `0011_lien_plex_recherche_ia.sql`.
- Choix des saisons (Android) : passage animé.

### Modifié

- Textes « Choisi pour toi » et mention TMDB raccourcis.
- Serveurs (APK admin) : « Notifications Plex » tient sur une ligne ; adresses
  et réglages dans une feuille.
- Le code administrateur n'apparaît plus une fois un administrateur créé
  (Worker : `GET /v1/auth/bootstrap`).

### Corrigé

- Une source retirée dans Serveurs est aussitôt enregistrée : elle ne revient
  plus à la synchronisation suivante.

## [0.15.0] - 2026-11-29

### Ajouté

- Accès (APK admin) : chaque compte accepté peut être relié à un compte du
  serveur Plex, choisi dans la liste. Un compte Plex ne sert qu'à une personne.
- Le Worker lit l'historique Plex des comptes reliés après chaque lecture de la
  bibliothèque. Sans IA, pour tout compte relié : les titres déjà vus (ou
  commencés) sortent de « Pour toi », et les derniers titres vus servent de
  point de départ avec la watchlist.
- Réglages (Android et iPhone) : carte « Choisi pour toi » pour les comptes
  reliés, qui demande l'accord avant tout envoi à Claude. Le retirer efface les
  choix gardés.
- Découvrir : avec l'accord, Claude choisit chaque semaine 15 titres au plus ;
  la rangée s'intitule alors « Choisi pour toi » (affiches seules). Sinon, ou
  si Claude échoue, les recommandations de TMDB comme avant.
- Worker : `PUT /v1/me/ai-consent`, `GET /v1/admin/plex/accounts`,
  `PUT` et `DELETE /v1/admin/members/<id>/plex` ; `GET /v1/discover/for-you`
  rend aussi `source` ; migration `0010_historique_plex.sql`.
- Politique de confidentialité : historique Plex et envoi à Anthropic.

### Corrigé

- « Pour toi » n'est plus gardée sur l'appareil : après un changement de
  compte, la rangée de l'ancien compte ne peut plus s'afficher, et un accord
  donné ou un ajout à la watchlist se voit au rafraîchissement suivant.

### À savoir

- Les réponses de Plex pour les comptes et l'historique n'ont pas pu être
  vérifiées sur un vrai serveur : à confirmer sur celui du propriétaire.

## [0.14.0] - 2026-11-29

### Ajouté

- Badge « Sur Plex » sur l'affiche des titres déjà présents sur Plex, partout
  où une affiche apparaît en liste (Découvrir, genres, recherche, fiche).
- Fiche d'un film déjà sur Plex : « Disponible sur Plex » remplace le bouton
  d'ajout à la watchlist. Une série garde son bouton : elle est sur Plex dès
  son premier épisode, et on peut vouloir d'autres saisons.
- Découvrir : rangée « Pour toi », calculée sans IA à partir des cinq derniers
  ajouts de la watchlist et des recommandations de TMDB (jamais un titre déjà
  dans la watchlist). Elle n'apparaît pas tant qu'elle est vide.
- Découvrir : rangée « Arrivé récemment sur Plex » (les 20 derniers ajouts).
- Fiche d'un film d'une saga : rangée « De la même saga », par date de sortie.
- Worker : `GET /v1/library`, `GET /v1/library/recent` et
  `GET /v1/discover/for-you` ; migration `0009_decouverte.sql` (date d'ajout
  sur Plex).

### Modifié

- « Titres similaires » : les recommandations de TMDB d'abord, complétées par
  les titres similaires seulement s'il y en a moins de 10. Les titres sans
  affiche ou avec moins de 50 votes sont écartés, 20 titres au plus, ceux déjà
  sur Plex en premier.
- Worker : la lecture complète de Plex (toutes les 6 h) note la date d'ajout de
  chaque titre et oublie ceux qui ont été retirés de Plex.

## [0.13.9] - 2026-11-29

### Corrigé

- Android : le fond du titre ne clignote plus à l'ouverture d'une fiche. Quand
  la grande image arrive pendant le fondu de l'aperçu, l'aperçu reste dessous
  au lieu de laisser un trou.

### Modifié

- Android : le bouton de bande-annonce affiche « Bande-annonce » au lieu d'un
  rond ▶ seul. Il partage la rangée à parts égales avec « + Watchlist ».

## [0.13.8] - 2026-11-29

### Modifié

- Android : transition entre écrans en fondu enchaîné. L'écran quitté s'efface
  vite en glissant un peu, puis le nouveau apparaît en glissant de l'autre côté
  (300 ms en tout). Les deux ne se superposent jamais, et le glissement sur
  toute la largeur de la 0.13.7, qui clignotait, disparaît.

## [0.13.7] - 2026-11-29

### Modifié

- Android : plus de surimpression entre deux écrans. L'écran qu'on ouvre
  (recherche, genre, fiche) arrive en glissant depuis la droite, opaque, et
  recouvre le précédent ; au retour il repart vers la droite. Avant, les deux
  écrans se voyaient l'un à travers l'autre pendant le fondu.
- Android : la page d'un genre suit le reste de l'app. Grand titre et choix
  Films / Séries en tête de la grille, qui défilent avec elle ; seul le bouton
  retour flotte, sur le même fondu de verre en haut et en bas.

## [0.13.6] - 2026-11-29

### Modifié

- Android, fiche : « Ajouter à ma watchlist » passe à droite de la
  bande-annonce, sur la même ligne (la bande-annonce y devient un rond ▶, les
  deux libellés ne tenant pas côte à côte). Une fois le titre dans la
  watchlist, « Bande-annonce » s'affiche en pleine largeur sous l'encart.
- Android : même fondu de verre en haut et en bas sur tous les écrans. La fiche
  ne reprend plus le titre dans la barre du haut au défilement, et le bas de la
  fiche s'efface aussi en fondu.

## [0.13.5] - 2026-11-29

### Modifié

- Sous les affiches, l'année suit directement le titre ; la place réservée pour
  un titre court reste en bas, plus entre le titre et l'année. Même chose pour
  le nom et le rôle dans la distribution. La rangée ne saute toujours pas
  (Android et iPhone).
- Android : en faisant défiler un onglet, la barre du haut ne répète plus son
  nom (déjà dans la barre d'onglets). Il ne reste qu'un fondu de verre sous la
  barre d'état, et la loupe sur Découvrir. Le contenu s'efface aussi en fondu
  vers la barre d'onglets, en bas.
- Fiche : « Bande-annonce » devient un bouton de verre neutre à la largeur de
  son texte, plus discret (Android et iPhone).
- Android : l'encart « Dans ma watchlist » de la fiche tient sur une ligne,
  avec l'état de la demande à gauche et « Retirer » en lien rouge à droite, au
  lieu d'un grand bloc à moitié vide.

## [0.13.4] - 2026-11-28

Retours de Loïc sur la 0.13.2.

### Modifié

- Android : boutons en pastille de verre, de la même famille que la barre
  d'onglets. Le bouton principal (« Ajouter à ma watchlist », « Valider ») est
  un verre bleu lumineux, avec reflet et halo ; « Bande-annonce » passe en
  verre légèrement bleuté, en retrait ; les autres restent en verre neutre.
- Android : en-tête des onglets revu. Grand titre identique sur Découvrir,
  Watchlist et Réglages (même marge, même taille, sous-titre estompé) ; la
  barre flottante reprend le titre en petit, centré, et son verre s'efface en
  dégradé sous la barre au lieu de s'arrêter sur un trait.
- Android : un seul « Rechercher » en haut de Découvrir. Le bouton loupe de la
  barre n'apparaît qu'une fois le champ de recherche passé sous la barre.
- Android : les affiches ne font plus « sauter » la rangée quand un titre tient
  sur deux lignes : la légende sous l'affiche a toujours la même hauteur (deux
  lignes de titre, une de légende), squelettes compris. Même correction sur
  iPhone (`lineLimit(2, reservesSpace: true)`).
- Fiche : la rangée de la distribution ne saute plus non plus : nom et rôle
  réservent toujours deux lignes (Android et iPhone).
- Découvrir : le carrousel des grosses affiches défile seul toutes les 5 s,
  s'arrête dès qu'on le touche et reste immobile avec les animations système
  coupées (Android et iPhone).
- Android : à l'ouverture de l'app (et après la connexion), l'écran se lève
  doucement du bas en apparaissant, avec un très léger zoom, au lieu d'un simple
  fondu. Sans animations système, il apparaît tout de suite. Le lancement n'affiche
  aucune icône : le fond de l'app s'efface en fondu pendant que l'écran se lève.
- iPhone : l'onglet Rechercher n'affiche plus « Rechercher » deux fois (titre
  de l'écran et message d'attente).

## [0.13.3] - 2026-11-28

### Modifié

- Découvrir (rangées, grandes images, genres) et les titres similaires d'une
  fiche ne montrent plus que les titres en langue d'origine européenne
  (anglais compris) et l'animation japonaise : ce qui vient d'Asie hors
  animés, presque jamais disponible en français, n'y est plus proposé. La
  recherche reste complète. Une page entièrement écartée est sautée, le
  défilement continue.

## [0.13.2] - 2026-11-28

Corrections d'interface demandées par Loïc.

### Modifié

- Android : barres du haut et d'onglets flottantes, en verre dépoli, au-dessus
  du contenu qui défile dessous (bord à bord) et le floutent. Au repos, la barre
  du haut est transparente ; elle prend son verre et le titre en petit dès que
  le contenu passe dessous. Recherche, genres et fiche ont aussi leur en-tête
  flottant.
- Fiche d'un titre : le fond du titre se fond dans la fiche par un dégradé en
  courbe douce, sans ligne au bas de l'image (Android et iPhone).
- Boutons accentués : aplat bleu plus profond et texte blanc lisible en clair
  comme en sombre, état enfoncé assombri, état inactif neutre (Android).

### Corrigé

- Clignotements : une affiche déjà chargée s'affiche sans refaire son fondu
  (défilement, changement d'onglet, retour d'une fiche), sur Android et iPhone ;
  ouvrir ou quitter une fiche ne passe plus par un écran vide ; le changement
  d'onglet n'enchaîne plus deux fondus.
- L'année sous chaque affiche n'est plus rognée par le coin arrondi.

### Retiré

- « Où regarder » : la fiche ne propose plus les plateformes de streaming (le
  Worker ne les demande plus à TMDB).
- Le bouton « Envoyer une notification d'essai » de Réglages, et sa route
  `POST /v1/notifications/test`.
- Les épisodes spéciaux (saison 0) ne sont plus proposés dans le choix des
  saisons d'une série.

## [0.13.1] - 2026-11-28

Corrections de l'audit du cœur du 2026-11-28 (points 1 à 9).

### Corrigé

- Plex : un titre arrivé sur Plex avant d'être demandé passe bien
  « disponible » à la lecture de la bibliothèque (l'arrivée « déjà vue »
  n'empêche plus que la notification). Une demande remise en attente à la main
  depuis « disponible » n'y repasse pas toute seule.
- Recherche automatique : un échec de Claude sur une demande ne bloque plus
  les suivantes ; le passage ne s'arrête qu'après deux échecs de suite ou une
  clé refusée.
- « À traiter » : une demande dont la recherche n'a pas pu se faire (Claude en
  échec, toutes les sources en échec depuis Cloudflare, clé Anthropic refusée)
  y apparaît, au lieu d'attendre l'alerte des 3 semaines.
- Des règles changées font rejuger par Claude les releases déjà écartées.
- Séries : Claude reçoit les saisons voulues (ou « toutes ») ; quand elles
  changent, la release trouvée est oubliée et la recherche reprend.
- Recommandation : l'app attend la réponse 90 s (20 s avant) ; le Worker laisse
  à Claude deux essais de 40 s.
- Catégorie retenue à l'envoi : une seule règle pour l'envoi et les réglages.
  Une sous-catégorie (`Films/4K`) ou un nom avec un point est maintenant
  retenu ; `..` et les segments vides sont refusés.
- Watchlist : un changement qui reçoit une réponse imprévue (limitation,
  intermédiaire) reste en file au lieu d'être abandonné, sans bloquer les
  suivants.

### Modifié

- Recherche automatique : les essais sans résultat s'espacent (6 h, puis 24 h
  après 4 essais, puis 3 jours après 8) pour ménager les sources.
- Migration `0008_recherche_fiable.sql`.

## [0.13.0] - 2026-11-28

Demandes de Loïc sur l'APK admin.

### Ajouté

- Serveurs, section Données : « Vider les demandes », après confirmation.
  Efface toutes les demandes, les watchlists qui s'y rattachent et les traces
  de notification (`POST /v1/admin/requests/clear`, `{"confirm": true}`). Les
  comptes, les accès, les réglages et la bibliothèque Plex ne sont pas touchés.

### Modifié

- Envoi d'une release : la catégorie choisie devient celle présélectionnée au
  prochain envoi du même type (retenue par le cœur dans les réglages).
- Serveurs : « Catégories et filtres » disparaît. Les deux champs de catégorie
  sont retirés ; « Termes exclus » passe dans la section Recherche.

## [0.12.0] - 2026-11-28

Retours de Loïc sur l'APK admin.

### Ajouté

- Envoi d'une release : la catégorie se choisit parmi celles qui existent déjà
  dans qBittorrent (`GET /api/v2/torrents/categories`). Celle de Serveurs pour
  le type (film ou série) est présélectionnée ; si qBittorrent n'en a aucune,
  elle est créée à l'envoi.
- Serveurs : section Plex, avec l'état du lien (dernier appel reçu) et
  l'adresse des webhooks, déplacée depuis Réglages.
- Claude (API Anthropic, modèle `claude-opus-5-5`) : après une recherche,
  la release qui respecte le mieux les règles de l'administrateur passe en
  tête avec une raison courte. Un appel par recherche ; l'envoi reste manuel.
  Clé d'API et règles (une phrase libre) dans Serveurs, chiffrées avec les
  autres réglages.
- Recherche automatique par le Worker (déclencheur horaire) : chaque demande
  en attente est cherchée au plus toutes les 6 h (8 par passage), les films
  pas encore sortis attendent leur date. Une demande n'est « À traiter »
  qu'une fois qu'une release convient ; les invités voient toujours
  « Demandé ». Sans changement des résultats, Claude n'est pas rappelé.
- Une notification à l'administrateur quand une demande reste 3 semaines
  sans release convenable (une fois par demande).
- Serveurs : les sources qui échouent depuis Cloudflare sont signalées ;
  elles restent cherchables depuis le téléphone.
- Plex : connexion directe facultative (adresse HTTPS + jeton). Le Worker lit
  la bibliothèque toutes les 6 h et passe « disponible » ce qui y est déjà
  (séries : saisons complètes), avec les push habituelles.
- Migration `0007_recherche_auto.sql`. Dépendance `@anthropic-ai/sdk` 1.14.0
  (backend).

### Modifié

- « Déjà sur Plex » demande une confirmation, et une demande passée
  « disponible » peut être remise en attente (route `reopen` acceptée depuis
  `available`).
- Suivi : les téléchargements portant l'étiquette `heywatchlist` sont listés
  quelle que soit leur catégorie.

## [0.11.0] - 2026-11-28

Deuxième passe sur le design Android, d'après les captures de l'APK admin.

### Modifié

- Android : clair ou sombre selon le réglage du téléphone, sur tous les écrans,
  fiche d'un titre comprise (elle était toujours sombre).
- Android : affichage bord à bord. Les barres système sont transparentes, sans
  le voile gris ou blanc de la barre à trois boutons.
- Serveurs : une ligne par service avec son état (testé seul à l'ouverture),
  et une feuille qui monte du bas pour modifier ses champs, le tester et
  enregistrer. Fini le long formulaire.
- Releases : la qualité en pastilles et les chiffres d'abord, le nom brut en
  petit dessous.
- Boutons : « Retirer » et « Annuler » deviennent des liens discrets ; le bleu
  plein reste à l'action principale. Le choix segmenté (Identifiant / Jeton,
  À traiter / Toutes) est une pastille de verre, plus compacte.
- Champs de saisie plus fins (texte courant au lieu de titre).
- Résultats des tests de connexion et enregistrement : vert franc avec une
  coche, rouge avec une icône d'alerte (au lieu d'un lilas pâle).
- Confirmations admin : feuille en verre qui monte du bas. L'envoi d'une
  release montre la qualité en pastilles, la taille et les sources, puis le nom
  brut, qui se coupe aux points et plus au milieu des mots.
- Écran de connexion : vraies affiches en tendance (route publique
  `GET /v1/posters` du Worker), voile plus marqué sous le titre. Sans réseau,
  le mur dessiné reste.

## [0.10.0] - 2026-11-28

Corrections de la relecture du code du 2026-11-27.

### Ajouté

- APK admin : bouton « Déjà sur Plex » sur une demande, pour un titre arrivé
  avant les webhooks ou une arrivée qu'ils n'ont pas vue (personne n'est
  prévenu). Route `POST /v1/admin/requests/{id}/available`.
- CI Android : l'APK admin signé part par Firebase App Distribution (secrets
  `FIREBASE_DISTRIBUTION_KEY` et `FIREBASE_TESTERS`, posés par hey-kit) au lieu
  d'un artefact téléchargeable par tous.

### Corrigé

- Déconnexions surprises : une réponse de renouvellement perdue (réseau coupé,
  app fermée) ne coupe plus la session ; l'ancien jeton reste accepté 24 h.
  Android écrit la session de façon synchrone.
- Une série ne passe plus « disponible » au premier épisode arrivé sur Plex :
  il faut toutes les saisons voulues, en entier. Une saison absente demandée
  plus tard (nouvelle saison) remet la demande dans la file de l'administrateur.
- L'APK admin de debug n'est plus publié en artefact (dépôt public).
- Le Worker ne garde plus de journal d'appel par requête, qui contenait le
  jeton secret des URL de webhook.

## [0.9.0] - 2026-11-27

Passe de design sur Android, dans le style verre dépoli (pas de Material 3).

### Ajouté

- Accueil et attente : mur d'affiches stylisées qui défile lentement derrière
  le verre (dessiné, aucune image réelle), marque de l'app, trois promesses de
  l'app ; sur l'attente, les étapes de validation et une horloge qui respire.
- Fiche : fond de page tiré de l'affiche, très flouté (calculé une fois, il ne
  défile pas) ; fond du titre en parallaxe qui s'efface dans la page ; affiche
  détourée avec une ombre.
- Pastilles d'état (demandée, en cours, disponible, refusée) avec icône, texte
  et teinte, dans la watchlist, la fiche et l'espace admin. Jetons `success`,
  `warning` et `glassHighlight` dans `HeyTheme`, en sombre et en clair.
- Barre d'onglets flottante à icônes (boussole, marque-page, curseurs) avec une
  pastille qui glisse vers l'onglet choisi ; même barre dans l'espace admin.
- Mouvement : fondu entre l'accueil, l'attente et les onglets, fondu entre
  onglets, écran ouvert qui glisse depuis la droite, éléments touchables qui
  s'enfoncent (ressort), carrousel dont les affiches voisines reculent. Tout se
  fige quand les animations sont supprimées dans l'accessibilité.
- Espace admin : demandes avec initiales des personnes qui suivent, comptes
  avec initiale et état de l'accès.
- Captures d'écran rendues par Robolectric sur la CI (job « Captures d'écran »,
  artefact `captures-android`), avec des données et des images inventées :
  `./gradlew testPublicDebugUnitTest testAdminDebugUnitTest -Pscreenshots`.

### Modifié

- Verre : filet qui s'éclaircit vers le haut (reflet). Bouton principal en
  léger dégradé (texte au moins 4,5:1 partout).
- Watchlist : lignes en cartes translucides et nombre de titres sous le titre.
- Build : les dépendances se téléchargent d'abord par le miroir Google de Maven
  Central, Maven Central restant en secours (il refusait souvent la CI, erreur
  429), y compris pour buildSrc et pour les images d'Android de Robolectric.
- CI : « CI Android » lancé à la main accepte `captures_ref` (captures d'un
  autre commit, pour un avant/après) et écrit les captures dans le journal.

## [0.8.0] - 2026-11-27

Plus de code d'invitation : le lien de l'app sert d'invitation, et chaque
nouveau compte attend que l'administrateur valide son accès.

### Ajouté

- Worker : comptes `pending`, `active` ou `refused` (migration
  `0006_acces.sql`, les comptes existants restent actifs). Un compte en attente
  ou refusé n'a droit qu'à son profil, à la suppression de son compte et à
  l'enregistrement de son appareil ; tout le reste répond `access_pending` ou
  `access_refused`. Notification à l'administrateur à chaque nouvelle demande,
  et à la personne quand elle est acceptée. Routes `/v1/admin/members`
  (accepter, refuser, retirer l'accès) et `/v1/admin/allowed-emails` (adresses
  acceptées d'avance, par exemple le compte de démonstration pour Apple).
  `POST /v1/auth/bootstrap` pour le premier administrateur. Tests Vitest.
- Cœur : `AccessStatus` dans `UserProfile` ; derrière `admin`,
  `Account::claim_admin` et, dans `AdminSpace`, `members`, `approve_member`,
  `refuse_member`, `allowed_emails`, `allow_email`, `remove_allowed_email`.
  Tests `wiremock`.
- Android et iPhone : écran d'attente (vérifier, se déconnecter, retirer sa
  demande), relu au retour dans l'app et à la notification d'acceptation ;
  écran « Accès non accordé ».
- APK admin : onglet Accès (demandes à accepter ou refuser d'un geste,
  comptes dont on peut retirer l'accès, adresses acceptées d'avance) et code
  administrateur sur l'écran d'attente.

### Retiré

- Codes d'invitation : écran de saisie, table `invitations`, routes
  `/v1/invitations` et `/v1/admin/invitations`, erreurs `InvitationRequired` et
  `InvitationInvalid` du cœur.

## [0.7.0] - 2026-11-27

Préparation des stores : App Store en distribution non répertoriée sur
iPhone, test fermé Google Play sur Android (`docs/PUBLICATION.md`).

### Ajouté

- Worker : politique de confidentialité (`GET /confidentialite`) et page de
  suppression du compte (`GET /suppression-du-compte`), en HTML, avec le
  contact `PRIVACY_CONTACT` (facultatif). Tests Vitest.
- Cœur : `privacy_policy_url`, l'adresse de la politique construite depuis
  celle du serveur.
- Réglages, iPhone et Android : bouton « Politique de confidentialité » et
  mention de TMDB.
- CI Android : sur un tag `v*`, ou à la demande, l'AAB public part sur la piste
  « Test fermé » de Google Play (secret `PLAY_SERVICE_ACCOUNT_JSON`), notes de
  version tirées de ce journal. Script Node sans dépendance
  (`.github/scripts/play-upload.mjs`) et ses tests.
- `docs/PUBLICATION.md` : étapes de publication, textes des fiches, réponses
  « Confidentialité de l'app » et « Sécurité des données », notes de revue.

## [0.6.1] - 2026-11-27

### Corrigé

- Android : « Se connecter avec Google » ne reste plus muet après le choix du
  compte. Le refus des services Google (code 16, app non déclarée chez Google)
  affiche « La connexion avec Google n’est pas disponible pour le moment », et
  une fenêtre fermée affiche « Connexion annulée ».
- Android : l'app ne plante plus juste après la connexion. La lecture de la
  version du cœur, pour les Réglages, s'appelait elle-même sans fin
  (`StackOverflowError`).

### Ajouté

- CI Android : les empreintes SHA-1 et SHA-256 du certificat de signature des
  APK admin et public s'affichent dans le résumé du job de release, pour les
  déclarer dans la console Google.
- Android : après un plantage, l'app affiche au lancement suivant le rapport
  (pile de l'exception, ou raison d'arrêt donnée par Android pour un plantage
  natif ou une app figée), à copier. L'app reste en pause tant qu'il est
  affiché. Rien n'est envoyé.
- Android : Firebase Crashlytics (BoM 35.2.0 : `firebase-crashlytics` 21.1.0,
  plugin 3.0.8) dans les deux APK. Les plantages remontent dans la console
  Firebase ; la CI envoie la table R8 pour des piles lisibles. Le plugin
  Google Services (4.6.0) est appliqué quand les réglages Firebase existent.

### Modifié

- Android : une erreur de Firebase en demandant le jeton des notifications ne
  fait plus planter l'app ; les notifications sont simplement coupées.

## [0.6.0] - 2026-11-26

Jalon 6 : notifications « Disponible sur Plex ». Quand un film ou un épisode
demandé arrive sur Plex, chaque personne qui l'attend reçoit une notification
sur iPhone (APNs) ou Android (FCM).

### Ajouté

- Worker : webhooks `POST /v1/hooks/plex/<jeton>` (Plex Pass, `library.new`)
  et `POST /v1/hooks/tautulli/<jeton>` (secours), URL secrète créée et
  régénérée par l'administrateur (`/v1/notifications/webhook`), dédoublonnage
  entre les deux sources, épisodes d'une même saison regroupés sur 6 heures,
  série retrouvée par TMDB (`find`) depuis les identifiants d'un épisode.
  Passage de la demande en `available`, table `library`, push aux personnes
  qui attendent ce titre (et cette saison). Migration `0004_notifications.sql`
  (`devices`, `library`, `notified`, `webhook_tokens`). Tests Vitest.
- Worker : envoi APNs (jeton ES256) et FCM HTTP v1 (compte de service), jetons
  d'appareil enregistrés par session (`PUT`/`DELETE /v1/devices`), jetons
  périmés oubliés, push d'essai (`POST /v1/notifications/test`). Nouveaux
  secrets `APNS_KEY_ID` et `APNS_PRIVATE_KEY`, posés par l'étape 7/7 de
  `configurer-backend.mjs`.
- Cœur : `register_push_device`, `unregister_push_device`, `send_test_push` ;
  `webhook_status` et `regenerate_webhook` derrière `admin`. Tests `wiremock`.
- Android : Firebase Messaging, initialisé sans le plugin Google Services
  (valeurs de `google-services.json` lues à la compilation, secret
  `GOOGLE_SERVICES_JSON`) ; permission demandée après la connexion, canal
  « Disponible sur Plex », carte Notifications dans Réglages (notification
  d'essai). APK admin : carte « Notifications Plex » avec les URL à copier.
- iPhone : APNs, permission demandée après la connexion, notifications
  affichées app ouverte, carte Notifications dans Réglages. La CI ajoute la
  capacité « Notifications push » à l'identifiant d'app.

## [0.5.0] - 2026-11-26

Jalon 5 : l'espace admin, dans l'APK admin seulement. L'administrateur voit
toutes les demandes, cherche dans ses sources Torznab (Prowlarr), choisit une
release notée et l'envoie à son qBittorrent ; il peut refuser avec un motif,
suivre les téléchargements, régler ses serveurs et gérer les invitations.

### Ajouté

- Worker : routes `/v1/admin/requests` (liste, `start`, `refuse`, `reopen`),
  `/v1/admin/settings` (réglages chiffrés, AES-256-GCM) et
  `/v1/admin/invitations` (liste, révocation) ; erreur `conflict` (409) ;
  migration `0005_admin.sql`. Tests Vitest.
- Cœur, fonctionnalité `admin` : objet `AdminSpace`, recherche Torznab en
  parallèle (6 s par source, repli sur la recherche simple, résultats au fil
  de l'eau), lecture des noms de release, tri des releases francophones,
  client qBittorrent v4 et v5. Tests `wiremock` et jeu de cas de tri.
- Android, édition admin : `AdminActivity` (Demandes, fiche, Suivi, Serveurs,
  Invitations), tests des ViewModels dans `src/testAdmin/`, lancés par la CI.
- `configurer-backend.mjs` pose le secret `CREDENTIALS_KEY`.

### Modifié

- Android : la création d'invitations passe de Réglages à l'espace admin ;
  `KeystoreSessionStore` accepte un fichier et une clé propres ;
  `HeyTextField` peut masquer sa saisie.

## [0.4.0] - 2026-11-26

Jalon 4 : la watchlist. Depuis la fiche d'un film ou d'une série, on l'ajoute
à sa watchlist, ce qui crée la demande ou rattache la personne à celle qui
existe déjà. L'onglet Watchlist montre l'état de chaque demande (demandée, en
cours, disponible, refusée). Une série se demande entière ou par saisons.

### Ajouté

- Worker : routes `GET /v1/watchlist`, `PUT` et `DELETE
  /v1/watchlist/{movie|tv}/{id}`, tables `requests` et `watchlist_items`
  (migration `0003_watchlist.sql`), une demande par titre, titre et affiche lus
  chez TMDB par le Worker, saisons vérifiées, suppression des demandes que plus
  personne ne suit. Tests Vitest.
- Cœur : objet `Watchlist` (liste, ajout, retrait, rafraîchissement), copie
  locale SQLite et file d'attente hors ligne d'un changement par titre, envoyée
  au retour du réseau ; erreurs typées `WatchlistError`. Tests `wiremock`.
- Android et iPhone : bouton « Ajouter à ma watchlist » sur la fiche, choix
  « série entière » ou saisons, état de la demande, retrait ; onglet Watchlist
  avec tirer pour rafraîchir et bandeau hors ligne.

### Modifié

- Cœur : `ApiFailure::Rejected` pour les refus `invalid_request` et
  `forbidden` du Worker.
- Worker : le relais TMDB expose sa lecture en cache (`cachedTmdb`) pour la
  watchlist.

## [0.3.0] - 2026-11-26

Jalon 3 : Découvrir. L'onglet Découvrir parcourt le catalogue TMDB en
français sur iPhone et Android : carrousel, rangées, genres, recherche
instantanée et fiche détail. Aucun badge « Sur Plex » ni ajout à la watchlist
pour l'instant (jalons 4 et 6).

### Ajouté

- Worker : relais `GET /v1/tmdb/<chemin>` du catalogue TMDB, derrière le jeton
  d'accès, sur une liste blanche stricte de chemins et de paramètres (langue
  `fr-FR`, région `FR` imposées), avec cache dans D1 (table `tmdb_cache`,
  migration `0002_tmdb_cache.sql` ; la Cache API ne fonctionne pas sur
  `workers.dev`). Nouveau secret `TMDB_API_KEY` (clé v3 ou jeton v4), saisi par
  `configurer-backend.mjs`. Tests Vitest.
- Cœur : objet `Catalog` (étagères, genres, genre, recherche, fiche, saison),
  types sans texte affiché, erreurs typées `CatalogError`, décodage tolérant
  (une entrée illisible est ignorée), URL d'images fabriquées par le cœur,
  cache SQLite hors ligne (`rusqlite`, SQLite embarqué) avec repli sur
  l'entrée périmée quand le réseau manque, correspondance des genres de films
  vers ceux des séries. Tests `wiremock`.
- Android : écrans Découvrir (carrousel, rangées indépendantes avec squelettes
  et « Réessayer », pastilles de genres), Genre, recherche instantanée, fiche
  détail plein écran (bande-annonce, plateformes en France, casting, saisons et
  épisodes, similaires) ; images par Coil 3.3.0.
- iPhone : mêmes écrans en Liquid Glass, recherche dans la bulle séparée
  (`Tab(role: .search)`), fiche avec transition zoom ; images par
  `AsyncImage`.
- Mention « Disponibilités fournies par JustWatch » dans la fiche, comme TMDB
  l'exige pour les plateformes.

### Modifié

- La session expirée détectée par le catalogue ramène à l'accueil, comme celle
  détectée par le compte.
- `PrivacyInfo.xcprivacy` : déclare `FileTimestamp` (`C617.1`) et `DiskSpace`
  (`E174.1`, provisoire) à cause de SQLite embarqué.

## [0.2.0] - 2026-11-25

Jalon 2 : comptes et connexion. On se connecte avec Apple (iPhone) ou Google
(Android et iPhone), sur invitation, et Réglages affiche son prénom.

### Ajouté

- `backend/` : Worker Cloudflare `heywatchlist-api` en TypeScript, base D1
  `heywatchlist` (tables des comptes seulement). Vérification des jetons
  d'identité Apple et Google (signature, émetteur, audience, nonce à usage
  unique), comptes sur invitation, premier compte administrateur par code
  d'amorçage, même compte pour la même adresse e-mail vérifiée, jeton d'accès
  de 15 minutes et jeton de rafraîchissement renouvelé (réutilisation
  détectée), création d'invitations par l'administrateur, suppression du
  compte avec révocation chez Apple. 35 tests Vitest dans `workerd`.
- CI `ci-backend.yml` : TypeScript et tests sur chaque PR ; sur `main`,
  migrations D1 et déploiement si les réglages Cloudflare existent.
- `backend/scripts/configurer-backend.mjs` : réglage en une commande sur le PC
  du propriétaire (jeton Cloudflare, secrets du Worker, secret et variables
  GitHub), sans afficher de secret.
- Cœur : objet `Account` (connexion, profil, rafraîchissement automatique et
  sérialisé des jetons, déconnexion, suppression), session gardée par l'app
  (Keychain, Keystore) via `SessionStore`, jeton d'accès en mémoire seulement ;
  connexion Google sur iPhone par OAuth avec PKCE ; client HTTPS `reqwest` +
  `rustls` ; `create_invitation` dans l'édition admin. Tests `wiremock`.
- Android : accueil avec Google (Credential Manager), saisie du code
  d'invitation, onglets Découvrir · Watchlist · Réglages, Réglages avec prénom,
  déconnexion et suppression du compte ; carte « Inviter quelqu'un » dans
  l'APK admin.
- iPhone : accueil avec « Se connecter avec Apple » et Google, mêmes écrans ;
  suppression d'un compte Apple précédée d'une nouvelle autorisation Apple.
- CI iOS : capacité « Sign in with Apple » ajoutée à l'identifiant d'app et
  profil régénéré si besoin ; adresse du serveur lue dans la variable GitHub
  `HEYWATCHLIST_API_URL`, comme sur Android.

### Retiré

- L'écran « pong » du jalon 1 et la carte d'état de l'édition admin.

## [0.1.1] - 2026-11-25

### Modifié

- CI iOS : compilation avec Xcode 27 et le SDK iOS 27 (image `xcode-27`), pour
  lever l'avertissement Apple ITMS-90725 (SDK iOS 27 exigé à partir d'avril
  2027). Le simulateur des tests est choisi parmi ceux de la machine au lieu
  d'un nom figé. La cible de déploiement reste iOS 26.

## [0.1.0] - 2026-11-25

Jalon 1 : fondations et chaîne de compilation. Une app vide mais installable,
qui n'affiche que ce que renvoie le cœur Rust. Aucune fonctionnalité utilisateur
(ni TMDB, ni connexion, ni backend).

### Ajouté

- Espace de travail Rust (`Cargo.toml`) : version de l'app en source unique,
  lints clippy `unwrap_used`, `expect_used` et `panic` refusés, `unsafe`
  interdit, profil de release réglé pour le mobile (sans `panic = "abort"`).
- Cœur `heywatchlist-core` exposé par UniFFI (macros, sans fichier UDL) :
  `core_version()`, `ping()` (« pong »), `ping_async()` sur `tokio`,
  `has_admin()` et l'énumération d'erreurs `CoreError`.
- Fonctionnalité Cargo `admin` (désactivée par défaut) : ajoute
  `admin_ping()` (« admin-pong »). Seule l'édition admin d'Android la compile.
- Outil `tools/uniffi-bindgen` et scripts `scripts/generate-bindings.sh`,
  `scripts/build-android-core.sh` (`cargo-ndk`, `arm64-v8a` et `x86_64`, API 31)
  et `scripts/build-ios-xcframework.sh`. Les liaisons générées ne sont pas
  versionnées.
- App Android (Jetpack Compose, Android 12 minimum) : éditions `public`
  (`HeyWatchlist`) et `admin` (`HeyWatchlist Admin`), identifiants
  `io.github.shweepsi.heywatchlist` et `.admin`, premier `HeyTheme` en
  verre dépoli (Haze, sans Material 3), écran d'accueil qui affiche le nom, la
  version du cœur et « pong ». Le code admin est confiné à `src/admin/`.
- App iPhone (SwiftUI, iOS 26 minimum) : projet décrit par XcodeGen
  (`ios/project.yml`, identifiant `io.github.shweepsi.heywatchlist`), Liquid
  Glass, même écran d'accueil.
- Textes en français uniquement, dans `strings.xml` et `Localizable.xcstrings`.
- Chaîne d'intégration continue GitHub Actions (voir `docs/CI.md`).
- Documentation : contexte du projet, plan par jalons, décisions, identité
  visuelle, reste à faire, règles pour les agents de code et guide de
  contribution.
