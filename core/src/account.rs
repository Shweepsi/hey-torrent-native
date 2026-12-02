//! Compte HeyWatchlist : connexion Apple ou Google, accès sur validation de
//! l'administrateur, session
//! (jeton d'accès court, jeton de rafraîchissement renouvelé automatiquement),
//! déconnexion et suppression du compte.
//!
//! Les jetons ne sont jamais journalisés. Le jeton de rafraîchissement et le
//! profil sont confiés à un [`SessionStore`] fourni par l'app (Keychain sur
//! iPhone, Keystore sur Android) ; le jeton d'accès ne vit qu'en mémoire.

use std::sync::Arc;
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tokio::sync::Mutex;

use crate::api::{
    self, ApiFailure, BaseUrl, ConfigResponse, MeResponse, PostersResponse, RefreshError,
    SignInResponse, TokenPair, WireUser,
};

/// Erreur d'une opération de compte. L'interface traduit chaque cas en
/// français ; le texte ci-dessous ne sert qu'aux journaux.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum AccountError {
    /// Pas de réseau, serveur injoignable ou délai dépassé.
    #[error("network unavailable")]
    Network,
    /// Le serveur a refusé le jeton d'Apple ou de Google : recommencer.
    #[error("identity token rejected")]
    InvalidIdentity,
    /// Session absente, expirée ou révoquée : se reconnecter.
    #[error("signed out")]
    SignedOut,
    /// Action réservée à l'administrateur, ou code d'amorçage refusé.
    #[error("forbidden")]
    Forbidden,
    /// Connexion Google pas encore configurée sur le serveur, ou service
    /// d'Apple ou de Google injoignable.
    #[error("provider unavailable")]
    ProviderUnavailable,
    /// La personne a fermé la fenêtre de connexion.
    #[error("cancelled")]
    Cancelled,
    /// Erreur du serveur (5xx).
    #[error("server error")]
    Server,
    /// Adresse du serveur absente ou invalide dans l'app.
    #[error("invalid configuration")]
    InvalidConfiguration,
    /// Réponse imprévue (format, statut).
    #[error("unexpected response")]
    Unexpected,
    /// Défaillance interne.
    #[error("internal error")]
    Internal,
}

/// Rôle du compte.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum UserRole {
    Admin,
    Member,
}

/// Accès du compte à l'app. Tout nouveau compte est actif ; l'administrateur
/// peut le bloquer.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AccessStatus {
    /// Accès accordé : l'app entière.
    Active,
    /// Compte suspendu par l'administrateur ; aussi tout état inconnu
    /// (version future du serveur).
    Refused,
}

/// Ce que l'app affiche du compte connecté.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UserProfile {
    pub id: String,
    /// Prénom, s'il est connu (Apple ne le donne qu'à la première connexion).
    pub display_name: Option<String>,
    pub role: UserRole,
    pub access: AccessStatus,
    /// Compte associé par l'administrateur (mode Plex) : sa watchlist fait des
    /// demandes, il voit « Sur Plex » et reçoit les notifications. Faux :
    /// compte libre, watchlist personnelle, rien de Plex.
    pub plex_mode: bool,
    /// Compte rattaché à Apple : sa suppression demande de révoquer Apple.
    pub has_apple: bool,
    /// L'administrateur a relié ce compte à un compte Plex : son historique
    /// Plex sert à ses recommandations, et l'accord ci-dessous peut se donner.
    pub plex_linked: bool,
    /// Accord donné pour que l'historique Plex et la watchlist soient envoyés
    /// à Claude, qui choisit alors les titres de « Choisi pour toi ».
    pub ai_consent: bool,
    /// La personne a déjà répondu (oui ou non) à la demande d'accord : l'app
    /// ne la lui présente plus d'elle-même (la carte de Réglages reste).
    pub ai_consent_answered: bool,
    /// Adresse e-mail du compte, si le fournisseur en a donné une.
    pub email: Option<String>,
    /// Nom du compte Plex relié par l'administrateur (`None` sans lien).
    pub plex_account_name: Option<String>,
}

/// Fournisseur d'identité.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum IdentityProvider {
    Apple,
    Google,
}

impl IdentityProvider {
    fn wire(self) -> &'static str {
        match self {
            Self::Apple => "apple",
            Self::Google => "google",
        }
    }
}

