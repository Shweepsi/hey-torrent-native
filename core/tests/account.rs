//! Compte et session face à une API simulée (wiremock) : jamais le vrai Worker.

// Fichier de test : les assistants hors `#[test]` ont droit à `unwrap`.
#![allow(clippy::unwrap_used)]

use std::sync::{Arc, Mutex};

use heywatchlist_core::{
    AccessStatus, Account, AccountError, IdentityProvider, SessionStore, SignInRequest, UserRole,
};
use serde_json::json;
use wiremock::matchers::{body_json, body_partial_json, header, method, path};
use wiremock::{Mock, MockServer, ResponseTemplate};

/// Coffre en mémoire, à la place du Keychain ou du Keystore.
#[derive(Default)]
struct MemoryStore(Mutex<Option<String>>);

impl SessionStore for MemoryStore {
    fn load(&self) -> Option<String> {
        self.0.lock().unwrap().clone()
    }
    fn save(&self, value: String) {
        *self.0.lock().unwrap() = Some(value);
    }
    fn clear(&self) {
        *self.0.lock().unwrap() = None;
    }
}

impl MemoryStore {
    fn value(&self) -> Option<String> {
        self.0.lock().unwrap().clone()
    }
}

/// Adresse locale où rien n'écoute (wiremock garde ses serveurs arrêtés en
/// réserve : ils répondraient encore).
fn unreachable_uri() -> String {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    drop(listener);
    format!("http://127.0.0.1:{port}")
}

/// Même compte, mais dont le serveur ne répond plus.
async fn offline_copy(store: Arc<MemoryStore>) -> Arc<Account> {
    Account::new(unreachable_uri(), store).unwrap()
}

fn user(name: Option<&str>) -> serde_json::Value {
    json!({ "id": "u-1", "role": "member", "display_name": name, "providers": ["apple"] })
}

fn session_body(access: &str, refresh: &str, expires_in: u64) -> serde_json::Value {
    json!({
        "access_token": access,
        "access_expires_in": expires_in,
        "refresh_token": refresh,
        "user": user(Some("Camille")),
    })
}

fn request() -> SignInRequest {
    SignInRequest {
        provider: IdentityProvider::Apple,
        id_token: "jeton-apple".into(),
        nonce: "nonce-brut".into(),
        given_name: Some("Camille".into()),
    }
}

async fn signed_in(server: &MockServer, store: Arc<MemoryStore>, expires_in: u64) -> Arc<Account> {
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .respond_with(ResponseTemplate::new(200).set_body_json(session_body(
            "acces-1",
            "refresh-1",
            expires_in,
        )))
        .up_to_n_times(1)
        .mount(server)
        .await;
    let account = Account::new(server.uri(), store).unwrap();
    account.sign_in(request()).await.unwrap();
    account
}

#[tokio::test]
async fn sign_in_sends_the_token_and_keeps_the_session() {
    let server = MockServer::start().await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .and(body_partial_json(json!({
            "provider": "apple",
            "id_token": "jeton-apple",
            "nonce": "nonce-brut",
            "given_name": "Camille",
        })))
        .respond_with(ResponseTemplate::new(200).set_body_json(session_body(
            "acces-1",
            "refresh-1",
            900,
        )))
        .expect(1)
        .mount(&server)
        .await;
    let store = Arc::new(MemoryStore::default());
    let account = Account::new(server.uri(), store.clone()).unwrap();
    assert_eq!(account.current_user().await, None);

    let profile = account.sign_in(request()).await.unwrap();
    assert_eq!(profile.display_name.as_deref(), Some("Camille"));
    assert_eq!(profile.role, UserRole::Member);
    assert!(profile.has_apple);
    assert_eq!(account.current_user().await, Some(profile.clone()));

    // Le coffre garde le jeton de rafraîchissement, jamais le jeton d'accès.
    let stored = store.value().unwrap();
    assert!(stored.contains("refresh-1"));
    assert!(!stored.contains("acces-1"));

    // Au lancement suivant, la session est reprise sans réseau.
    let relaunched = Account::new(server.uri(), store).unwrap();
    assert_eq!(relaunched.current_user().await, Some(profile));
}

