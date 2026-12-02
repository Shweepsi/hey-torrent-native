-- Import de l'historique Plex en « Vu » (2026-12-02). Aucune donnée effacée.
-- Les dates sont en secondes Unix, posées par le Worker.

-- Un titre de `plex_history` est « vu en entier » : un film dès qu'il figure
-- dans l'historique, une série quand la personne a lu tous ses épisodes
-- présents sur Plex (hors épisodes spéciaux). Seuls ces titres deviennent des
-- « Vu » dans la watchlist.
ALTER TABLE plex_history ADD COLUMN seen_all INTEGER NOT NULL DEFAULT 0 CHECK (seen_all IN (0, 1));
UPDATE plex_history SET seen_all = 1 WHERE media_type = 'movie';
-- Série : nombre d'épisodes lus sur Plex à la dernière vérification ; NULL :
-- pas encore vérifié.
ALTER TABLE plex_history ADD COLUMN episodes_total INTEGER;
-- Dernière tentative d'import qui n'a pas abouti (titre introuvable chez TMDB) :
-- pas de nouvel essai avant 24 h.
ALTER TABLE plex_history ADD COLUMN import_tried_at INTEGER;

-- Épisodes lus par compte et par série, pour savoir quand une série est vue
-- en entier. `episode_key` : `s<saison>e<épisode>`, ou `k<clé Plex>` quand
-- Plex ne donne pas les numéros. Supprimé avec le compte, ou quand le lien
-- Plex est retiré ou changé.
CREATE TABLE plex_episode_views (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  tmdb_id INTEGER NOT NULL,
  episode_key TEXT NOT NULL,
  viewed_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, tmdb_id, episode_key)
) WITHOUT ROWID;

-- Date de la première lecture complète de l'historique du compte relié ; NULL :
-- pas encore faite (les comptes déjà reliés la font au prochain passage, pour
-- relire aussi les épisodes).
ALTER TABLE users ADD COLUMN plex_import_at INTEGER;

-- D'où vient un « Vu » : `plex` pour celui que l'import a posé. Changer de
-- compte Plex retire ceux-là seulement, jamais les « Vu » posés à la main.
ALTER TABLE watchlist_items ADD COLUMN watched_source TEXT CHECK (watched_source IN ('plex'));
