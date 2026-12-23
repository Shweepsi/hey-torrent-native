-- Saisons qu'une personne a marquées « vues » dans une série dont elle attend
-- la suite (2026-12-23). Liste JSON de numéros ; NULL : aucune. Aucune donnée effacée.
ALTER TABLE watchlist_items ADD COLUMN seen_seasons TEXT;
