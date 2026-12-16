-- Recherche saison par saison (2026-12-16). Aucune donnée effacée.
-- Saisons d'une série parties dans qBittorrent une par une, faute de pack
-- (JSON, triées) ; NULL : rien d'envoyé saison par saison. Une demande « en
-- cours » dont il manque encore des saisons reste cherchée pour elles.
ALTER TABLE requests ADD COLUMN sent_seasons TEXT;