/// Nonce d'une connexion. `raw` part au serveur avec le jeton ; le
/// fournisseur reçoit `sha256` (Apple) ou `raw` (Google), et le recopie dans
/// le jeton qu'il signe.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SignInNonce {
    pub raw: String,
    /// SHA-256 hexadécimal de `raw`, à passer à « Se connecter avec Apple ».
    pub sha256: String,
}

/// Nouveau nonce aléatoire pour une connexion.
#[uniffi::export]
pub fn new_sign_in_nonce() -> Result<SignInNonce, AccountError> {
    let raw = random_token(32)?;
    let sha256 = sha256_hex(&raw);
    Ok(SignInNonce { raw, sha256 })
}

pub(crate) fn random_token(bytes: usize) -> Result<String, AccountError> {
    use base64::Engine;
    let mut buffer = vec![0u8; bytes];
    getrandom::fill(&mut buffer).map_err(|_| AccountError::Internal)?;
    Ok(base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(buffer))
}

pub(crate) fn sha256_hex(value: &str) -> String {
    Sha256::digest(value.as_bytes())
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect()
}

/// Demande de connexion, après la fenêtre d'Apple ou de Google.
#[derive(Debug, Clone, uniffi::Record)]
pub struct SignInRequest {
    pub provider: IdentityProvider,
    /// Jeton d'identité (JWT) délivré par Apple ou Google.
    pub id_token: String,
    /// `SignInNonce::raw` utilisé pour obtenir ce jeton.
    pub nonce: String,
    /// Prénom donné par Apple (seulement à la première autorisation).
    pub given_name: Option<String>,
}

/// Identifiants OAuth publics de Google, donnés par le serveur.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GoogleClientIds {
    /// Client « Application Web » : `serverClientId` du Credential Manager d'Android.
    pub web: Option<String>,
    /// Client « iOS » : connexion Google sur iPhone.
    pub ios: Option<String>,
}

/// Réglages publics du service, lus au lancement (sans compte).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ServiceInfo {
    /// Cette version de l'app n'est plus acceptée par le serveur : l'app
    /// demande de la mettre à jour avant tout.
    pub update_required: bool,
    /// Adresse e-mail de contact (assistance, compte suspendu, plantage),
    /// `None` si le serveur n'en donne pas de valable.
    pub contact_email: Option<String>,
}

/// Version `majeur.mineur.correctif`, `None` si elle ne se lit pas.
fn version_triplet(raw: &str) -> Option<(u64, u64, u64)> {
    let mut parts = raw.trim().split('.').map(|part| part.parse::<u64>().ok());
    let triplet = (parts.next()??, parts.next()??, parts.next()??);
    parts.next().is_none().then_some(triplet)
}

/// La version `current` de l'app est plus ancienne que `minimum`. Une version
/// illisible n'exige jamais de mise à jour.
fn older_than(current: &str, minimum: &str) -> bool {
    match (version_triplet(current), version_triplet(minimum)) {
        (Some(current), Some(minimum)) => current < minimum,
        _ => false,
    }
}

/// Adresse e-mail plausible (une seule `@`, un point après, aucun blanc), ou `None`.
fn plausible_email(raw: Option<&str>) -> Option<String> {
    let value = raw?.trim();
    let (local, domain) = value.split_once('@')?;
    let plain = !local.is_empty()
        && domain.contains('.')
        && !domain.starts_with('.')
        && !domain.ends_with('.')
        && !domain.contains('@')
        && value.len() <= 254
        && !value.chars().any(|c| c.is_whitespace() || c.is_control());
    plain.then(|| value.to_owned())
}

/// Lieu où l'app garde la session entre deux lancements (Keychain, Keystore).
/// La valeur est opaque : l'app la range telle quelle, chiffrée.
#[uniffi::export(with_foreign)]
pub trait SessionStore: Send + Sync {
    fn load(&self) -> Option<String>;
    fn save(&self, value: String);
    fn clear(&self);
}

/// Ce qui est confié au [`SessionStore`].
#[derive(Serialize, Deserialize)]
struct StoredSession {
    refresh_token: String,
    user: WireUser,
}

struct AccessToken {
    value: String,
    /// Moment à partir duquel on le renouvelle (un peu avant son expiration).
    renew_at: Instant,
}

struct Session {
    refresh_token: String,
    user: WireUser,
    access: Option<AccessToken>,
}