#[tokio::test]
async fn a_suspended_account_gets_access_back_once_unblocked() {
    let server = MockServer::start().await;
    let mut suspended = session_body("acces-1", "refresh-1", 900);
    suspended["user"]["status"] = json!("refused");
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .respond_with(ResponseTemplate::new(200).set_body_json(suspended))
        .mount(&server)
        .await;
    let mut active = user(Some("Camille"));
    active["status"] = json!("active");
    Mock::given(method("GET"))
        .and(path("/v1/me"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "user": active })))
        .mount(&server)
        .await;
    let store = Arc::new(MemoryStore::default());
    let account = Account::new(server.uri(), store.clone()).unwrap();

    let profile = account.sign_in(request()).await.unwrap();
    assert_eq!(profile.access, AccessStatus::Refused);
    // La suspension survit à un redémarrage de l'app.
    let relaunched = Account::new(server.uri(), store).unwrap();
    assert_eq!(
        relaunched.current_user().await.map(|p| p.access),
        Some(AccessStatus::Refused)
    );
    // L'administrateur a débloqué le compte : le profil relu le dit, et le garde.
    assert_eq!(
        account.refresh_profile().await.unwrap().access,
        AccessStatus::Active
    );
    assert_eq!(
        account.current_user().await.map(|p| p.access),
        Some(AccessStatus::Active)
    );
}

#[tokio::test]
async fn sign_in_maps_server_and_transport_failures() {
    let server = MockServer::start().await;
    Mock::given(method("POST"))
        .respond_with(ResponseTemplate::new(401).set_body_json(json!({ "error": "invalid_token" })))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .respond_with(
            ResponseTemplate::new(503).set_body_json(json!({ "error": "provider_unavailable" })),
        )
        .up_to_n_times(1)
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .respond_with(ResponseTemplate::new(500).set_body_string("<html>"))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .respond_with(ResponseTemplate::new(200).set_body_string("{\"partiel\": true}"))
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    assert!(matches!(
        account.sign_in(request()).await,
        Err(AccountError::InvalidIdentity)
    ));
    assert!(matches!(
        account.sign_in(request()).await,
        Err(AccountError::ProviderUnavailable)
    ));
    assert!(matches!(
        account.sign_in(request()).await,
        Err(AccountError::Server)
    ));
    assert!(matches!(
        account.sign_in(request()).await,
        Err(AccountError::Unexpected)
    ));

    // Serveur injoignable : erreur réseau, pas de plantage.
    let offline = Account::new(unreachable_uri(), Arc::new(MemoryStore::default())).unwrap();
    assert!(matches!(
        offline.sign_in(request()).await,
        Err(AccountError::Network)
    ));
}

#[test]
fn rejects_an_insecure_server_address() {
    let store = Arc::new(MemoryStore::default());
    assert!(matches!(
        Account::new("http://api.example.com".into(), store.clone()),
        Err(AccountError::InvalidConfiguration)
    ));
    assert!(matches!(
        Account::new(String::new(), store),
        Err(AccountError::InvalidConfiguration)
    ));
}

#[test]
fn forgets_an_unreadable_stored_session() {
    let store = Arc::new(MemoryStore::default());
    store.save("{ ancienne version".into());
    let account = Account::new("https://api.example.com".into(), store.clone()).unwrap();
    assert_eq!(tokio_block_on(account.current_user()), None);
    assert_eq!(store.value(), None);
}

fn tokio_block_on<F: std::future::Future>(future: F) -> F::Output {
    tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .unwrap()
        .block_on(future)
}

#[tokio::test]
async fn refresh_profile_uses_the_access_token() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 900).await;
    Mock::given(method("GET"))
        .and(path("/v1/me"))
        .and(header("authorization", "Bearer acces-1"))
        .respond_with(
            ResponseTemplate::new(200).set_body_json(json!({ "user": user(Some("Cam")) })),
        )
        .expect(1)
        .mount(&server)
        .await;
    let profile = account.refresh_profile().await.unwrap();
    assert_eq!(profile.display_name.as_deref(), Some("Cam"));
    assert!(store.value().unwrap().contains("Cam"));
}

#[tokio::test]
async fn ai_consent_is_sent_and_the_profile_follows() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 900).await;
    // Serveur d'avant l'historique Plex : ni lien ni accord dans le profil.
    let before = account.current_user().await.unwrap();
    assert!(!before.plex_linked && !before.ai_consent);

    let mut linked = user(Some("Camille"));
    linked["plex_linked"] = json!(true);
    linked["ai_consent"] = json!(true);
    linked["email"] = json!("camille@example.com");
    linked["plex_account_name"] = json!("cam");
    Mock::given(method("PUT"))
        .and(path("/v1/me/ai-consent"))
        .and(header("authorization", "Bearer acces-1"))
        .and(body_json(json!({ "granted": true })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "user": linked })))
        .expect(1)
        .mount(&server)
        .await;
    Mock::given(method("PUT"))
        .and(path("/v1/me/ai-consent"))
        .and(body_json(json!({ "granted": false })))
        .respond_with(ResponseTemplate::new(503).set_body_json(json!({ "error": "internal" })))
        .mount(&server)
        .await;

    let profile = account.set_ai_consent(true).await.unwrap();
    assert!(profile.plex_linked && profile.ai_consent);
    assert_eq!(profile.email.as_deref(), Some("camille@example.com"));
    assert_eq!(profile.plex_account_name.as_deref(), Some("cam"));
    assert_eq!(
        account.current_user().await.map(|p| p.ai_consent),
        Some(true)
    );
    assert!(store.value().unwrap().contains("ai_consent"));
    // Un échec ne change pas ce que l'app affiche.
    assert!(account.set_ai_consent(false).await.is_err());
    assert_eq!(
        account.current_user().await.map(|p| p.ai_consent),
        Some(true)
    );
}

