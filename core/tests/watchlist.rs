//! Watchlist face à un Worker simulé (wiremock) : jamais le vrai serveur.

// Fichier de test : les assistants hors `#[test]` ont droit à `unwrap`.
#![allow(clippy::unwrap_used)]

use std::fs;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::{Arc, Mutex};

use heywatchlist_core::{
    Account, IdentityProvider, MediaType, RequestStatus, SessionStore, SignInRequest, TitleSummary,
    Watchlist, WatchlistError,
};
use serde_json::json;
use wiremock::matchers::{body_json, header, method, path, query_param};
use wiremock::{Mock, MockServer, ResponseTemplate};

// ---------------------------------------------------------------- assistants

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

/// Dossier de travail d'un test, dans `target/tmp`, effacé à la fin.
struct Workspace(PathBuf);

impl Workspace {
    fn new() -> Self {
        static COUNTER: AtomicU32 = AtomicU32::new(0);
        let directory = PathBuf::from(env!("CARGO_TARGET_TMPDIR")).join(format!(
            "watchlist-{}-{}",
            std::process::id(),
            COUNTER.fetch_add(1, Ordering::Relaxed)
        ));
        fs::create_dir_all(&directory).unwrap();
        Self(directory)
    }

    fn store_file(&self) -> String {
        self.0.join("watchlist.sqlite").to_str().unwrap().to_owned()
    }
}

impl Drop for Workspace {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}

/// Adresse locale où rien n'écoute.
fn unreachable_uri() -> String {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    drop(listener);
    format!("http://127.0.0.1:{port}")
}

fn session_body() -> serde_json::Value {
    json!({
        "access_token": "acces-1",
        "access_expires_in": 900,
        "refresh_token": "refresh-1",
        "user": { "id": "u-1", "role": "member", "display_name": "Camille", "providers": ["apple"], "plex_mode": true },
    })
}

/// Compte connecté au serveur simulé (jeton d'accès `acces-1`), et son coffre.
async fn signed_in(server: &MockServer) -> (Arc<Account>, Arc<MemoryStore>) {
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .respond_with(ResponseTemplate::new(200).set_body_json(session_body()))
        .up_to_n_times(1)
        .mount(server)
        .await;
    let store = Arc::new(MemoryStore::default());
    let account = Account::new(server.uri(), store.clone()).unwrap();
    account
        .sign_in(SignInRequest {
            provider: IdentityProvider::Apple,
            id_token: "jeton-apple".into(),
            nonce: "nonce".into(),
            given_name: None,
        })
        .await
        .unwrap();
    (account, store)
}

fn title(media_type: MediaType, id: u64, name: &str) -> TitleSummary {
    TitleSummary {
        id,
        media_type,
        title: name.into(),
        year: Some(1999),
        release_date: Some("1999-03-30".into()),
        overview: String::new(),
        poster_url: Some("https://image.tmdb.org/t/p/w342/local.jpg".into()),
        backdrop_url: None,
        rating: 8.0,
        vote_count: 10,
        genre_ids: vec![],
        on_plex: false,
    }
}

fn wire_item(
    media_type: &str,
    id: u64,
    name: &str,
    status: &str,
    seasons: serde_json::Value,
) -> serde_json::Value {
    json!({
        "media_type": media_type, "tmdb_id": id, "title": name, "poster_path": "/serveur.jpg",
        "year": 1999, "seasons": seasons, "added_at": 1_800_000_000, "status": status,
        "refusal_reason": null,
    })
}

fn list(items: Vec<serde_json::Value>) -> ResponseTemplate {
    ResponseTemplate::new(200).set_body_json(json!({ "items": items }))
}

fn failure(status: u16, code: &str) -> ResponseTemplate {
    ResponseTemplate::new(status).set_body_json(json!({ "error": code }))
}

async fn mount_list(server: &MockServer, items: Vec<serde_json::Value>) {
    Mock::given(method("GET"))
        .and(path("/v1/watchlist"))
        .and(query_param("watched", "1"))
        .and(header("authorization", "Bearer acces-1"))
        .respond_with(list(items))
        .mount(server)
        .await;
}

// ------------------------------------------------------------------- tests