/// Marge avant expiration à partir de laquelle le jeton d'accès est renouvelé.
const RENEW_MARGIN: Duration = Duration::from_secs(60);
/// Taille des affiches du décor de connexion.
const WELCOME_POSTER_SIZE: &str = "w342";

/// Compte de l'app. Un seul par processus suffit ; ses méthodes peuvent être
/// appelées en parallèle (le rafraîchissement est sérialisé).
#[derive(uniffi::Object)]
pub struct Account {
    pub(crate) base: BaseUrl,
    http: reqwest::Client,
    store: Arc<dyn SessionStore>,
    session: Mutex<Option<Session>>,
    /// Derniers réglages publics lus : un échec de lecture ne les efface pas.
    service: Mutex<Option<ServiceInfo>>,
}

#[uniffi::export(async_runtime = "tokio")]
impl Account {
    /// `base_url` : adresse HTTPS de l'API (`https://…workers.dev`).
    /// La session gardée dans `store` est reprise, sans appel réseau.
    #[uniffi::constructor]
    pub fn new(base_url: String, store: Arc<dyn SessionStore>) -> Result<Arc<Self>, AccountError> {
        let base = BaseUrl::parse(&base_url)?;
        let http = api::http_client()?;
        // Une valeur illisible (ancienne version, corruption) est oubliée.
        let session = match store.load() {
            Some(raw) => match serde_json::from_str::<StoredSession>(&raw) {
                Ok(stored) => Some(Session {
                    refresh_token: stored.refresh_token,
                    user: stored.user,
                    access: None,
                }),
                Err(_) => {
                    store.clear();
                    None
                }
            },
            None => None,
        };
        Ok(Arc::new(Self {
            base,
            http,
            store,
            session: Mutex::new(session),
            service: Mutex::new(None),
        }))
    }

    /// Compte connecté d'après la session gardée, sans appel réseau.
    pub async fn current_user(&self) -> Option<UserProfile> {
        self.session.lock().await.as_ref().map(|s| s.user.profile())
    }

    /// Identifiants OAuth de Google que le serveur accepte.
    pub async fn google_client_ids(&self) -> Result<GoogleClientIds, AccountError> {
        let response = self
            .http
            .get(self.base.join("/v1/config"))
            .send()
            .await
            .map_err(api::transport_error)?;
        let config: ConfigResponse = api::read(response).await?;
        Ok(GoogleClientIds {
            web: config.google_web_client_id.filter(|id| !id.is_empty()),
            ios: config.google_ios_client_id.filter(|id| !id.is_empty()),
        })
    }

    /// Réglages publics du service. Jamais d'échec : sans réponse lisible, les
    /// derniers lus pendant ce lancement (une coupure de réseau ne rouvre pas
    /// l'app à une version refusée et n'efface pas le contact) ; sinon aucune
    /// mise à jour exigée et aucune adresse de contact.
    pub async fn service_info(&self) -> ServiceInfo {
        let config = match self.http.get(self.base.join("/v1/config")).send().await {
            Ok(response) => api::read::<ConfigResponse>(response).await.ok(),
            Err(_) => None,
        };
        let mut last = self.service.lock().await;
        let Some(config) = config else {
            return last.clone().unwrap_or(ServiceInfo {
                update_required: false,
                contact_email: None,
            });
        };
        let info = ServiceInfo {
            update_required: config
                .min_app_version
                .as_deref()
                .is_some_and(|minimum| older_than(env!("CARGO_PKG_VERSION"), minimum)),
            contact_email: plausible_email(config.contact_email.as_deref()),
        };
        *last = Some(info.clone());
        info
    }

    /// Affiches en tendance (adresses d'images TMDB), pour le décor de l'écran
    /// de connexion. Sans compte ; une entrée illisible est ignorée.
    pub async fn welcome_posters(&self) -> Result<Vec<String>, AccountError> {
        let response = self
            .http
            .get(self.base.join("/v1/posters"))
            .send()
            .await
            .map_err(api::transport_error)?;
        let body: PostersResponse = api::read(response).await?;
        Ok(body
            .posters
            .iter()
            .filter_map(|path| crate::tmdb::image_url(path.as_str(), WELCOME_POSTER_SIZE))
            .collect())
    }

