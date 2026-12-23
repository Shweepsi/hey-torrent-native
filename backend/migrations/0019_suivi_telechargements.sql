-- Suivi des envois et saisons en cours de diffusion (2026-12-23). Aucune donnée effacée.
-- Téléchargement d'une demande « en cours », relu chaque heure dans qBittorrent.
-- État : 'downloading', 'stuck', 'done' ou 'gone' ; NULL : jamais vu.
ALTER TABLE requests ADD COLUMN download_state TEXT;
-- Avancement de 0 à 1.
ALTER TABLE requests ADD COLUMN download_progress REAL;
-- Depuis quand ni l'état ni l'avancement n'ont changé, en secondes Unix.
ALTER TABLE requests ADD COLUMN download_since INTEGER;
-- Alerte déjà envoyée à l'administrateur pour cet état.
ALTER TABLE requests ADD COLUMN download_alerted_at INTEGER;
-- Saison annoncée alors que sa diffusion n'était pas finie : épisodes diffusés
-- ce jour-là. NULL : saison finie, ou annoncée avant cette colonne.
ALTER TABLE notified ADD COLUMN episodes INTEGER;