#[tokio::test]
async fn adding_a_movie_creates_its_request_on_the_server() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    let matrix = wire_item("movie", 603, "Matrix", "requested", json!(null));
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/603"))
        .and(header("authorization", "Bearer acces-1"))
        .and(body_json(json!({ "seasons": null, "watched": false })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "item": matrix })))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![matrix.clone()]).await;

    let watchlist = Watchlist::new(account, None);
    // L'ajout est rendu aussitôt, sans réseau : en attente d'envoi.
    let snapshot = watchlist
        .add(title(MediaType::Movie, 603, "Matrix"), Some(vec![1]))
        .await
        .unwrap();
    assert!(!snapshot.offline && !snapshot.rejected);
    assert_eq!(snapshot.items.len(), 1);
    assert_eq!(snapshot.items[0].title, "Matrix");
    assert_eq!(snapshot.items[0].status, Some(RequestStatus::Requested));
    assert!(snapshot.items[0].pending);
    assert_eq!(
        snapshot.items[0].poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w342/local.jpg")
    );
    assert!(
        server
            .received_requests()
            .await
            .unwrap()
            .iter()
            .all(|r| r.method.as_str() != "PUT")
    );

    // La synchronisation l'envoie : la demande existe, l'affiche vient du serveur.
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(!snapshot.offline && !snapshot.rejected);
    assert_eq!(snapshot.items.len(), 1);
    let item = &snapshot.items[0];
    assert_eq!((item.tmdb_id, item.pending), (603, false));
    assert_eq!(item.status, Some(RequestStatus::Requested));
    // L'affiche vient du serveur, à la taille des listes.
    assert_eq!(
        item.poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w342/serveur.jpg")
    );
    assert_eq!(
        watchlist
            .entry(MediaType::Movie, 603)
            .await
            .map(|i| i.title),
        Some("Matrix".to_owned())
    );
}

#[tokio::test]
async fn a_series_sends_the_chosen_seasons() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    let severance = wire_item("tv", 95396, "Severance", "in_progress", json!([1, 2]));
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/tv/95396"))
        .and(body_json(json!({ "seasons": [1, 2], "watched": false })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "item": severance })))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![severance]).await;

    let watchlist = Watchlist::new(account, None);
    let snapshot = watchlist
        .add(
            title(MediaType::Tv, 95396, "Severance"),
            Some(vec![2, 1, 2]),
        )
        .await
        .unwrap();
    assert_eq!(snapshot.items[0].seasons, Some(vec![1, 2]));
    let snapshot = watchlist.refresh().await.unwrap();
    assert_eq!(snapshot.items[0].seasons, Some(vec![1, 2]));
    assert_eq!(snapshot.items[0].status, Some(RequestStatus::InProgress));
}

#[tokio::test]
async fn marking_a_title_watched_keeps_its_seasons_and_moves_it_last() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    let mut severance = wire_item("tv", 95396, "Severance", "saved", json!([2]));
    let matrix = wire_item("movie", 603, "Matrix", "saved", json!(null));
    mount_list(&server, vec![severance.clone(), matrix.clone()]).await;
    let watchlist = Watchlist::new(account, None);
    watchlist.refresh().await.unwrap();

    // Le serveur renvoie l'entrée datée ; sa liste la garde avec `?watched=1`.
    severance["watched_at"] = json!(1_800_000_100);
    server.reset().await;
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/tv/95396"))
        .and(body_json(json!({ "seasons": [2], "watched": true })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "item": severance })))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![severance, matrix]).await;
    // Marqué « Vu » aussitôt, avant tout envoi.
    let snapshot = watchlist
        .set_watched(title(MediaType::Tv, 95396, "Severance"), true)
        .await
        .unwrap();
    assert_eq!(
        snapshot.items.last().map(|i| (i.tmdb_id, i.pending)),
        Some((95396, true))
    );
    let snapshot = watchlist.refresh().await.unwrap();
    // À voir d'abord, puis les « Déjà vus ».
    let order: Vec<_> = snapshot
        .items
        .iter()
        .map(|item| (item.tmdb_id, item.seasons.clone(), item.watched_at))
        .collect();
    assert_eq!(
        order,
        vec![
            (603, None, None),
            (95396, Some(vec![2]), Some(1_800_000_100))
        ]
    );
}

