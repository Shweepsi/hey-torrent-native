-- Remise à zéro avant l'ouverture au public (choix du propriétaire,
-- 2026-12-02). Les comptes de la période de test partent avec tout ce qui leur
-- appartient : chacun se reconnecte en compte libre, et l'administrateur
-- associe de nouveau son cercle. Toutes les watchlists et demandes repartent
-- de zéro, statistiques comprises.
-- Restent : le compte administrateur et ses sessions, les réglages chiffrés
-- des serveurs, le jeton des webhooks, la bibliothèque Plex, les adresses
-- associées d'avance, l'historique Plex et « Choisi pour toi » de
-- l'administrateur, le coût de Claude et le cache TMDB.
-- Sur une base neuve (tests, nouvelle installation), rien n'est effacé.

DELETE FROM watchlist_items;
DELETE FROM requests;
DELETE FROM notified;

-- Les tables qui dépendent d'un compte d'abord : rien ne repose sur les
-- suppressions en cascade.
DELETE FROM devices WHERE user_id NOT IN (SELECT id FROM users WHERE role = 'admin');
DELETE FROM sessions WHERE user_id NOT IN (SELECT id FROM users WHERE role = 'admin');
DELETE FROM identities WHERE user_id NOT IN (SELECT id FROM users WHERE role = 'admin');
DELETE FROM credentials WHERE user_id NOT IN (SELECT id FROM users WHERE role = 'admin');
DELETE FROM plex_history WHERE user_id NOT IN (SELECT id FROM users WHERE role = 'admin');
DELETE FROM picks WHERE user_id NOT IN (SELECT id FROM users WHERE role = 'admin');
DELETE FROM ai_searches;
DELETE FROM users WHERE role <> 'admin';
