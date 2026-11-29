-- Lien « Ouvrir dans Plex » et recherche avec l'IA (2026-11-29).

-- Identifiant du serveur Plex (`/identity`), lu à chaque lecture de la
-- bibliothèque : avec la clé Plex d'un titre (`library.rating_key`), il forme
-- le lien qui ouvre ce titre dans Plex. Ce n'est pas un secret.
ALTER TABLE automation ADD COLUMN plex_machine_id TEXT;

-- L'invité a répondu à la demande d'accord pour « Choisi pour toi » (oui ou
-- non) : l'app ne la lui repose plus d'elle-même. NULL : jamais répondu.
ALTER TABLE users ADD COLUMN ai_consent_answered_at INTEGER;
-- Un accord déjà donné (v0.15.0) est une réponse : la feuille ne s'ouvre pas.
UPDATE users SET ai_consent_answered_at = ai_consent_at WHERE ai_consent_at IS NOT NULL;

-- Recherches avec l'IA faites par chaque compte, pour la limite par jour.
-- La phrase tapée n'est pas gardée.
CREATE TABLE ai_searches (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  searched_at INTEGER NOT NULL
);
CREATE INDEX ai_searches_by_user ON ai_searches(user_id, searched_at);