#[tokio::test]
async fn seasons_marked_seen_leave_the_rest_requested() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    let mut show = wire_item("tv", 95396, "Severance", "requested", json!([1, 2, 3]));
    show["season_progress"] = json!({ "on_plex": [1, 2], "announced": [3] });
    let bare = wire_item("tv", 7, "Autre", "requested", json!([1]));
    mount_list(&server, vec![show.clone(), bare.clone()]).await;
    let watchlist = Watchlist::new(account, None);
    watchlist.refresh().await.unwrap();

    // Rien sur Plex : sans effet.
    let snapshot = watchlist.mark_seasons_seen(7).await.unwrap();
    assert!(snapshot.items.iter().all(|i| !i.pending));

    let snapshot = watchlist.mark_seasons_seen(95396).await.unwrap();
    let entry = snapshot.items.iter().find(|i| i.tmdb_id == 95396).unwrap();
    assert!(entry.pending && entry.watched_at.is_none());
    assert_eq!(entry.status, Some(RequestStatus::Requested));

    // Les saisons changent avant l'envoi : ce qui est vu part avec.
    watchlist
        .add(
            title(MediaType::Tv, 95396, "Severance"),
            Some(vec![1, 2, 3, 4]),
        )
        .await
        .unwrap();
    server.reset().await;
    show["season_progress"]["seen"] = json!([1, 2]);
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/tv/95396"))
        .and(body_json(
            json!({ "seasons": [1, 2, 3, 4], "watched": false, "seen_seasons": [1, 2] }),
        ))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "item": show })))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![show, bare]).await;
    let snapshot = watchlist.refresh().await.unwrap();
    let entry = snapshot.items.iter().find(|i| i.tmdb_id == 95396).unwrap();
    assert_eq!(entry.season_progress.as_ref().unwrap().seen, vec![1, 2]);
}

#[tokio::test]
async fn in_plex_mode_a_watched_title_leaves_its_request_and_comes_back_requested() {
    let server = MockServer::start().await;
    // Le compte des tests est en mode Plex.
    let (account, _) = signed_in(&server).await;
    let mut matrix = wire_item("movie", 603, "Matrix", "in_progress", json!(null));
    mount_list(&server, vec![matrix.clone()]).await;
    let watchlist = Watchlist::new(account, None);
    let snapshot = watchlist.refresh().await.unwrap();
    assert_eq!(snapshot.items[0].status, Some(RequestStatus::InProgress));

    // « Vu » : plus de demande, aussitôt, avant tout envoi.
    let snapshot = watchlist
        .set_watched(title(MediaType::Movie, 603, "Matrix"), true)
        .await
        .unwrap();
    assert_eq!(snapshot.items[0].status, None);
    assert!(snapshot.items[0].watched_at.is_some() && snapshot.items[0].pending);

    // Un titre absent de la watchlist, marqué « Vu » : pas de demande non plus.
    let snapshot = watchlist
        .set_watched(title(MediaType::Movie, 438_631, "Dune"), true)
        .await
        .unwrap();
    let dune = snapshot
        .items
        .iter()
        .find(|i| i.tmdb_id == 438_631)
        .unwrap();
    assert_eq!(dune.status, None);

    // Remis à voir avant l'envoi : la demande du serveur est toujours là.
    let snapshot = watchlist
        .set_watched(title(MediaType::Movie, 603, "Matrix"), false)
        .await
        .unwrap();
    let matrix_now = snapshot.items.iter().find(|i| i.tmdb_id == 603).unwrap();
    assert_eq!(matrix_now.status, Some(RequestStatus::InProgress));
    assert_eq!(matrix_now.watched_at, None);

    // Le serveur garde le titre vu, sans demande.
    server.reset().await;
    matrix["status"] = json!("saved");
    matrix["watched_at"] = json!(1_800_000_100);
    Mock::given(method("PUT"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "item": matrix })))
        .mount(&server)
        .await;
    mount_list(&server, vec![matrix.clone()]).await;
    watchlist
        .set_watched(title(MediaType::Movie, 603, "Matrix"), true)
        .await
        .unwrap();
    let snapshot = watchlist.refresh().await.unwrap();
    assert_eq!(
        snapshot
            .items
            .iter()
            .map(|i| (i.tmdb_id, i.status, i.watched_at.is_some()))
            .collect::<Vec<_>>(),
        vec![(603, None, true)]
    );

    // Remis à voir : la demande est refaite, comme pour tout ajout.
    let snapshot = watchlist
        .set_watched(title(MediaType::Movie, 603, "Matrix"), false)
        .await
        .unwrap();
    assert_eq!(snapshot.items[0].status, Some(RequestStatus::Requested));
    assert_eq!(snapshot.items[0].watched_at, None);
}

