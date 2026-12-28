# Identité visuelle

À lire **avant toute interface**. Référence : `context_hey-torrent.md` §1.2 et
§7.1. On ne reproduit l'apparence d'aucune app existante : on vise la
simplicité, la stabilité et un style propre à HeyWatchlist.

## Design validé (Android, v0.13.9)

Le 29 novembre 2026, le propriétaire a validé le design de l'app Android tel
que livré en v0.13.9, après l'avoir essayé sur son téléphone. **C'est la
référence** : on ne change rien de ce qui suit sans sa demande explicite, et
toute nouvelle interface (iPhone compris) s'y aligne. Les garde-fous
automatiques sont dans `android/app/src/testPublic/.../screenshots/DesignGuard.kt`,
lancés avec les captures d'écran de la CI Android.

- **Barres** : jamais de titre dans une barre du haut, sur aucun écran. Seulement
  un fondu de verre sous la barre d'état (`FloatingTopBar`), avec le retour sur
  les écrans empilés et la loupe sur Découvrir (qui n'apparaît qu'une fois le
  champ de recherche passé dessous). En bas, un fondu de verre efface le contenu
  vers la barre d'onglets ou le bord de l'écran (`BottomFade`).
- **En-têtes** : un grand titre (`LargeTitle`) dans le contenu, même marge et
  même taille partout : onglets et page d'un genre (titre du genre, puis
  Films / Séries juste dessous).
- **Affiches et distribution** : le nom puis l'année (ou le rôle) collés sous
  l'image, hauteur de légende fixe et place libre en bas, pour que la rangée ne
  saute pas quand un nom tient sur une ligne ou deux.
- **Fiche d'un titre** : fond du titre en parallaxe, sans texte dessus, qui ne
  clignote jamais (l'aperçu de la liste reste dessous jusqu'à ce que la grande
  image le couvre). Pas encore dans la watchlist : « ▶ Bande-annonce » (verre
  neutre) et « + Watchlist » (bouton principal) côte à côte, à parts égales.
  Dans la watchlist : une ligne compacte (coche, « Dans ma watchlist », état,
  « Retirer »), puis « Modifier les saisons » pour une série, puis la
  bande-annonce en pleine largeur. Toujours un libellé sur la bande-annonce : un
  rond ▶ seul désoriente.
- **Zone d'actions de la fiche, refaite en v0.30.0** (demandée par le
  propriétaire, `docs/DECISIONS.md`, 2026-12-03) ; elle remplace, pour la
  fiche, la rangée d'ajout, la ligne compacte et l'encart « Sur Plex » décrits
  ici et dans les ajouts suivants. Deux bascules à parts égales sur une
  rangée : « Vu » (verre neutre, vert une fois vu) à gauche, « Watchlist »
  (bouton principal, puis teintée de bleu avec le marque-page plein) à droite ;
  « Modifier les saisons » en lien dessous pour une série. L'état est une
  pastille sous le titre. Une bascule allumée au plus (v0.30.1). La
  bande-annonce libellée et « Regarder sur Plex » (verre neutre) sont en haut
  de « Où regarder », sur les deux apps (v0.30.1) : l'un sous l'autre sur
  Android, côte à côte sur iPhone s'ils tiennent en entier (v0.30.2). Confirmations en feuille du bas (Android) ou feuille
  d'action du système (iPhone), seulement quand on perd quelque chose.
- **Ajouts demandés par le propriétaire en v0.14.0** : pastille « Sur Plex »
  en haut à gauche de l'affiche (fond sombre opaque, coche et texte clairs,
  sans flou) ; sur la fiche d'un film déjà sur Plex, un encart « Disponible sur
  Plex » à la place de la rangée d'ajout, la bande-annonce libellée en pleine
  largeur dessous ; sur Découvrir, « Pour toi » et « Arrivé récemment sur
  Plex » entre les genres et les tendances, masquées quand elles sont vides.
