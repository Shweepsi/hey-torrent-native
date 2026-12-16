# Recherche saison par saison — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** quand aucun pack ne couvre les saisons manquantes d'une série, la recherche automatique cherche chaque saison, Claude choisit une release par saison en un appel, et tout part dans qBittorrent.

**Architecture:** Worker seul. Colonne `requests.sent_seasons` ; `autosearch.ts` calcule les saisons manquantes, garde le pack d'abord, puis le repli par saison ; `claude.ts` gagne `recommendSeasons`.

**Tech Stack:** Worker TypeScript + D1, vitest (`cloudflare:workers`), SDK Anthropic (simulé).

**Spec:** `docs/superpowers/specs/2026-12-16-recherche-saison-par-saison-design.md`

## Global Constraints

- Aucun appel réel (sources, Claude, qBittorrent, TMDB simulés) ; aucun lien ni nom de release journalisé ; Claude ne voit ni lien ni empreinte.
- Migration non destructive (`0017`) ; apps inchangées.
- `MAX_SEASON_SEARCHES = 6`, séparateur `" + "` dans `release_title`, `torrent_hash` de la première release.
- Version `0.33.0`, entrée en tête du `CHANGELOG.md`, section dans `docs/DECISIONS.md`.

## Review Focus

- Claude renvoie un identifiant d'une autre saison, ou une saison non demandée : ignoré, pas d'envoi. Test : Tâche 2.
- Même release choisie pour deux saisons : envoyée une fois, les deux saisons notées. Test : Tâche 3.
- Saison sans épisode diffusé : jamais cherchée. Test : Tâche 3.
- qBittorrent refuse au milieu : les saisons envoyées restent notées, les autres restent manquantes. Test : Tâche 3.
- Série « En cours » dont toutes les saisons voulues sont envoyées ou sur Plex : plus cherchée. Test : Tâche 3.

---

### Task 1: Migration et remise à zéro

**Files:** Create `backend/migrations/0017_saisons_envoyees.sql` ; Modify `backend/src/autosearch.ts` (`RESET_SEARCH`).

- [ ] `ALTER TABLE requests ADD COLUMN sent_seasons TEXT;` (commentaire : JSON des saisons parties saison par saison, NULL = aucune).
- [ ] `RESET_SEARCH` remet `sent_seasons = NULL`.
- [ ] `npx vitest run` vert ; commit `feat(backend): colonne des saisons envoyées`.

### Task 2: `recommendSeasons` dans `claude.ts`

**Interfaces — Produces:**
`export async function recommendSeasons(apiKey: string, rules: string, wanted: Wanted, seasons: SeasonCandidates[], fetcher: FetchLike, meter?: Meter): Promise<SeasonRecommendation>`
avec `interface SeasonCandidates { season: number; candidates: Candidate[] }` (ids uniques, `s<saison>c<i>`) et `interface SeasonRecommendation { picks: { season: number; release_id: string }[]; reason: string }`.

- [ ] Tests (`backend/test/recommend.test.ts`) : réponse `{choices:[{season:1,choice:"s1c0"},{season:2,choice:"none"}],reason}` → `picks` = `[{season:1, release_id:"s1c0"}]` ; un id d'une autre saison ou une saison non demandée est ignoré ; JSON illisible → `assistant_unavailable` ; 401 → `assistant_auth_failed`.
- [ ] Implémenter : même client, modèle et forme que `recommend` ; schéma `choices` (tableau d'objets `season` entier + `choice` chaîne) + `reason` ; consigne : une release par saison qui couvre la saison entière (pas un épisode seul), une même release peut couvrir plusieurs saisons, sinon « none » ; au plus `MAX_CANDIDATES` par saison.
- [ ] Tests verts ; commit `feat(backend): choix de Claude saison par saison`.

### Task 3: Repli par saison dans `autosearch.ts`

**Interfaces — Consumes:** `recommendSeasons` ; `wantedSeasons`, `missingSeasons`, `airedEpisodesOf` (`seasons.ts`) ; `addTorrent`.

- [ ] Tests (`backend/test/automation.test.ts`, bloc « saison par saison ») :
  - pack trouvé → un seul envoi, comme avant ;
  - pas de pack, saisons 1-2 voulues → une recherche `season=1` et `season=2`, un appel `recommendSeasons`, deux envois ; `status = in_progress`, `release_title = "A + B"`, `sent_seasons = "[1,2]"` ;
  - une saison trouvée sur deux → `in_progress`, `sent_seasons = "[1]"` ; au passage suivant (après `SEARCH_INTERVAL`), seule la saison 2 est cherchée ;
  - même release pour deux saisons → un seul envoi ;
  - saison sans épisode diffusé → pas de recherche pour elle ;
  - qBittorrent refuse le 2ᵉ envoi → `sent_seasons = "[1]"`, rien d'autre ;
  - envoi automatique coupé → pas de recherche par saison (comportement actuel) ;
  - « En cours » sans saison manquante → aucune recherche.
- [ ] Implémenter :
  - `searchDue` prend aussi `status = 'in_progress' AND media_type = 'tv' AND sent_seasons IS NOT NULL` (mêmes règles d'espacement) ;
  - `searchOne` : pour une série, `missing` = `missingSeasons(wanted, aired)` moins `sent_seasons` ; vide → `checked` sans appel ; le pack cherche `missing` (une seule → `season`) ; une demande « en cours » ne garde pas de candidat (pas d'écriture `candidate_*` si `status <> 'requested'`) ;
  - repli si Claude répond « none », `autoSend` et qBittorrent réglés, et au moins deux saisons manquantes diffusées : jusqu'à `MAX_SEASON_SEARCHES` recherches, `recommendSeasons`, envoi de chaque release distincte (arrêt au premier échec, `run.qbitFailure`) ; mise à jour `sent_seasons`, `status = 'in_progress'`, `release_title` (ancien + nouveaux, `" + "`), `torrent_hash` (gardé s'il existe, sinon le premier), `candidate_reason`, empreinte (titres de toutes les saisons + saisons manquantes).
- [ ] `npx vitest run` + `npm run check` verts ; commit `feat(backend): recherche saison par saison quand aucun pack ne convient`.

### Task 4: Docs et version

- [ ] `docs/DECISIONS.md` (section 2026-12-16), commentaire d'en-tête de `autosearch.ts`, `CHANGELOG.md` `0.33.0`, `Cargo.toml` + `cargo check`.
- [ ] `cargo fmt --check && cargo clippy --all-targets -- -D warnings && cargo test` ; commit `docs: recherche saison par saison (0.33.0)`.
