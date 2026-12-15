# Saisons sans « Série entière » (design court, 2026-12-15)

## Pourquoi

Loïc trouve le suivi d'une série peu logique : « Série entière » se mélange
aux cases des saisons et suit en silence les saisons futures. Il veut ne
garder que des saisons cochées, avec un moyen de toutes les cocher d'un coup.

## Décisions de Loïc

- **On retire « Série entière »** du choix des saisons (iPhone et Android).
- **« Tout cocher »** en tête de la liste ; il devient « Tout décocher » quand
  tout est coché.
- **Jamais de suivi automatique** : seules les saisons cochées comptent. À la
  sortie d'une saison, la personne l'ajoute elle-même (« Modifier les
  saisons »).
- **Les séries déjà en « Série entière » sont figées** sur leurs saisons, une
  fois, côté serveur ; les anciennes versions de l'app aussi.
- **Les saisons annoncées restent dans la liste** et « Tout cocher » les
  coche. Une saison cochée pas encore sortie garde la demande « Demandé »
  jusqu'à ce qu'elle soit sur Plex, même des mois (accepté par Loïc).

## Approches envisagées

1. **App seule** : on retire l'option, le serveur garde `null` = toute la
   série. Écartée par Loïc : deux règles selon la date d'ajout ou la version.
2. **App + Worker (retenue)** : le serveur ne garde plus jamais `null` pour une
   série ; il le remplace par une liste de saisons.

## Le design

- **Apps** : le choix des saisons n'a plus que « Tout cocher » et une case par
  saison ; « Ajouter » exige au moins une case. Le bouton et ses deux libellés
  vont dans `strings.xml` et `Localizable.xcstrings` ; `watchlist_whole_series`
  disparaît. Une série dont la fiche ne donne aucune saison s'ajoute sans choix,
  comme aujourd'hui (le serveur fige alors la liste).
- **Worker, à l'écriture** : un ajout de série sans saisons (anciennes
  versions, fiche sans saisons) est enregistré avec les saisons de la fiche
  TMDB, hors saison 0, c'est-à-dire ce que « Tout cocher » aurait coché ce
  jour-là (saisons annoncées comprises).
- **Worker, une fois** : les entrées existantes à `seasons = NULL` sont
  converties de la même façon, par lots, dans la tâche horaire (fiche TMDB en
  cache). Rien n'est effacé.
- **Plus de suivi automatique** : sans `null`, `missingSeasons` et
  `reopenIfMissing` ne regardent que les saisons listées. Aujourd'hui déjà, une
  série « Sur Plex » ne repasse en « Demandé » que lors d'un ajout ou d'un
  changement de saisons, jamais seule : rien à retirer de ce côté. La
  notification « La saison … est sortie » des comptes libres reste.
- **Effets connus** : une demande qui attend une saison pas encore sortie
  continue d'être cherchée toutes les 6 h et peut déclencher l'alerte « sans
  release depuis quelques semaines » ; la conversion des séries en attente
  change l'empreinte de recherche, donc un nouvel avis de Claude pour chacune,
  une fois.
- **Docs** : `docs/DECISIONS.md` (nouvelle section, et note sous « Décidé au
  jalon 4 » et sous la règle « toute la série » du 2026-11-28), `CHANGELOG.md`,
  version montée.

## Non-buts

- Pas de « Vu » par saison (reste dans la liste À faire, sujet à part).
- Pas de changement du choix des saisons pour les comptes libres au-delà de
  ce qui précède.

## Laissé au développeur (mes choix, à vérifier)

- La lecture d'une valeur `seasons` illisible reste tolérante (traitée comme
  toutes les saisons de la fiche).
- La conversion des anciennes entrées ne relance pas la recherche
  automatique (le périmètre ne change pas ce jour-là).
