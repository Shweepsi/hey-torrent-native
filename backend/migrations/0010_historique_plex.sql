-- Historique Plex par invité et choix de Claude (2026-11-29).
-- Les dates sont en secondes Unix, posées par le Worker.

-- Identifiant Plex d'un titre de la bibliothèque : l'historique de Plex ne
-- donne que lui, il faut le ramener à un identifiant TMDB.
ALTER TABLE library ADD COLUMN rating_key TEXT;
CREATE INDEX library_rating_key ON library(rating_key);

-- Compte Plex de l'invité sur le serveur de l'administrateur, choisi par
-- l'administrateur dans la liste des comptes du serveur.
ALTER TABLE users ADD COLUMN plex_account_id INTEGER;
ALTER TABLE users ADD COLUMN plex_account_name TEXT;
-- Accord de l'invité pour que son historique soit envoyé à Claude ; NULL :
-- pas d'accord (jamais donné, ou retiré).
ALTER TABLE users ADD COLUMN ai_consent_at INTEGER;
-- Dernier essai de choix par Claude pour ce compte (réussi ou non).
ALTER TABLE users ADD COLUMN picks_checked_at INTEGER;

-- Titres que l'invité a regardés (ou commencés) sur Plex : un film, ou une
-- série dès un épisode. Supprimé avec le compte, ou quand le lien est retiré.
CREATE TABLE plex_history (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  media_type TEXT NOT NULL CHECK (media_type IN ('movie', 'tv')),
  tmdb_id INTEGER NOT NULL,
  viewed_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, media_type, tmdb_id)
);
CREATE INDEX plex_history_recent ON plex_history(user_id, viewed_at);

-- Titres choisis par Claude pour un invité qui a donné son accord (JSON : une
-- liste de titres au format des listes TMDB). Supprimé avec le compte, quand
-- l'accord est retiré ou quand le lien est retiré.
CREATE TABLE picks (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  titles TEXT NOT NULL,
  generated_at INTEGER NOT NULL
);