#[tokio::test]
async fn renews_an_expiring_access_token_before_the_call() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    // Durée de vie sous la marge de renouvellement : le jeton est périmé d'emblée.
    let account = signed_in(&server, store.clone(), 30).await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .and(body_partial_json(json!({ "refresh_token": "refresh-1" })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "access_token": "acces-2", "access_expires_in": 900, "refresh_token": "refresh-2"
        })))
        .expect(1)
        .mount(&server)
        .await;
    Mock::given(method("GET"))
        .and(path("/v1/me"))
        .and(header("authorization", "Bearer acces-2"))
        .respond_with(
            ResponseTemplate::new(200).set_body_json(json!({ "user": user(Some("Camille")) })),
        )
        .expect(1)
        .mount(&server)
        .await;
    account.refresh_profile().await.unwrap();
    let stored = store.value().unwrap();
    assert!(stored.contains("refresh-2") && !stored.contains("refresh-1"));
}

#[tokio::test]
async fn retries_once_after_a_rejected_access_token() {
    let server = MockServer::start().await;
    let account = signed_in(&server, Arc::new(MemoryStore::default()), 900).await;
    Mock::given(method("GET"))
        .and(path("/v1/me"))
        .and(header("authorization", "Bearer acces-1"))
        .respond_with(ResponseTemplate::new(401).set_body_json(json!({ "error": "unauthorized" })))
        .expect(1)
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "access_token": "acces-2", "access_expires_in": 900, "refresh_token": "refresh-2"
        })))
        .expect(1)
        .mount(&server)
        .await;
    Mock::given(method("GET"))
        .and(path("/v1/me"))
        .and(header("authorization", "Bearer acces-2"))
        .respond_with(
            ResponseTemplate::new(200).set_body_json(json!({ "user": user(Some("Camille")) })),
        )
        .expect(1)
        .mount(&server)
        .await;
    assert!(account.refresh_profile().await.is_ok());
}

#[tokio::test]
async fn an_expired_session_signs_out() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 30).await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(
            ResponseTemplate::new(401).set_body_json(json!({ "error": "session_expired" })),
        )
        .expect(1)
        .mount(&server)
        .await;
    assert!(matches!(
        account.refresh_profile().await,
        Err(AccountError::SignedOut)
    ));
    assert_eq!(account.current_user().await, None);
    assert_eq!(store.value(), None);
    // Plus de session : aucune requête de plus.
    assert!(matches!(
        account.refresh_profile().await,
        Err(AccountError::SignedOut)
    ));
}

#[tokio::test]
async fn a_401_that_is_not_from_the_worker_keeps_the_session() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 30).await;
    // Portail Wi-Fi ou proxy : un 401 sans code d'erreur du Worker.
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(ResponseTemplate::new(401).set_body_string("<html>Connexion requise</html>"))
        .expect(1)
        .mount(&server)
        .await;
    assert!(matches!(
        account.refresh_profile().await,
        Err(AccountError::Network)
    ));
    assert!(account.current_user().await.is_some());
    assert!(store.value().is_some());
}

#[tokio::test]
async fn a_refresh_without_network_keeps_the_session() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    signed_in(&server, store.clone(), 30).await;
    // Au relancement, le jeton d'accès est absent : il faut rafraîchir.
    let account = offline_copy(store.clone()).await;
    assert!(matches!(
        account.refresh_profile().await,
        Err(AccountError::Network)
    ));
    assert!(account.current_user().await.is_some());
    assert!(store.value().is_some());
}

#[tokio::test]
async fn sign_out_clears_the_session_and_tells_the_server() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 900).await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-out"))
        .and(body_partial_json(json!({ "refresh_token": "refresh-1" })))
        .respond_with(ResponseTemplate::new(204))
        .expect(1)
        .mount(&server)
        .await;
    account.sign_out().await;
    assert_eq!(account.current_user().await, None);
    assert_eq!(store.value(), None);
}