- **Ajouts de la v0.15.0** (seconde PR demandée par le propriétaire) : la
  rangée « Pour toi » s'intitule « Choisi pour toi » quand Claude a choisi,
  sans autre changement ; dans Réglages, une carte « Choisi pour toi » (texte
  de l'accord, bouton Activer / Désactiver) pour les seuls comptes reliés à
  Plex ; dans Accès (APK admin), une ligne « Compte Plex » par compte accepté
  et une fenêtre de choix.
- **Ajouts de la v0.16.0** (retours du propriétaire) : pastille « En attente »
  (horloge) au même style que « Sur Plex » pour un titre demandé pas encore
  sur Plex ; sur la fiche d'un titre sur Plex, « ▶ Ouvrir dans Plex » (verre
  neutre, pleine largeur) ; passage animé au choix des saisons (fondu et
  agrandissement, rien si les animations sont coupées) ; feuille d'accord
  « Choisi pour toi » ouverte d'elle-même ; adresse et compte Plex sous le rôle
  dans Réglages ; dans Rechercher, un bouton « Demander à l'IA » (le libellé « IA » depuis v0.26.1) et une
  légende au-dessus de ses résultats ; dans Serveurs (APK admin),
  « Notifications Plex » réduit à une ligne qui ouvre une feuille.
