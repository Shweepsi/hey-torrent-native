-- Statistiques de l'espace admin, surveillance des services et coût de Claude
-- (choix du propriétaire, 2026-12-01). Aucune nouvelle donnée personnelle :
-- des dates de demandes, des états de services et des compteurs.

-- Arrivée sur Plex d'une demande, pour le délai entre demande et arrivée.
-- Les demandes déjà disponibles prennent leur dernier changement d'état.
ALTER TABLE requests ADD COLUMN available_at INTEGER;
UPDATE requests SET available_at = updated_at WHERE status = 'available';

-- Dernier passage de la tâche horaire du Worker (elle tourne-t-elle encore ?).
ALTER TABLE automation ADD COLUMN ran_at INTEGER;

-- Services en panne vus par la tâche horaire : depuis quand, et si
-- l'administrateur a déjà été prévenu (une seule alerte par panne). La ligne
-- disparaît quand le service répond de nouveau.
CREATE TABLE service_alerts (
  service TEXT PRIMARY KEY CHECK (service IN ('plex', 'sources', 'assistant')),
  failing_since INTEGER NOT NULL,
  alerted_at INTEGER
);

-- Consommation de Claude par mois (UTC, `AAAA-MM`) et par usage : jetons et
-- coût estimé en millionièmes de dollar. Ni texte envoyé, ni compte.
CREATE TABLE ai_usage (
  month TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('recommend', 'picks', 'ask')),
  calls INTEGER NOT NULL DEFAULT 0,
  input_tokens INTEGER NOT NULL DEFAULT 0,
  output_tokens INTEGER NOT NULL DEFAULT 0,
  cache_write_tokens INTEGER NOT NULL DEFAULT 0,
  cache_read_tokens INTEGER NOT NULL DEFAULT 0,
  cost_micros INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (month, kind)
);