#[tokio::test]
async fn sign_out_works_offline() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    signed_in(&server, store.clone(), 900).await;
    let account = offline_copy(store.clone()).await;
    assert!(account.current_user().await.is_some());
    account.sign_out().await;
    assert_eq!(store.value(), None);
}

#[tokio::test]
async fn delete_account_sends_the_apple_code_then_forgets_everything() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 900).await;
    Mock::given(method("DELETE"))
        .and(path("/v1/me"))
        .and(header("authorization", "Bearer acces-1"))
        .and(body_partial_json(
            json!({ "apple_authorization_code": "code-apple" }),
        ))
        .respond_with(ResponseTemplate::new(204))
        .expect(1)
        .mount(&server)
        .await;
    account
        .delete_account(Some("code-apple".into()))
        .await
        .unwrap();
    assert_eq!(account.current_user().await, None);
    assert_eq!(store.value(), None);
}

#[tokio::test]
async fn a_failed_deletion_keeps_the_session() {
    let server = MockServer::start().await;
    let store = Arc::new(MemoryStore::default());
    let account = signed_in(&server, store.clone(), 900).await;
    Mock::given(method("DELETE"))
        .and(path("/v1/me"))
        .respond_with(ResponseTemplate::new(500).set_body_json(json!({ "error": "internal" })))
        .mount(&server)
        .await;
    assert!(matches!(
        account.delete_account(None).await,
        Err(AccountError::Server)
    ));
    assert!(account.current_user().await.is_some());
}

#[tokio::test]
async fn google_client_ids_come_from_the_server() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/v1/config"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "google_web_client_id": "web.apps.googleusercontent.com",
            "google_ios_client_id": "",
        })))
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    let ids = account.google_client_ids().await.unwrap();
    assert_eq!(ids.web.as_deref(), Some("web.apps.googleusercontent.com"));
    assert_eq!(ids.ios, None);
}

#[tokio::test]
async fn service_info_says_when_to_update_and_whom_to_contact() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/v1/config"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "google_web_client_id": null,
            "min_app_version": "999.0.0",
            "contact_email": " contact@exemple.fr ",
        })))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    let info = account.service_info().await;
    assert!(info.update_required);
    assert_eq!(info.contact_email.as_deref(), Some("contact@exemple.fr"));

    // Version acceptée, adresse illisible.
    Mock::given(method("GET"))
        .and(path("/v1/config"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "min_app_version": "0.0.1",
            "contact_email": "pas une adresse",
        })))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    let info = account.service_info().await;
    assert!(!info.update_required);
    assert_eq!(info.contact_email, None);
}

#[tokio::test]
async fn service_info_never_fails() {
    let server = MockServer::start().await;
    for reply in [
        ResponseTemplate::new(200).set_body_json(json!({ "google_web_client_id": null })),
        ResponseTemplate::new(200).set_body_raw("pas du json", "application/json"),
        ResponseTemplate::new(503).set_body_json(json!({ "error": "internal" })),
    ] {
        server.reset().await;
        Mock::given(method("GET"))
            .and(path("/v1/config"))
            .respond_with(reply)
            .mount(&server)
            .await;
        let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
        let info = account.service_info().await;
        assert!(!info.update_required);
        assert_eq!(info.contact_email, None);
    }
    let offline = Account::new(unreachable_uri(), Arc::new(MemoryStore::default())).unwrap();
    assert!(!offline.service_info().await.update_required);
}

#[tokio::test]
async fn a_failed_read_keeps_the_last_service_info() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/v1/config"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "min_app_version": "999.0.0",
            "contact_email": "contact@exemple.fr",
        })))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    let first = account.service_info().await;
    assert!(first.update_required);

    // Plus de réponse lisible : on garde ce qu'on savait.
    Mock::given(method("GET"))
        .and(path("/v1/config"))
        .respond_with(ResponseTemplate::new(503).set_body_json(json!({ "error": "internal" })))
        .mount(&server)
        .await;
    assert_eq!(account.service_info().await, first);
}

#[test]
fn nonces_are_random_and_hashed_for_apple() {
    let a = heywatchlist_core::new_sign_in_nonce().unwrap();
    let b = heywatchlist_core::new_sign_in_nonce().unwrap();
    assert_ne!(a.raw, b.raw);
    assert!(a.raw.len() >= 43);
    assert_eq!(a.sha256.len(), 64);
    assert!(a.sha256.chars().all(|c| c.is_ascii_hexdigit()));
}