    /// Connexion avec le jeton d'Apple ou de Google. Une personne inconnue du
    /// serveur obtient un compte libre, actif tout de suite.
    pub async fn sign_in(&self, request: SignInRequest) -> Result<UserProfile, AccountError> {
        let body = serde_json::json!({
            "provider": request.provider.wire(),
            "id_token": request.id_token,
            "nonce": request.nonce,
            "given_name": request.given_name.filter(|n| !n.trim().is_empty()),
        });
        let response = self
            .http
            .post(self.base.join("/v1/auth/sign-in"))
            .json(&body)
            .send()
            .await
            .map_err(api::transport_error)?;
        self.open_session(response).await
    }

    /// Connexion au compte de démonstration avec le code que l'administrateur
    /// donne aux relecteurs d'Apple et de Google (notes de revue), sans compte
    /// Apple ni Google. [`AccountError::Forbidden`] si le code est refusé ou
    /// si la démonstration n'est pas ouverte sur ce serveur.
    pub async fn sign_in_with_demo_code(&self, code: String) -> Result<UserProfile, AccountError> {
        let code = code.trim();
        if code.is_empty() {
            return Err(AccountError::Forbidden);
        }
        let response = self
            .http
            .post(self.base.join("/v1/auth/demo"))
            .json(&serde_json::json!({ "code": code }))
            .send()
            .await
            .map_err(api::transport_error)?;
        self.open_session(response).await
    }

    /// Profil à jour depuis le serveur (le prénom, le rôle, l'accès). Renouvelle la
    /// session si besoin ; [`AccountError::SignedOut`] si elle a expiré.
    pub async fn refresh_profile(&self) -> Result<UserProfile, AccountError> {
        let response = self
            .authorized(|http, token| http.get(self.base.join("/v1/me")).bearer_auth(token))
            .await?;
        let me: MeResponse = api::read(response).await?;
        let profile = me.user.profile();
        let mut guard = self.session.lock().await;
        if let Some(session) = guard.as_mut() {
            session.user = me.user;
        }
        self.persist(guard.as_ref());
        Ok(profile)
    }

    /// Donne ou retire l'accord pour l'envoi de l'historique Plex et de la
    /// watchlist à Claude. Retiré, le serveur efface les choix qu'il gardait.
    /// Rend le profil à jour.
    pub async fn set_ai_consent(&self, granted: bool) -> Result<UserProfile, AccountError> {
        let body = serde_json::json!({ "granted": granted });
        let response = self
            .authorized(|http, token| {
                http.put(self.base.join("/v1/me/ai-consent"))
                    .bearer_auth(token)
                    .json(&body)
            })
            .await?;
        let me: MeResponse = api::read(response).await?;
        let profile = me.user.profile();
        let mut guard = self.session.lock().await;
        if let Some(session) = guard.as_mut() {
            session.user = me.user;
        }
        self.persist(guard.as_ref());
        Ok(profile)
    }

    /// Déconnexion de cet appareil. La session locale est toujours effacée,
    /// même sans réseau ; le serveur est prévenu si possible.
    pub async fn sign_out(&self) {
        let session = self.session.lock().await.take();
        self.store.clear();
        if let Some(session) = session {
            let body = serde_json::json!({ "refresh_token": session.refresh_token });
            // Sans réseau, la session expirera d'elle-même côté serveur.
            let _ = self
                .http
                .post(self.base.join("/v1/auth/sign-out"))
                .json(&body)
                .send()
                .await;
        }
    }

    /// Supprime définitivement le compte et ses données sur le serveur, puis
    /// la session locale. Sur iPhone, `apple_authorization_code` (une nouvelle
    /// autorisation Apple) permet au serveur de révoquer la connexion Apple.
    pub async fn delete_account(
        &self,
        apple_authorization_code: Option<String>,
    ) -> Result<(), AccountError> {
        let body = serde_json::json!({
            "apple_authorization_code": apple_authorization_code.filter(|c| !c.is_empty()),
        });
        let response = self
            .authorized(|http, token| {
                http.delete(self.base.join("/v1/me"))
                    .bearer_auth(token)
                    .json(&body)
            })
            .await?;
        api::read_empty(response).await?;
        self.session.lock().await.take();
        self.store.clear();
        Ok(())
    }
}

