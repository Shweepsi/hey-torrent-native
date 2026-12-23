-- Relance unique de l'accord IA (2026-12-23). Aucune donnée effacée d'autre
-- que la date de réponse. L'app repose sa question (« Suggestions de l'IA »)
-- à l'ouverture à qui a répondu non, ou a désactivé l'IA depuis. Rien n'est
-- activé : sans nouveau oui, rien ne part chez Anthropic. Le compte de
-- démonstration des relecteurs reste tel quel.
UPDATE users SET ai_consent_answered_at = NULL
WHERE ai_consent_at IS NULL AND ai_consent_answered_at IS NOT NULL AND status = 'active' AND id <> 'demo';
