# Recherche saison par saison (design, 2026-12-16)

## Pourquoi

Pour une série dont plusieurs saisons sont voulues, la recherche automatique
ne cherche aujourd'hui qu'une release qui couvre **toutes** ces saisons (un
pack). Claude refuse une release partielle (`backend/src/claude.ts`). Faute de
pack, la demande attend, et Loïc doit chercher chaque saison à la main dans
l'espace admin. Depuis la 0.32, le choix de Claude part seul dans
qBittorrent : Loïc veut que la recherche comble aussi ce cas, saison par
saison (réponse « Oui » du 2026-12-16).

## Décisions de Loïc

- **Pack d'abord, puis saisons** (carte du 2026-12-16). On cherche d'abord un
  pack, comme aujourd'hui. S'il n'y en a pas, on fait une recherche par saison
  manquante dans le même passage. Claude choisit une release par saison en un
  seul appel, et tout part ensemble.
- Le reste suit les règles déjà décidées : envoi automatique (0.32), saisons
  cochées seulement (0.31), une saison pas encore sortie attend (0.31).

## Approches envisagées

1. **Pack d'abord, puis saisons, en un passage** (retenue).
2. Une saison par passage : plus simple, mais 6 h par saison.
3. Toujours saison par saison : plus de torrents, et on perd les intégrales.

## Le design

### Ce qui manque à une demande

- Nouvelle colonne `requests.sent_seasons` (JSON, `NULL` = rien d'envoyé
  saison par saison). Migration `0017`, non destructive.
- **Saisons manquantes** = saisons voulues (`wantedSeasons`), moins celles déjà
  en entier sur Plex (`missingSeasons`), moins `sent_seasons`.

### Un passage de recherche, pour une série

1. On calcule les saisons manquantes. Si elles sont vides, rien à faire.
2. **Pack** : recherche comme aujourd'hui (une seule saison → recherche de
   cette saison ; plusieurs → recherche de la série). Claude reçoit les
   saisons manquantes. S'il choisit une release, elle part (ou reste en
   candidat si l'envoi automatique est coupé), comme aujourd'hui.
3. **Saisons** : si Claude ne trouve pas de pack, que l'envoi automatique est
   actif et qu'il y a au moins deux saisons manquantes, on lance une recherche
   par saison manquante (`tvsearch` avec `season`), au plus
   `MAX_SEASON_SEARCHES = 6` saisons par passage, les plus petites d'abord.
   Une saison qui n'a encore aucun épisode diffusé n'est pas cherchée : elle
   attend sa sortie.
4. Un **seul appel à Claude** (`recommendSeasons`) reçoit les releases de
   chaque saison et répond, pour chaque saison, une release qui couvre la
   saison entière (pas un épisode seul) ou « none », avec une raison courte.
   Une même release peut couvrir plusieurs saisons ; elle n'est envoyée
   qu'une fois.
5. Chaque release choisie part dans qBittorrent (catégorie des séries). Ses
   saisons s'ajoutent à `sent_seasons`. Dès qu'une release est partie, la
   demande passe « En cours ».
6. Les saisons non trouvées restent manquantes. Elles sont recherchées aux
   passages suivants, avec le même espacement qu'aujourd'hui (6 h, puis
   1 jour, puis 3 jours).

### Une demande « En cours » encore incomplète

- La recherche automatique prend aussi les séries « En cours » qui ont des
  saisons manquantes et un `sent_seasons` non vide. Elles restent visibles
  dans le Suivi admin comme aujourd'hui.
- Une saison ajoutée plus tard (« Modifier les saisons ») sur une série
  « En cours » devient manquante et sera cherchée.
- La demande passe « Sur Plex » quand toutes les saisons voulues y sont,
  comme aujourd'hui.

### Échecs et cas limites

- qBittorrent refuse un envoi : on s'arrête là pour ce passage, comme en 0.32.
  Les saisons non envoyées restent manquantes et sont recherchées au passage
  suivant (pas de candidat affiché à l'admin dans ce cas).
- Envoi automatique coupé : pas de recherche par saison. On garde le
  comportement d'aujourd'hui (Loïc cherche à la main dans l'espace admin).
- Un envoi manuel depuis le téléphone (« Envoyer ») vaut pour toute la
  demande, comme aujourd'hui : `sent_seasons` n'est pas touché, et la demande
  n'est plus cherchée.
- Réouverture (admin ou saison manquante sur une série « Sur Plex ») : remise
  à zéro de `sent_seasons` (dans `RESET_SEARCH`).
- Empreinte : un nouvel appel à Claude n'a lieu que si les noms trouvés ou
  les saisons manquantes ont changé, comme pour le pack.
- Les liens ne sont ni enregistrés ni journalisés ni montrés à Claude
  (règle de la 0.32).

### Ce que voit l'administrateur

- `release_title` d'une demande envoyée saison par saison : les noms des
  releases envoyées, séparés par « + » (la colonne reste un seul texte ;
  l'APK admin ne change pas). `torrent_hash` : celui de la première.
- `candidate_reason` : la raison donnée par Claude pour l'ensemble.

## Non-buts

- Pas de recherche épisode par épisode.
- Pas de changement de l'app publique ni de l'APK admin.
- Pas de nouvel interrupteur : tout passe par « Envoi automatique ».

## Coûts

- Jusqu'à 6 recherches de plus par source pour une série sans pack, et un
  appel à Claude de plus. Au plus 8 demandes par passage, comme aujourd'hui.

## Laissé au développeur (mes choix, à vérifier)

- `MAX_SEASON_SEARCHES = 6`.
- Séparateur « + » dans `release_title`.
- Un envoi manuel vaut pour toute la demande.
- Après un refus de qBittorrent, les saisons non envoyées sont recherchées au
  passage suivant (au lieu de rester affichées en candidat).