- **Ajouts de la v0.16.2** (demandés par le propriétaire) : plus de rôle
  (administrateur / invité) sous le prénom dans Réglages ; « Ouvrir dans Plex »
  remplace l'encart « Disponible sur Plex » une fois le lien connu et se place
  à droite de la bande-annonce, à parts égales (libellé court « Dans Plex ») ;
  légende « Proposé par l'IA » au-dessus des résultats de l'IA ; dans Accès
  (APK admin), les comptes tiennent sur une ligne chacun dans un seul bloc, la
  ligne ouvre une feuille (adresse, date, compte Plex, retirer l'accès).
- **Ajouts de la v0.16.3** (demandés par le propriétaire) : libellé court
  « Sur Plex » ; légende « Proposés par l'IA » ; mention « Informations et
  affiches fournies par TMDB. » seule ; « Choisi pour toi » tient sur une
  rangée dans Réglages (nom, une phrase, bouton ou interrupteur). Fiche : rien
  ne bouge à l'arrivée des données. Elle garde les images de la liste toute la
  visite ; pendant le chargement, la place des genres et de la rangée de
  boutons est réservée (pulsation), et le fond garde sa hauteur ; le lien Plex
  est lu avec la fiche et publié en même temps. Sur iPhone, l'accroche passe
  au-dessus du synopsis. Une image déjà sur l'appareil apparaît sans fondu.
- **Transitions entre écrans** : fondu enchaîné court (300 ms). L'écran quitté
  s'efface en 90 ms en glissant d'un douzième, le nouveau apparaît ensuite en
  glissant de l'autre côté. Les deux ne se superposent jamais. Pas de
  glissement sur toute la largeur (il clignotait).
- **Conventions Android de la v0.18.4** (demandées par le propriétaire) :
  retour prédictif (pendant le geste, la même transition suit le doigt et
  laisse voir l'écran précédent ; annulé, l'écran revient) ; appui long sur
  une affiche (avec vibration) : feuille du bas « Ajouter à ma watchlist »
  (film pas sur Plex) ou « Retirer de ma watchlist » ; la politique de
  confidentialité s'ouvre dans un onglet Custom Tabs posé sur l'app.
- **Ajouts de la v0.19.0** (demandés par le propriétaire) : pastilles « Sur
  Plex » et « En attente » sur le carrousel, en haut à gauche, comme sur les
  affiches ; « En attente » ne vaut que pour ses propres demandes (v0.20.2 :
  partagé avec le cercle, il dissuadait d'ajouter le titre et donc d'être
  prévenu) ;
  pendant la première lecture de « Pour toi », sa rangée est réservée
  (affiches en pulsation, nom masqué).
- **Ajouts de la v0.26.0** (demandés par le propriétaire) : pastille « Vu »
  (œil et texte, même style que « Sur Plex ») sur les affiches des titres vus,
  en icône seule sur les vignettes de liste ; elle l'emporte sur « Sur Plex ».
  Un compte libre a en plus un petit marque-page rond (même fond sombre) sur
  les titres de sa watchlist ; rien de tel en mode Plex, où « En attente »
  parle. « Marquer comme vu » sous l'ajout sur la fiche, une coche ronde sur
  chaque titre à voir de la watchlist, section « Déjà vus » en dessous : pour
  tous les comptes. Découvrir cache les titres vus. Carte des notifications :
  « Activées » ou « Désactivées » dans le téléphone, et « Activer dans les
  réglages » quand elles sont refusées (le bouton ouvre les réglages de
  notification de l'app dans le système). **Libellé de l'IA** : les deux
  lettres « IA », en Plus Jakarta Sans ExtraBold (la police du titre de
  l'accueil), remplacent toute icône d'IA (choix du propriétaire, v0.26.1,
  après l'étoile puis le cerveau de v0.26.0). Elles marquent tout ce que fait
  l'IA : le bouton « Demander à l'IA » de la recherche (bouton rond en verre
  sur Android, bouton de barre d'outils sur iPhone ; la légende des résultats
  n'a que du texte), la pastille « Conseillée par Claude » d'une demande,
  l'assistant des Serveurs et des Statistiques. Android : couleur principale,
  15 sp dans une pastille de service, 12 sp dans une pastille d'état, 16 sp
  dans le bouton. Pendant que l'IA cherche, le libellé de la recherche
  s'éclaircit de 45 % puis se rallume, en une seconde, aller-retour, sans
  autre mouvement ; il reste fixe au repos et si les animations sont coupées
  dans le système. L'étoile reste la note des films et l'annonce des
  notifications à l'accueil ; l'onglet Découvrir de l'iPhone garde ses
  étincelles.
- **Audit de simplicité (v0.28.0)**, changements demandés par le
  propriétaire : bouton d'ajout « + Ajouter » à côté de la bande-annonce
  (au lieu de « + Watchlist ») ; « Sur Plex » remplace « Disponible sur
  Plex » et « Ouvrir dans Plex » ; pastille « Demandé » au lieu d'« En
  attente » ; rangée « Pour vous » (toujours ce nom, plus de barre d'attente à
  la place du titre) ; carte « Suggestions de l'IA » dans Réglages ; Découvrir
  sans « Films populaires » ni « Séries populaires ». Icônes : œil pour
  « Vu », marque-page pour « Dans ma watchlist », lecture pour « Sur Plex » ;
  la coche ne sert plus qu'à confirmer. Sur un titre demandé ou en cours,
  pas de « Marquer comme vu ». Le reste du design validé ne change pas.
- **Coins concentriques (v0.28.1)**, demandés par le propriétaire : un
  élément arrondi posé dans un parent arrondi à petite marge prend le rayon du
  parent moins la marge (`concentric` sur Android, `ConcentricRectangle` et
  `containerShape` sur iPhone). Aujourd'hui : l'affiche d'une ligne de la
  watchlist (Android 28 − 10 = 18 ; iPhone 20 − 10 = 10), la vignette d'une
  saison sur iPhone (20 − 12 = 8) et, dans le Suivi admin, l'affiche de la
  première et de la dernière ligne d'un groupe (22 − 10 = 12 du côté du coin).
  Les pastilles et capsules ne suivent pas cette règle.
- **États d'une demande (v0.36.0)**, simplifiés à la demande du propriétaire :
  une pastille, sans phrase ni détail. « Demandé », « Bientôt sur Plex »
  (ambre), « Sur Plex » (vert), « Refusé ». Série envoyée en partie : la
  pastille nomme la saison (« Saison 1 bientôt sur Plex »). Dès qu'une saison
  se regarde, deux pastilles l'une sous l'autre, jamais plus : « Saisons 1, 2
  sur Plex » (vert), puis la suite, « Saison 3 demandée » (bleu) ou « Saison 3
  bientôt sur Plex » (ambre). La première ne cite que les saisons pas encore
  vues ; toutes vues, elle le dit : « Saisons 1, 2 vues » (vert, œil).
  L'espace admin, où « Vu » n'apparaît pas, a les mêmes mots, plus « À vérifier » (rouge)
  quand un envoi a un problème ; la raison et le détail par saison ne sont que
  dans la fiche de la demande.
- **Espace admin simplifié (v0.37.0)**, choix du propriétaire sur maquettes :
  trois onglets, Demandes, Suivi (inchangé) et Réglages. Demandes : « À faire »
  puis « Bientôt sur Plex », en lignes compactes (affiche de 42 dp) groupées
  comme dans le Suivi, et « Toutes les demandes » derrière une ligne. Fiche :
  un seul bouton principal, « Envoyer à qBittorrent », sur la version
  conseillée ; le reste en lignes dessous, le refus en rouge. Réglages :
  Comptes et Statistiques, puis une ligne et une pastille par service (« OK »,
  « En partie », « En panne »). Un écran empilé a un retour et pas d'onglets.
- **Interface simplifiée (v0.39.0)**, choix du propriétaire sur maquettes,
  Android et iPhone :
  - Découvrir : plus de sous-titre ni de genres ; « Tendances » ne répète pas
    les titres du carrousel.
  - Recherche, champ vide : « Demandez à l'IA » (trois envies en lignes,
    touchées, elles partent aussitôt) puis « Genres » en pastilles qui passent
    à la ligne. « Demander à l'IA » est un bouton sous le champ, dès qu'il y a
    un texte ; il s'efface une fois la réponse affichée.
  - Watchlist : sélecteur « À voir | Vus » (remplace la section « Déjà vus »).
    En mode Plex, « À voir » se partage entre « Prêts à regarder » et « En
    attente » ; l'œil « Vu » n'est que sur les titres qui se regardent. « Vus »
    est une grille d'affiches avec la date, sans pastille.
  - Fiche : genres en une ligne de texte, note sans « / 10 » ni nombre de
    votes, plus de phrase d'accroche ni de titre « Synopsis » ; « Où regarder »
    n'a son titre que s'il y a des plateformes ; « Modifier » à côté de
    « Saisons » ouvre le choix des saisons.
  - Réglages : des lignes groupées au lieu de gros boutons. Android :
    `HeyRowGroup` et `HeyRow`, partagés avec l'espace admin ; iPhone : `Form`
    du système.
- **Ouverture de l'app** : l'effet « œil qui s'ouvre » vient du lanceur du
  téléphone, pas de l'app ; on n'y touche pas.
- **Thème** : clair ou sombre selon le réglage du téléphone.

## Principe : le verre dépoli

Des **surfaces translucides et floutées** (barre d'onglets, barres de
navigation, tiroirs, fenêtres modales, cartes posées sur une affiche) flottent
au-dessus de **fonds riches** : affiches et fonds TMDB floutés, dégradés
doux. Le verre ne vaut que par ce qu'il y a derrière : sur un fond uni, il ne se
voit pas.

- Coins très arrondis, fines bordures claires, ombres légères.
- Typographie nette ; grands titres.
- **Clair ou sombre selon le réglage du téléphone** (choix du propriétaire,
  v0.11.0) : les deux thèmes sont soignés au même niveau, sur tous les écrans.
- Les couleurs ne portent jamais seules une information (état d'une demande :
  texte et icône en plus de la teinte).

## Jetons

Valeurs communes aux deux plateformes.

| Jeton | Valeur | Usage |
|---|---|---|
| `primary` | `#4f9cf7` | Accent : actions, onglet actif, liens |
| `background` | `#0c0c0f` | Fond de l'app (sombre) |
| `glassFill` | `rgba(255,255,255,0.09)` + flou | Remplissage du verre (sombre) |
| `glassBorder` | `rgba(255,255,255,0.2)`, 1 px | Filet du verre (sombre) |
| `primaryFill` | `#2e74db` → `#2462c8` (sombre), `#1a66cc` → `#1757b0` (clair) | Aplat des boutons et pastilles accentués, texte blanc |
| `chromeFill` | `#101015` à 68 % (sombre), `#f7f8fc` à 76 % (clair) + flou | Barres flottantes (haut et onglets) |

Compléments aujourd'hui dans le code Android (`HeyTheme.kt`) : texte
`#f5f5f8`, texte secondaire à 72 % d'opacité, texte sur `primaryFill` en
blanc, erreur `#ff8a80`, accent décoratif `#7c5cff`, formes à 28 dp
(cartes), pastille entièrement arrondie (boutons, barre d'onglets, champ de
recherche).

**Boutons (Android)** : pastilles de verre, comme la barre d'onglets. Un seul
bouton principal par écran, en verre bleu lumineux (reflet sur la moitié haute,
halo coloré dessous) ; les autres en verre neutre ; annuler et retirer en
simple lien. Sur la fiche, « ▶ Bande-annonce » (verre neutre) et « + Watchlist »
se partagent la rangée à parts égales ; une fois le titre dans la watchlist,
la bande-annonce passe en pleine largeur. Toujours un libellé : un rond ▶ seul
désoriente.

**En-tête des onglets** : un seul grand titre (`LargeTitle`), même marge et même
taille sur les trois onglets, sous-titre estompé facultatif. Quand le contenu
passe dessous, la barre flottante des onglets ne reprend pas le titre (il est
déjà dans la barre d'onglets) : seulement un fondu de verre sous la barre
d'état, et la loupe sur Découvrir. Le même fondu efface le contenu vers la barre
d'onglets en bas. La fiche et la page d'un genre suivent la même règle : jamais
de titre dans la barre du haut, fondus en haut et en bas. Une action
n'apparaît jamais deux fois : la loupe de la barre de Découvrir ne se montre
qu'une fois le champ de recherche passé dessous.

**Thème clair** : décliné côté Android (fond `#f3f5fa`, `primary` `#1a66cc`,
verre blanc à 55 %, filet foncé à 12 %). Depuis la v0.11.0, l'app Android suit le
réglage du téléphone sur tous les écrans, fiche d'un titre comprise ; barres
système transparentes (bord à bord). Depuis la v0.18.2, l'iPhone suit aussi le
réglage du téléphone, avec les mêmes jetons (`HeyTheme.swift`, couleurs
dynamiques) et le même décor à deux halos.

**Hiérarchie des boutons** : une seule action pleine (`primary`) par écran ou
par feuille ; les autres en verre (`Secondary`) ou en lien (`Link`,
`DangerLink` pour retirer). Les résultats d'une action s'affichent en
`success` ou `error` avec une icône (`HeyStatusLine`), jamais en couleur
décorative. Les confirmations sont des feuilles qui montent du bas (`HeySheet`).

## Les trois onglets

Barre d'onglets en verre, identique pour tout le monde :
**Découvrir · Watchlist · Réglages** (« Réglages » : le mot français d'iOS).

| Onglet | Rôle | Priorité |
|---|---|---|
| Découvrir | Écran d'accueil et le plus soigné : carrousel, rangées (tendances, nouveautés, à venir), recherche instantanée (envies pour l'IA et genres quand le champ est vide), fiche détail plein écran. Badge « Sur Plex » | 1 |
| Watchlist | Ce que je veux voir, avec l'état de chaque demande (demandée, en cours, disponible, refusée) ; ajout en un geste depuis toute affiche | 2 |
| Réglages | Compte, notifications, « À propos » (attribution TMDB), conditions et confidentialité, déconnexion, suppression du compte | 3 |

L'espace admin n'ajoute **pas** d'onglet : il vit uniquement dans l'APK admin
Android, jamais dans les apps publiques (voir `docs/DECISIONS.md`).


## iPhone : Liquid Glass natif (iOS 26)

- Les matériaux d'Apple, **jamais un flou recréé à la main** : `.glassEffect`,
  `GlassEffectContainer` pour regrouper les surfaces voisines.
- Barre d'onglets flottante qui se rétracte en descendant
  (`tabBarMinimizeBehavior`) et se redéploie dès qu'on remonte d'environ 24 pt
  (`revealsTabBarOnScrollUp`, demande du propriétaire, 0.20.1) ; **recherche dans une bulle séparée** à droite
  des onglets (`Tab` avec le rôle `.search`).
- Fiches en plein écran, l'affiche s'agrandit depuis la liste.
- Human Interface Guidelines : cibles tactiles d'au moins 44 pt, retour
  haptique, Dynamic Type.
- iOS 26 étant le minimum, aucun repli pour les versions antérieures.

## Android : `HeyTheme` et Haze

- **Pas de Material 3.** Le thème maison `HeyTheme` (couleurs sombres et
  claires, typographie, formes, une dizaine de composants) est construit sur
  Compose Foundation et Compose UI. La dépendance `material3` est interdite.
- Flou par la bibliothèque **Haze** (flou à partir
  d'Android 12). Une surface de verre déclare une source de flou ; sans
  elle, ou quand le flou est coupé, elle devient **translucide plus opaque, sans
  flou** (`glassFillFallback`). C'est le cas partout sur Android 10 et 11, où la
  fiche d'un titre a aussi un fond uni au lieu de l'affiche floutée. Rien d'autre
  n'y change (captures `android10-*`).
- Comportements d'Android conservés : bouton et geste retour, barres système,
  accessibilité, cibles tactiles d'au moins 48 dp.
- **Barres flottantes** (0.13.2, `FloatingBars.kt`) : chaque écran occupe tout
  l'écran (bord à bord) et défile sous une barre du haut et, dans les onglets,
  sous la barre d'onglets en pilule. Les barres floutent ce qui passe dessous :
  le décor est la source de flou du plan 0, la liste qui défile celle du plan 1
  (`underBars`), et une barre posée hors de la liste floute les deux. Le verre
  des cartes reste dans la liste et ne floute que le décor. La barre du haut
  n'a jamais de titre (le grand titre est dans le contenu) : c'est un fondu de
  verre qui efface le contenu sous la barre d'état. Le contenu
  réserve la place des barres par ses marges (`barsPadding`,
  `underHeaderPadding`) : rien n'est caché au repos ni au bout de la liste.
- **Sans clignotement** : une image déjà en mémoire s'affiche sans fondu ;
  quand l'adresse d'une image change pendant son fondu (aperçu de la liste,
  puis grande taille sur la fiche), l'image arrivée reste dessous jusqu'à ce
  que la nouvelle la couvre (`HeyPoster`) ; entre deux écrans, fondu enchaîné
  sans superposition (voir « Design validé ») ; un changement d'onglet est
  immédiat, avec un court fondu d'arrivée.

## Règles de lisibilité

1. **Contraste WCAG AA** pour le texte sur verre, en sombre comme en clair
   (4,5:1 pour le texte courant, 3:1 pour le gros texte). Avec les jetons
   sombres, le texte `#f5f5f8` donne environ 18:1 sur le fond et 14,6:1 sur une
   surface de verre unie ; `primary` donne 6,9:1 sur le fond (calcul WCAG des
   rapports de luminance, hors flou d'image).
2. **Boutons accentués** : aplat `primaryFill`, plus profond que `primary`,
   texte blanc (4,5:1 au moins en haut du dégradé sombre, 5,5:1 en clair). Le
   blanc sur `primary` (`#4f9cf7`) ne donne que 2,8:1 : `primary` reste pour
   les textes, icônes et liens. Enfoncé : léger assombrissement et
   rétrécissement ; inactif : verre neutre et texte estompé, jamais un bleu
   délavé.
3. **Texte sur affiche** : jamais directement sur une image. Poser un dégradé
   sombre ou une surface de verre assez opaque ; une affiche claire sous un
   verre à 9 % est illisible. Vérifier les affiches les plus claires.
4. **Respecter les réglages système** « Réduire la transparence » (iOS) et
   « Supprimer les animations » (Android) : le verre devient alors une surface
   **opaque** et les animations sont retirées.
5. **Batterie et fluidité** : le flou coûte cher. On le réserve aux surfaces
   fixes (barres, modales), **jamais à chaque élément d'une longue liste** qui
   défile. Viser 60 i/s minimum sur un appareil moyen.

## Mouvement

Transitions courtes et naturelles : sur iPhone, l'affiche s'agrandit vers la
fiche (zoom du système) ; sur Android, fondu enchaîné court (voir « Design
validé »). Squelettes de chargement animés dès qu'une recherche part. L'écran
ne gèle jamais. Durées et retour d'appui : voir « Finition ».

## Finition (v0.29.0)

Règles de l'audit de finition du 2 décembre 2026, retenues par le
propriétaire. Elles complètent le design validé sans changer la disposition
d'aucun écran.

- **Pastille dans un coin** : à la marge du contenu voisin (carrousel : 16,
  comme sa légende), pour qu'elle suive l'arrondi du coin.
- **Filet des images** : toute image à bord (affiche, vignette, saison,
  épisode, portrait, logo, mur d'accueil) porte un filet de 1 dp ou 1 pt à
  l'intérieur, couleur des bordures (`glassBorder`, `stroke` : noir 12 % en
  clair, blanc 20 % en sombre). Posé par le composant (`HeyPoster`,
  `imageEdge`), jamais écran par écran ; pas sur un fond plein cadre. Ombre
  d'une affiche : 8 dp au plus.
- **Cibles tactiles** : 48 dp sur Android. Sur iPhone, boutons en verre en
  `.controlSize(.large)` : 50 pt pour une ligne (34 pt en taille normale,
  mesurés sur les captures de la CI), la hauteur du bouton « Continuer avec
  Apple » (`HeyTheme.appleButtonHeight`) ; rond « Vu » de 44 × 44.
- **Icônes** : sur Android, trait constant de 1,75 dp à l'écran
  (`ICON_STROKE`, recalculé par `HeyIcon`, vérifié par `HeyIconStrokeTest`)
  et cinq tailles : 12 (pastilles), 16 (lignes d'état), 20 (boutons, champ de
  recherche), 24 (onglets, boutons ronds), 32 (image absente, état vide,
  avatar). Un seul dessin par idée sur les deux apps : « Sur Plex » est un
  triangle plein.
- **Appui (Android)** : `LocalIndication` du thème (`PressVeil`), voile
  `onBackground` à 8 % qui vient et repart en 150 ms, jamais le voile noir de
  Compose. Boutons, pastilles, ronds, cartes, carrousel, lignes de saison et
  résultats rétrécissent aussi (`pressScale`) ; onglets et sélecteur gardent
  le voile seul.
- **Durées** : 150 ms pour ce qui répond au doigt ; 200 ms pour les images et
  les sorties ; 300 ms pour les passages (écrans, panneaux, feuille qui
  monte) ; 500 ms pour l'arrivée dans l'app. `HeySheet` redescend en 200 ms
  avant d'être retirée, y compris par un de ses boutons (`SheetCloser`).
- **Chargement** : des squelettes aux mesures du contenu, jamais une roue pour
  une liste (Watchlist comprise, sur les deux apps). Un bouton qui attend le
  serveur est inactif et pâlit (`HeyIconButton(enabled = false)`).
- **Animations coupées** (« Supprimer les animations », « Réduire les
  animations ») : rien ne glisse ni ne zoome, loupe de Découvrir et message
  d'erreur de la watchlist compris.
- **Échelles iPhone** : styles de texte d'Apple seulement, sept tailles : 34,
  28, 22 (titres de section, accroches), 17, 15, 13 et 12 (jamais
  `caption2`) ; marge d'écran de 20 (accueil, compte suspendu, mise à jour et
  feuilles : 24) ; cartes en verre de rayon 28 et marge 20 ; cartes pleines
  (lignes, encarts, erreur) de rayon 20. Android garde les siennes : marge de
  16 dp, cartes de 28.

## Mentions obligatoires

L'écran « À propos » porte le logo TMDB et la phrase d'attribution fournie par
TMDB (jalon 7). Aucune marque tierce (Plex, Netflix…) dans le nom, l'icône ou le
sous-titre ; aucun tracker nommé, nulle part.

## Où en est le code

| | iPhone | Android |
|---|---|---|
| Jetons de couleur | `HeyTheme.swift` : `primary`, `background`, `accent`, `success`, `warning`, `error`, `fill`, `stroke`, clair et sombre | `HeyTheme.kt` : tous les jetons ci-dessus, clair et sombre |
| Verre | Liquid Glass du système | `GlassSurface` (Haze) avec repli opaque |
| Fond | `HeyBackground` : fond et deux halos, comme `AppBackdrop` ; accueil et attente : `PosterWall` (mêmes affiches en tendance, mur incliné qui défile) ; fiche : `AmbientArtwork`, affiche très floutée (une image floutée une fois, pas du verre) | `AppBackdrop` (`AuroraBackground` : halos) ; accueil et attente : `CinemaBackdrop` (mur d'affiches stylisées qui défile) ; fiche : affiche très floutée |
| Onglets | Barre système | `GlassTabBar` : icône et libellé, pastille qui glisse |
| États | | `StatusPill` : icône, texte et teinte (`success`, `warning`, `primary`, `error`) |
| Mouvement | | `EnterMotion` (écran ouvert ou retrouvé), `rememberPress` (enfoncement), fondus entre écrans et onglets |
| Découvrir | `DiscoverView` (carrousel, rangées) | `DiscoverScreen` |
| Recherche | `SearchView`, onglet `Tab(role: .search)`, envies pour l'IA et genres (`GenreView`), résultats en liste comme Android (`TitleRows`) | `SearchScreen`, `GenreScreen` ; champ en tête de Découvrir |
| Fiche détail | `TitleDetailView` (transition zoom) | `DetailScreen` |
| Affiches | `PosterView` (`AsyncImage`) | `HeyPoster` (Coil) |

Au jalon 3, la barre d'onglets iPhone compte une bulle de recherche à côté des
trois onglets. Pas encore géré : les réglages « Réduire la transparence » et
« Supprimer les animations » dans tout l'app (règle 4, seulement là où les
nouveaux composants le faisaient simplement ; voir `docs/TODO.md`), le thème
clair d'iOS jamais vu sur appareil, la fiche et le carrousel (contraste des
affiches claires à contrôler). Côté Android, le repli opaque existe déjà quand
Haze ne peut pas flouter.

Les textes affichés sont dans `Localizable.xcstrings` (iOS) et `strings.xml`
(Android), jamais en dur.
