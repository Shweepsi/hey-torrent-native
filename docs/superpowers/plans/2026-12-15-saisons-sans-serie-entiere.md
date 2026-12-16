# Saisons sans « Série entière » — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** une série ne se suit plus que par saisons cochées (plus de « Série entière »), avec « Tout cocher », et le Worker fige les anciennes entrées `seasons = NULL`.

**Architecture:** le Worker remplace tout `null` de série par la liste des saisons TMDB (hors 0), à l'écriture et par une conversion horaire des anciennes lignes ; les apps retirent l'option et ajoutent un bouton « Tout cocher / Tout décocher ». Le cœur Rust ne change pas (il accepte toujours `None`).

**Tech Stack:** Worker TypeScript + D1 (vitest), Jetpack Compose, SwiftUI.

**Spec:** `docs/superpowers/specs/2026-12-15-saisons-sans-serie-entiere-design.md`

## Global Constraints

- Textes en français, dans `strings.xml` et `Localizable.xcstrings`, jamais en dur.
- Jamais de suivi automatique d'une nouvelle saison ; saisons annoncées incluses dans « Tout cocher » et dans la conversion ; saison 0 exclue.
- Aucune donnée effacée ; aucune migration destructive ; aucun appel aux vrais services dans les tests (TMDB simulé par `replyToFetch`).
- Design Android validé : seul le choix des saisons change ; `DesignGuard` ne s'assouplit pas.
- Version `0.31.0` dans `Cargo.toml` (`cargo check` pour `Cargo.lock`), entrée en tête de `CHANGELOG.md`.

## Review Focus

- Fiche TMDB sans aucune saison (hors 0) : l'ajout réussit et garde `seasons = NULL` (tolérant), sans erreur. Test : Tâche 1.
- Ancienne version de l'app qui envoie `{watched: true}` sans saisons sur une série : la liste est figée, pas d'erreur. Test : Tâche 1.
- Conversion horaire quand TMDB échoue pour un titre : les autres titres du lot sont convertis, celui-ci reste `NULL` et sera retenté. Test : Tâche 2.
- Entrée retirée (`deleted_at` non nul) : non convertie. Test : Tâche 2.
- Choix des saisons rouvert sur une entrée encore `null` (pas convertie) : toutes les cases cochées. Test : Tâche 3 (Android) ; iOS par relecture.

---

### Task 1: Worker — figer les saisons à l'écriture

**Files:**
- Modify: `backend/src/watchlist.ts`
- Test: `backend/test/watchlist.test.ts`

**Interfaces:**
- Produces: `export function allSeasons(seasons: Set<number>): number[] | null` (dans `watchlist.ts`) : saisons > 0 triées ; `null` si aucune.

- [ ] **Step 1: tests qui échouent** dans `watchlist.test.ts` (fiche `SEVERANCE` : saisons 0, 1, 2) :
  - `it("fige une série ajoutée sans saisons sur ses saisons TMDB")` : `PUT /v1/watchlist/tv/95396` `{}` → `item.seasons` vaut `[1, 2]`.
  - `it("fige aussi un « Vu » envoyé sans saisons")` : `PUT … {watched: true}` → `[1, 2]`.
  - `it("garde null quand la fiche n'a aucune saison")` : fiche tv sans `seasons` → 200 et `item.seasons` `null`.
  - Le test existant qui attend `null` pour « série entière » est mis à jour vers `[1, 2]`.
- [ ] **Step 2:** `cd backend && npx vitest run test/watchlist.test.ts` → les nouveaux tests échouent.
- [ ] **Step 3:** dans `put()`, après `readTmdbTitle`, `const scope = mediaType === "tv" ? (seasons ?? allSeasons(tmdb.seasons)) : null;` et utiliser `scope` partout où `seasons` était passé (`itemUpsert`, `reopenIfMissing`). Mettre à jour le commentaire de `parseSeasons` (« absent ou `null` → toutes les saisons de la fiche »).
- [ ] **Step 4:** même commande → PASS ; puis `npx vitest run` et `npm run check` entiers verts (adapter `admin.test.ts`/`automation.test.ts` seulement s'ils passaient par un PUT sans saisons).
- [ ] **Step 5:** commit `feat(backend): fige les saisons d'une série ajoutée sans choix`.

### Task 2: Worker — conversion horaire des anciennes entrées

**Files:**
- Modify: `backend/src/watchlist.ts`, `backend/src/autosearch.ts`
- Test: `backend/test/automation.test.ts`

**Interfaces:**
- Consumes: `allSeasons` (Tâche 1).
- Produces: `export async function freezeWholeSeries(env: Env, fetcher: FetchLike, now: number): Promise<number>` : convertit au plus `FREEZE_BATCH = 40` lignes `media_type = 'tv' AND seasons IS NULL AND deleted_at IS NULL`, plus anciennes d'abord ; renvoie le nombre converti.

- [ ] **Step 1: tests qui échouent** dans `automation.test.ts` :
  - `it("fige les séries « entières » existantes")` : insérer une ligne `seasons = NULL` pour la série 202 (saisons 1-3 dans la fiche simulée) → après `runAutomation`, `seasons` vaut `"[1,2,3]"` et `updated_at` vaut `NOW`.
  - `it("laisse une entrée retirée")` : ligne avec `deleted_at` → reste `NULL`.
  - `it("passe un titre dont TMDB échoue")` : deux lignes, la fiche de l'une répond 500 → l'autre est convertie, la première reste `NULL`.
  - `it("tourne sans administrateur")` : conversion faite même sans réglages admin.
- [ ] **Step 2:** `npx vitest run test/automation.test.ts` → échec.
- [ ] **Step 3:** implémenter `freezeWholeSeries` (fiche via `cachedTmdb`, une erreur par titre attrapée et ignorée) ; l'appeler dans `runAutomation` juste après `alertsDue`, dans son propre `try` (comme les alertes, avant le test `adminId`). `UPDATE … SET seasons = ?, updated_at = ? WHERE … AND seasons IS NULL` (n'écrase pas un choix fait entre-temps). Pas d'appel à `researchIfScopeChanged`.
- [ ] **Step 4:** `npx vitest run` et `npm run check` → verts.
- [ ] **Step 5:** commit `feat(backend): fige une fois les séries « entières » existantes`.

