-- Comptes libres (2026-12-02) : « Vu » et notifications. Aucune donnée
-- effacée (la remise à zéro de la 0014 était la dernière). Dates en secondes
-- Unix.

-- 1 : un titre vu reste une entrée de la watchlist, marquée : il sort de la
-- liste « à voir », nourrit l'IA et n'est plus proposé. Jamais pour une
-- entrée rattachée à une demande (mode Plex).
ALTER TABLE watchlist_items ADD COLUMN watched_at INTEGER;

-- 2 : dernier état connu des titres suivis par les comptes libres, pour les
-- notifications « arrive en streaming en France » et « nouvelle saison ». Une
-- ligne par titre, partagée par tous ceux qui le suivent.
CREATE TABLE title_alerts (
  media_type TEXT NOT NULL CHECK (media_type IN ('movie', 'tv')),
  tmdb_id INTEGER NOT NULL,
  -- Une offre en streaming (abonnement, gratuit, avec publicité) en France.
  streaming INTEGER NOT NULL CHECK (streaming IN (0, 1)),
  -- Série : dernière saison dont un épisode est sorti ; NULL pour un film.
  last_season INTEGER,
  checked_at INTEGER NOT NULL,
  -- Dernière notification « arrive en streaming », contre les allers-retours.
  streaming_notified_at INTEGER,
  PRIMARY KEY (media_type, tmdb_id)
) WITHOUT ROWID;
CREATE INDEX title_alerts_checked ON title_alerts(checked_at);