impl Account {
    /// Garde la session renvoyée par une connexion et rend le profil.
    async fn open_session(&self, response: reqwest::Response) -> Result<UserProfile, AccountError> {
        let signed_in: SignInResponse = api::read(response).await?;
        let profile = signed_in.user.profile();
        let mut guard = self.session.lock().await;
        *guard = Some(self.session_from(signed_in.tokens, signed_in.user));
        self.persist(guard.as_ref());
        Ok(profile)
    }

    fn session_from(&self, tokens: TokenPair, user: WireUser) -> Session {
        let lifetime = Duration::from_secs(tokens.access_expires_in).saturating_sub(RENEW_MARGIN);
        Session {
            refresh_token: tokens.refresh_token,
            user,
            access: Some(AccessToken {
                value: tokens.access_token,
                renew_at: Instant::now() + lifetime,
            }),
        }
    }

    fn persist(&self, session: Option<&Session>) {
        match session {
            Some(session) => {
                let stored = StoredSession {
                    refresh_token: session.refresh_token.clone(),
                    user: session.user.clone(),
                };
                match serde_json::to_string(&stored) {
                    Ok(value) => self.store.save(value),
                    Err(_) => self.store.clear(),
                }
            }
            None => self.store.clear(),
        }
    }

    /// Jeton d'accès valide, renouvelé si besoin (`force` : même s'il semble
    /// encore valable, après un refus du serveur).
    async fn access_token(&self, force: bool) -> Result<String, AccountError> {
        let mut guard = self.session.lock().await;
        let Some(session) = guard.as_mut() else {
            return Err(AccountError::SignedOut);
        };
        if !force
            && let Some(access) = &session.access
            && Instant::now() < access.renew_at
        {
            return Ok(access.value.clone());
        }

        let body = serde_json::json!({ "refresh_token": session.refresh_token });
        let response = self
            .http
            .post(self.base.join("/v1/auth/refresh"))
            .json(&body)
            .send()
            .await
            .map_err(api::transport_error)?;
        match api::read_refresh(response).await {
            Ok(tokens) => {
                let user = session.user.clone();
                let renewed = self.session_from(tokens, user);
                let token = renewed.access.as_ref().map(|a| a.value.clone());
                *session = renewed;
                self.persist(Some(session));
                token.ok_or(AccountError::Internal)
            }
            Err(RefreshError::Ended) => {
                // Session révoquée ou expirée : on l'oublie.
                *guard = None;
                self.store.clear();
                Err(AccountError::SignedOut)
            }
            Err(RefreshError::Other(error)) => Err(error),
        }
    }

    /// GET authentifié sur le Worker : corps brut de la réponse. Sert aux
    /// modules qui lisent l'API avec la session du compte (même client HTTP,
    /// même jeton, même renouvellement) sans second client.
    ///
    /// `target` est le chemin absolu avec sa requête déjà encodée
    /// (`/v1/...?page=1`).
    pub(crate) async fn get_bytes(&self, target: &str) -> Result<Vec<u8>, ApiFailure> {
        let url = self.base.join(target);
        let response = self
            .authorized(|http, token| http.get(&url).bearer_auth(token))
            .await?;
        api::read_bytes(response).await
    }

    /// Écriture authentifiée sur le Worker (`PUT`, `DELETE`…), avec un corps
    /// JSON facultatif : corps brut de la réponse (vide pour un 204).
    pub(crate) async fn send_bytes(
        &self,
        method: reqwest::Method,
        target: &str,
        body: Option<&serde_json::Value>,
    ) -> Result<Vec<u8>, ApiFailure> {
        let url = self.base.join(target);
        let response = self
            .authorized(|http, token| {
                let request = http.request(method.clone(), &url).bearer_auth(token);
                match body {
                    Some(body) => request.json(body),
                    None => request,
                }
            })
            .await?;
        api::read_bytes(response).await
    }

    /// Identifiant du compte connecté, sans appel réseau.
    pub(crate) async fn user_id(&self) -> Option<String> {
        self.session
            .lock()
            .await
            .as_ref()
            .map(|s| s.user.id.clone())
    }

