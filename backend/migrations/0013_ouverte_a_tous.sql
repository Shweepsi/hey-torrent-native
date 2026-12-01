-- App ouverte à tous (2026-12-01) : un nouveau compte est actif tout de suite.
-- Le « mode Plex » (watchlist = demandes à l'administrateur, « Sur Plex »,
-- notifications de disponibilité) ne vaut que pour les comptes que
-- l'administrateur associe lui-même ; les autres gardent une watchlist
-- personnelle. Les dates sont en secondes Unix.

-- 1 : compte associé par l'administrateur (mode Plex).
ALTER TABLE users ADD COLUMN plex_mode INTEGER NOT NULL DEFAULT 0;
-- Le cercle actuel ne voit aucun changement. Un compte bloqué qui a encore des
-- demandes reste du cercle : débloqué, il les retrouve.
UPDATE users SET plex_mode = 1
WHERE status = 'active'
   OR id IN (SELECT user_id FROM watchlist_items WHERE request_id IS NOT NULL);
-- Plus d'attente : un compte en attente devient un compte libre.
UPDATE users SET status = 'active', status_changed_at = unixepoch(), updated_at = unixepoch()
  WHERE status = 'pending';

-- Titre, affiche et année gardés sur l'entrée elle-même : une entrée d'un
-- compte libre n'a pas de demande, et une association transforme ces entrées
-- en demandes sans relire TMDB.
ALTER TABLE watchlist_items ADD COLUMN title TEXT;
ALTER TABLE watchlist_items ADD COLUMN poster_path TEXT;
ALTER TABLE watchlist_items ADD COLUMN year INTEGER;
UPDATE watchlist_items SET
  title = (SELECT r.title FROM requests r WHERE r.id = watchlist_items.request_id),
  poster_path = (SELECT r.poster_path FROM requests r WHERE r.id = watchlist_items.request_id),
  year = (SELECT r.year FROM requests r WHERE r.id = watchlist_items.request_id)
  WHERE request_id IS NOT NULL;

-- Créations de compte par adresse IP, pour la limite par jour. Seul le
-- condensé SHA-256 de l'adresse est gardé, 24 h au plus.
CREATE TABLE sign_ups (
  ip_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX sign_ups_by_ip ON sign_ups(ip_hash, created_at);