### Task 3: Android — « Tout cocher » à la place de « Série entière »

**Files:**
- Modify: `android/app/src/main/java/app/heywatchlist/ui/watchlist/WatchlistPanel.kt` (`SeasonPicker`), `…/WatchlistText.kt` (`seasonsLabel`), `android/app/src/main/res/values/strings.xml`
- Test: `android/app/src/test/java/app/heywatchlist/ui/watchlist/` (nouveau `SeasonPickerTest.kt` si les tests Compose Robolectric du dossier le permettent, sinon logique pure extraite)

**Interfaces:**
- Produces: `internal fun initialSeasons(initial: List<Int>?, choices: List<Int>): Set<Int>` (= `initial` ou, si `null`, toutes les `choices`) et `internal fun toggleAll(chosen: Set<Int>, choices: List<Int>): Set<Int>` (vide si tout est coché, sinon tout).

- [ ] **Step 1: tests qui échouent** : `initialSeasons(null, listOf(1,2,3)) == setOf(1,2,3)` ; `initialSeasons(listOf(2), …) == setOf(2)` ; `toggleAll(setOf(1), listOf(1,2)) == setOf(1,2)` ; `toggleAll(setOf(1,2), listOf(1,2)) == emptySet()`.
- [ ] **Step 2:** `./gradlew testPublicDebugUnitTest --tests '*SeasonPicker*'` → échec.
- [ ] **Step 3:** `SeasonPicker` : supprimer `whole` et la ligne « Série entière » ; en tête, un `HeyButton(kind = Link)` « Tout cocher » / « Tout décocher » (`watchlist_select_all`, `watchlist_select_none`) ; « Ajouter » actif si `chosen` non vide, envoie `chosen.sorted()`. `seasonsLabel` : `entry.seasons ?: return null`. Retirer `watchlist_whole_series` de `strings.xml`.
- [ ] **Step 4:** `./gradlew testPublicDebugUnitTest testAdminDebugUnitTest assembleAdminDebug` → vert (CI si la machine ne peut pas).
- [ ] **Step 5:** commit `feat(android): « Tout cocher » remplace « Série entière »`.

### Task 4: iOS — même changement

**Files:**
- Modify: `ios/HeyWatchlist/UI/WatchlistSection.swift` (`SeasonPickerSheet`), `ios/HeyWatchlist/UI/WatchlistText.swift` (`seasonsText`), `ios/HeyWatchlist/Resources/Localizable.xcstrings`

- [ ] **Step 1:** `SeasonPickerSheet` : supprimer `whole` et son `Toggle` ; `chosen` initialisé à `initial` ou, si `nil`, à toutes les saisons ; un `Button` « Tout cocher » / « Tout décocher » en tête de la section des saisons (`watchlist.selectAll`, `watchlist.selectNone`) ; « Ajouter » désactivé si `chosen` est vide, envoie `chosen.sorted()`. `seasonsText` : `guard let seasons else { return nil }`. Retirer `watchlist.wholeSeries` du catalogue, ajouter les deux nouvelles clés (`fr`, `translated`).
- [ ] **Step 2:** vérification par la CI iOS (pas de Mac ici) ; relecture : aucune référence restante à `wholeSeries` (`grep -rn wholeSeries ios` vide).
- [ ] **Step 3:** commit `feat(ios): « Tout cocher » remplace « Série entière »`.

### Task 5: Docs et version

**Files:**
- Modify: `docs/DECISIONS.md`, `CHANGELOG.md`, `Cargo.toml`, `Cargo.lock`

- [ ] **Step 1:** `DECISIONS.md` : nouvelle section « Décidé le 2026-12-15 : saisons sans « Série entière » » (les quatre décisions du spec + effets connus) ; renvois sous « Décidé au jalon 4 » (`null` = série entière) et sous la règle « toute la série » du 2026-11-28.
- [ ] **Step 2:** version `0.31.0`, `cargo check`, entrée `## [0.31.0] - 2026-12-15` en tête du `CHANGELOG.md`.
- [ ] **Step 3:** `cargo fmt --check && cargo clippy --all-targets -- -D warnings && cargo test` → vert (le cœur n'a pas changé).
- [ ] **Step 4:** commit `docs: saisons sans « Série entière » (0.31.0)`, puis cocher la ligne dans `/mnt/project-files/heywatchlist/todo-idees.md` seulement si Loïc l'y a mise (sinon rien).