#[tokio::test]
async fn a_change_made_offline_shows_at_once_and_waits() {
    let server = MockServer::start().await;
    let (_, store) = signed_in(&server).await;
    let offline = Account::new(unreachable_uri(), store).unwrap();
    let watchlist = Watchlist::new(offline, None);
    let snapshot = watchlist
        .set_watched(title(MediaType::Movie, 603, "Matrix"), true)
        .await
        .unwrap();
    assert!(snapshot.items[0].pending);
    assert!(snapshot.items[0].watched_at.is_some());
    // L'envoi échoue faute de réseau : le changement reste là, hors ligne.
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(snapshot.offline);
    assert!(snapshot.items[0].pending && snapshot.items[0].watched_at.is_some());
    // « Ajouter à ma watchlist » remet le titre à voir ; l'état hors ligne est
    // celui de la dernière synchronisation.
    let snapshot = watchlist
        .add(title(MediaType::Movie, 603, "Matrix"), None)
        .await
        .unwrap();
    assert!(snapshot.offline);
    assert_eq!(snapshot.items[0].watched_at, None);
}

#[tokio::test]
async fn invalid_input_is_refused_without_network() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    let watchlist = Watchlist::new(account, None);
    assert!(matches!(
        watchlist
            .add(title(MediaType::Tv, 1, "Série"), Some(vec![]))
            .await,
        Err(WatchlistError::Rejected)
    ));
    assert!(matches!(
        watchlist
            .add(title(MediaType::Movie, 0, "Zéro"), None)
            .await,
        Err(WatchlistError::Rejected)
    ));
    assert!(watchlist.items().await.is_empty());
}

#[tokio::test]
async fn offline_changes_wait_in_the_queue_and_leave_when_the_network_returns() {
    let workspace = Workspace::new();
    let server = MockServer::start().await;
    let (_, store) = signed_in(&server).await;

    // Sans réseau : l'ajout est montré tout de suite, en attente, et l'envoi échoue sans le perdre.
    let offline = Account::new(unreachable_uri(), store.clone()).unwrap();
    let watchlist = Watchlist::new(offline, Some(workspace.store_file()));
    watchlist
        .add(title(MediaType::Movie, 603, "Matrix"), None)
        .await
        .unwrap();
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(snapshot.offline);
    assert_eq!(snapshot.items.len(), 1);
    assert!(snapshot.items[0].pending);
    assert_eq!(snapshot.items[0].title, "Matrix");
    assert_eq!(snapshot.items[0].status, Some(RequestStatus::Requested));
    drop(watchlist);

    // Au lancement suivant, le réseau est revenu : la file part.
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "access_token": "acces-1", "access_expires_in": 900, "refresh_token": "refresh-2",
        })))
        .mount(&server)
        .await;
    let matrix = wire_item("movie", 603, "Matrix", "requested", json!(null));
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/603"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "item": matrix })))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![matrix]).await;

    let online = Account::new(server.uri(), store).unwrap();
    let watchlist = Watchlist::new(online, Some(workspace.store_file()));
    assert!(watchlist.items().await[0].pending);
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(!snapshot.offline);
    assert!(!snapshot.items[0].pending);
    // Rien ne repart au rafraîchissement suivant.
    watchlist.refresh().await.unwrap();
}

#[tokio::test]
async fn a_server_failure_keeps_the_change_queued() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/603"))
        .respond_with(failure(503, "provider_unavailable"))
        .expect(1)
        .mount(&server)
        .await;
    // La liste n'est pas relue tant que la file n'est pas vide.
    Mock::given(method("GET"))
        .and(path("/v1/watchlist"))
        .respond_with(list(vec![]))
        .expect(0)
        .mount(&server)
        .await;

    let watchlist = Watchlist::new(account, None);
    watchlist
        .add(title(MediaType::Movie, 603, "Matrix"), None)
        .await
        .unwrap();
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(snapshot.offline);
    assert!(snapshot.items[0].pending);
}

#[tokio::test]
async fn a_change_refused_by_the_server_is_dropped() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/999"))
        .respond_with(failure(404, "not_found"))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![]).await;

    let watchlist = Watchlist::new(account, None);
    // Montré aussitôt ; le refus ne vient qu'à l'envoi, qui retire le titre.
    let snapshot = watchlist
        .add(title(MediaType::Movie, 999, "Inconnu"), None)
        .await
        .unwrap();
    assert_eq!(snapshot.items.len(), 1);
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(snapshot.rejected && snapshot.items.is_empty());
    assert!(watchlist.items().await.is_empty());
    // La file est vide : le rafraîchissement suivant ne renvoie rien, sans refus.
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(!snapshot.rejected && snapshot.items.is_empty());
}