    /// Requête authentifiée quelconque sur le Worker (méthode, chemin, corps
    /// JSON) : statut et corps brut. Les routes d'administration s'en servent,
    /// avec la même session que le reste de l'app. `timeout` remplace le délai
    /// commun pour une route lente.
    #[cfg(feature = "admin")]
    pub(crate) async fn send_json(
        &self,
        method: reqwest::Method,
        target: &str,
        body: Option<&serde_json::Value>,
        timeout: Option<Duration>,
    ) -> Result<(u16, Vec<u8>), AccountError> {
        let url = self.base.join(target);
        let response = self
            .authorized(|http, token| {
                let builder = http.request(method.clone(), &url).bearer_auth(token);
                let builder = match timeout {
                    Some(timeout) => builder.timeout(timeout),
                    None => builder,
                };
                match body {
                    Some(body) => builder.json(body),
                    None => builder,
                }
            })
            .await?;
        let status = response.status().as_u16();
        let bytes = response.bytes().await.map_err(api::transport_error)?;
        Ok((status, bytes.to_vec()))
    }

    /// Envoie une requête authentifiée ; sur un 401, renouvelle le jeton une
    /// fois et recommence.
    pub(crate) async fn authorized<F>(&self, build: F) -> Result<reqwest::Response, AccountError>
    where
        F: Fn(&reqwest::Client, &str) -> reqwest::RequestBuilder,
    {
        let token = self.access_token(false).await?;
        let response = build(&self.http, &token)
            .send()
            .await
            .map_err(api::transport_error)?;
        if response.status() != reqwest::StatusCode::UNAUTHORIZED {
            return Ok(response);
        }
        let token = self.access_token(true).await?;
        build(&self.http, &token)
            .send()
            .await
            .map_err(api::transport_error)
    }
}

#[cfg(feature = "admin")]
#[uniffi::export(async_runtime = "tokio")]
impl Account {
    /// Le code d'amorçage peut-il encore servir (aucun administrateur) ?
    /// L'écran d'attente de l'édition admin ne le propose que dans ce cas.
    pub async fn admin_claimable(&self) -> Result<bool, AccountError> {
        #[derive(serde::Deserialize)]
        struct Status {
            claimable: bool,
        }
        let response = self
            .authorized(|http, token| {
                http.get(self.base.join("/v1/auth/bootstrap"))
                    .bearer_auth(token)
            })
            .await?;
        let status: Status = api::read(response).await?;
        Ok(status.claimable)
    }

    /// Premier déploiement : le code d'amorçage fait de ce compte
    /// l'administrateur, tant qu'il n'y en a aucun.
    /// [`AccountError::Forbidden`] si le code est faux ou déjà servi.
    pub async fn claim_admin(&self, code: String) -> Result<UserProfile, AccountError> {
        let body = serde_json::json!({ "code": code.trim() });
        let response = self
            .authorized(|http, token| {
                http.post(self.base.join("/v1/auth/bootstrap"))
                    .bearer_auth(token)
                    .json(&body)
            })
            .await?;
        let me: MeResponse = api::read(response).await?;
        let profile = me.user.profile();
        let mut guard = self.session.lock().await;
        if let Some(session) = guard.as_mut() {
            session.user = me.user;
        }
        self.persist(guard.as_ref());
        Ok(profile)
    }
}

#[cfg(test)]
mod tests {
    use super::{older_than, plausible_email};

    #[test]
    fn only_an_older_readable_version_needs_an_update() {
        assert!(older_than("0.22.9", "0.23.0"));
        assert!(older_than("0.9.0", "0.10.0"));
        assert!(older_than("1.2.3", " 1.2.4 "));
        assert!(!older_than("0.23.0", "0.23.0"));
        assert!(!older_than("0.24.0", "0.23.0"));
        assert!(!older_than("1.0.0", "0.99.99"));
        // Illisible : jamais de mise à jour exigée.
        for minimum in ["", "0.23", "0.23.0.1", "v0.23.0", "0.x.0", "0.23.-1"] {
            assert!(!older_than("0.1.0", minimum), "{minimum}");
        }
        assert!(!older_than("dev", "9.9.9"));
    }

    #[test]
    fn only_a_plausible_email_is_kept() {
        assert_eq!(
            plausible_email(Some(" contact@exemple.fr ")).as_deref(),
            Some("contact@exemple.fr")
        );
        for raw in [
            "",
            "contact",
            "contact@",
            "@exemple.fr",
            "contact@exemple",
            "contact@.fr",
            "a@b@c.fr",
            "con tact@exemple.fr",
            "contact@exemple.fr.",
        ] {
            assert_eq!(plausible_email(Some(raw)), None, "{raw}");
        }
        assert_eq!(plausible_email(None), None);
    }
}
