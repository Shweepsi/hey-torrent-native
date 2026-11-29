-- Découverte personnalisée (2026-11-29) : badge « Sur Plex », rangées « Pour
-- toi » et « Arrivé récemment sur Plex ».

-- Date d'ajout du titre dans Plex (secondes Unix), telle que Plex la donne à
-- la lecture de la bibliothèque ; pour une arrivée de webhook, l'heure de
-- l'arrivée. `first_seen_at` ne convient pas : la première lecture donne la
-- même date à toute la bibliothèque. NULL : ligne écrite avant cette migration,
-- complétée à la prochaine lecture.
ALTER TABLE library ADD COLUMN added_at INTEGER;
CREATE INDEX library_added ON library(added_at);