#[tokio::test]
async fn an_unexpected_answer_keeps_the_change_for_later() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    // Réponse d'un intermédiaire (limitation), pas un refus du Worker : une
    // fois, puis le Worker répond.
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/603"))
        .respond_with(ResponseTemplate::new(429).set_body_string("<html>trop de requêtes</html>"))
        .up_to_n_times(1)
        .expect(1)
        .mount(&server)
        .await;
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/604"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({
            "item": wire_item("movie", 604, "Matrix Reloaded", "requested", json!(null))
        })))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(
        &server,
        vec![wire_item(
            "movie",
            604,
            "Matrix Reloaded",
            "requested",
            json!(null),
        )],
    )
    .await;

    let watchlist = Watchlist::new(account, None);
    watchlist
        .add(title(MediaType::Movie, 603, "Matrix"), None)
        .await
        .unwrap();
    let snapshot = watchlist.refresh().await.unwrap();
    // L'ajout n'est pas perdu : il attend, comme hors ligne.
    assert!(snapshot.offline);
    assert!(snapshot.items.iter().any(|i| i.tmdb_id == 603 && i.pending));

    // Il ne bloque pas le changement suivant.
    watchlist
        .add(title(MediaType::Movie, 604, "Matrix Reloaded"), None)
        .await
        .unwrap();
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(
        snapshot
            .items
            .iter()
            .any(|i| i.tmdb_id == 604 && !i.pending)
    );
    assert!(snapshot.items.iter().any(|i| i.tmdb_id == 603 && i.pending));
}

#[tokio::test]
async fn removing_a_title_deletes_it_on_the_server() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    let matrix = wire_item("movie", 603, "Matrix", "available", json!(null));
    let list_mock = Mock::given(method("GET"))
        .and(path("/v1/watchlist"))
        .respond_with(list(vec![matrix]))
        .up_to_n_times(1)
        .mount_as_scoped(&server)
        .await;
    let watchlist = Watchlist::new(account, None);
    let snapshot = watchlist.refresh().await.unwrap();
    assert_eq!(snapshot.items[0].status, Some(RequestStatus::Available));
    drop(list_mock);

    Mock::given(method("DELETE"))
        .and(path("/v1/watchlist/movie/603"))
        .and(header("authorization", "Bearer acces-1"))
        .respond_with(ResponseTemplate::new(204))
        .expect(1)
        .mount(&server)
        .await;
    mount_list(&server, vec![]).await;
    // Retiré aussitôt de la liste, avant l'envoi.
    let snapshot = watchlist.remove(MediaType::Movie, 603).await.unwrap();
    assert!(snapshot.items.is_empty());
    assert!(watchlist.entry(MediaType::Movie, 603).await.is_none());
    let snapshot = watchlist.refresh().await.unwrap();
    assert!(snapshot.items.is_empty());
}

#[tokio::test]
async fn unreadable_entries_of_the_list_are_skipped() {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    mount_list(
        &server,
        vec![
            wire_item("movie", 603, "Matrix", "requested", json!(null)),
            json!({ "media_type": "movie", "tmdb_id": "pas un nombre" }),
            wire_item("podcast", 7, "Autre", "requested", json!(null)),
        ],
    )
    .await;
    let watchlist = Watchlist::new(account, None);
    let snapshot = watchlist.refresh().await.unwrap();
    assert_eq!(snapshot.items.len(), 1);
}

#[tokio::test]
async fn without_a_session_the_watchlist_is_empty_and_signed_out() {
    let store = Arc::new(MemoryStore::default());
    let account = Account::new(unreachable_uri(), store).unwrap();
    let watchlist = Watchlist::new(account, None);
    assert!(watchlist.items().await.is_empty());
    assert!(matches!(
        watchlist.refresh().await,
        Err(WatchlistError::SignedOut)
    ));
    assert!(matches!(
        watchlist
            .add(title(MediaType::Movie, 603, "Matrix"), None)
            .await,
        Err(WatchlistError::SignedOut)
    ));
}

#[tokio::test]
async fn an_expired_session_stops_the_sync() {
    let workspace = Workspace::new();
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    Mock::given(method("PUT"))
        .and(path("/v1/watchlist/movie/603"))
        .respond_with(failure(401, "unauthorized"))
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(failure(401, "session_expired"))
        .mount(&server)
        .await;
    let watchlist = Watchlist::new(account, Some(workspace.store_file()));
    // L'ajout est local : il réussit ; la session expirée ne se voit qu'à l'envoi.
    watchlist
        .add(title(MediaType::Movie, 603, "Matrix"), None)
        .await
        .unwrap();
    assert!(matches!(
        watchlist.refresh().await,
        Err(WatchlistError::SignedOut)
    ));
}