#[cfg(feature = "admin")]
#[tokio::test]
async fn the_bootstrap_code_makes_the_first_admin() {
    let server = MockServer::start().await;
    let account = signed_in(&server, Arc::new(MemoryStore::default()), 900).await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/bootstrap"))
        .and(header("authorization", "Bearer acces-1"))
        .and(body_partial_json(json!({ "code": "ABCD-EFGH-JKMN" })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "user": {
            "id": "u-1", "role": "admin", "display_name": "Loïc", "status": "active", "providers": ["apple"]
        }})))
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/bootstrap"))
        .respond_with(ResponseTemplate::new(403).set_body_json(json!({ "error": "forbidden" })))
        .mount(&server)
        .await;
    assert!(matches!(
        account.claim_admin("FAUX".into()).await,
        Err(AccountError::Forbidden)
    ));
    let profile = account
        .claim_admin(" ABCD-EFGH-JKMN ".into())
        .await
        .unwrap();
    assert_eq!(profile.role, UserRole::Admin);
    assert_eq!(profile.access, AccessStatus::Active);
    assert_eq!(account.current_user().await, Some(profile));
}

#[tokio::test]
async fn welcome_posters_skip_unreadable_entries() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/v1/posters"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "posters": ["/a1.jpg", 42, "../x.jpg", null, "/b-2_c.png"],
        })))
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    let posters = account.welcome_posters().await.unwrap();
    assert_eq!(
        posters,
        vec![
            "https://image.tmdb.org/t/p/w342/a1.jpg".to_string(),
            "https://image.tmdb.org/t/p/w342/b-2_c.png".to_string(),
        ]
    );
}

#[tokio::test]
async fn welcome_posters_report_an_unavailable_provider() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/v1/posters"))
        .respond_with(
            ResponseTemplate::new(502).set_body_json(json!({ "error": "provider_unavailable" })),
        )
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    assert!(account.welcome_posters().await.is_err());
}

#[cfg(feature = "admin")]
#[tokio::test]
async fn the_admin_apk_asks_whether_the_bootstrap_code_still_works() {
    let server = MockServer::start().await;
    let account = signed_in(&server, Arc::new(MemoryStore::default()), 900).await;
    Mock::given(method("GET"))
        .and(path("/v1/auth/bootstrap"))
        .and(header("authorization", "Bearer acces-1"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "claimable": false })))
        .expect(1)
        .mount(&server)
        .await;
    assert!(!account.admin_claimable().await.unwrap());
    server.reset().await;
    Mock::given(method("GET"))
        .and(path("/v1/auth/bootstrap"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "claimable": true })))
        .mount(&server)
        .await;
    assert!(account.admin_claimable().await.unwrap());
}

#[tokio::test]
async fn the_demo_code_opens_the_demo_account() {
    let server = MockServer::start().await;
    let mut demo = session_body("acces-demo", "refresh-demo", 900);
    demo["user"] = json!({
        "id": "demo", "role": "member", "display_name": "Démo", "status": "active", "providers": []
    });
    Mock::given(method("POST"))
        .and(path("/v1/auth/demo"))
        .and(body_json(json!({ "code": "CODE-DEMO-1234" })))
        .respond_with(ResponseTemplate::new(200).set_body_json(demo))
        .expect(1)
        .mount(&server)
        .await;
    let store = Arc::new(MemoryStore::default());
    let account = Account::new(server.uri(), store.clone()).unwrap();

    // Les espaces autour du code collé sont retirés.
    let profile = account
        .sign_in_with_demo_code("  CODE-DEMO-1234 \n".into())
        .await
        .unwrap();
    assert_eq!(profile.access, AccessStatus::Active);
    assert!(!profile.has_apple);
    assert!(store.value().unwrap().contains("refresh-demo"));
}

#[tokio::test]
async fn a_wrong_or_empty_demo_code_is_refused() {
    let server = MockServer::start().await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/demo"))
        .respond_with(ResponseTemplate::new(403).set_body_json(json!({ "error": "forbidden" })))
        .expect(1)
        .mount(&server)
        .await;
    let store = Arc::new(MemoryStore::default());
    let account = Account::new(server.uri(), store.clone()).unwrap();
    assert!(matches!(
        account.sign_in_with_demo_code("FAUX".into()).await,
        Err(AccountError::Forbidden)
    ));
    // Un code vide ne part pas au serveur.
    assert!(matches!(
        account.sign_in_with_demo_code("   ".into()).await,
        Err(AccountError::Forbidden)
    ));
    assert_eq!(account.current_user().await, None);
    assert_eq!(store.value(), None);
}
