//! Catalogue face à un Worker simulé (wiremock) : jamais le vrai relais, jamais
//! TMDB. Les réponses de `fixtures/` sont inventées mais ont la forme des
//! réponses réelles de TMDB.

// Fichier de test : les assistants hors `#[test]` ont droit à `unwrap`.
#![allow(clippy::unwrap_used)]

use std::fs;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::{Arc, Mutex};

use heywatchlist_core::{
    Account, AskError, Catalog, CatalogError, IdentityProvider, MediaType, PlexLink, SessionStore,
    Shelf, SignInRequest, TitlePage, VideoKind, WatchProvider,
};
use rusqlite::Connection;
use serde_json::json;
use wiremock::matchers::{any, body_json, header, method, path, query_param};
use wiremock::{Mock, MockBuilder, MockServer, ResponseTemplate};

const TRENDING: &str = include_str!("fixtures/trending_all_week.json");
const TV_POPULAR: &str = include_str!("fixtures/tv_popular.json");
const GENRES: &str = include_str!("fixtures/genres_movie.json");
const SEARCH: &str = include_str!("fixtures/search_multi.json");
const MOVIE_DETAIL: &str = include_str!("fixtures/movie_detail.json");
const TV_DETAIL: &str = include_str!("fixtures/tv_detail.json");
const TV_SEASON: &str = include_str!("fixtures/tv_season.json");

/// Chemin du cache, avec la clé de la première page des tendances.
const TRENDING_KEY: &str = "/v1/tmdb/trending/all/week?page=1";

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
            "catalog-{}-{}",
            std::process::id(),
            COUNTER.fetch_add(1, Ordering::Relaxed)
        ));
        fs::create_dir_all(&directory).unwrap();
        Self(directory)
    }

    fn cache_file(&self) -> String {
        self.0.join("cache.sqlite").to_str().unwrap().to_owned()
    }

    fn directory(&self) -> String {
        self.0.to_str().unwrap().to_owned()
    }

    /// Connexion directe au fichier du cache, pour l'inspecter ou le vieillir.
    fn database(&self) -> Connection {
        Connection::open(self.cache_file()).unwrap()
    }

    fn entries(&self) -> i64 {
        self.database()
            .query_row("SELECT COUNT(*) FROM responses", [], |row| row.get(0))
            .unwrap()
    }

    fn body_of(&self, key: &str) -> Option<String> {
        self.database()
            .query_row(
                "SELECT CAST(body AS TEXT) FROM responses WHERE cache_key = ?1",
                [key],
                |row| row.get(0),
            )
            .ok()
    }

    /// Fait vieillir toutes les entrées de `seconds`.
    fn age_entries(&self, seconds: i64) {
        self.database()
            .execute(
                "UPDATE responses SET fetched_at = fetched_at - ?1",
                [seconds],
            )
            .unwrap();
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

fn session_body(access: &str, refresh: &str) -> serde_json::Value {
    json!({
        "access_token": access,
        "access_expires_in": 900,
        "refresh_token": refresh,
        "user": {
            "id": "u-1", "role": "member", "display_name": "Camille", "providers": ["apple"],
            "plex_mode": true
        },
    })
}

/// Compte connecté au serveur simulé (jeton d'accès `acces-1`), et son coffre.
async fn signed_in(server: &MockServer) -> (Arc<Account>, Arc<MemoryStore>) {
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .respond_with(
            ResponseTemplate::new(200).set_body_json(session_body("acces-1", "refresh-1")),
        )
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

/// Connecte `account` au compte `user_id` (jeton d'accès `acces-1`), en mode
/// Plex ou en compte libre.
async fn sign_in_as(server: &MockServer, account: &Account, user_id: &str, plex_mode: bool) {
    let mut body = session_body("acces-1", "refresh-1");
    body["user"]["id"] = json!(user_id);
    body["user"]["plex_mode"] = json!(plex_mode);
    let reply = Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .respond_with(ResponseTemplate::new(200).set_body_json(body))
        .up_to_n_times(1)
        .mount_as_scoped(server)
        .await;
    account
        .sign_in(SignInRequest {
            provider: IdentityProvider::Apple,
            id_token: "jeton-apple".into(),
            nonce: "nonce".into(),
            given_name: None,
        })
        .await
        .unwrap();
    drop(reply);
}

/// Même session, mais le serveur ne répond plus (le jeton d'accès, gardé en
/// mémoire seulement, est à renouveler : l'échec de transport est immédiat).
fn offline_copy(store: &Arc<MemoryStore>) -> Arc<Account> {
    Account::new(unreachable_uri(), store.clone()).unwrap()
}

/// Un `GET /v1/tmdb/<route>` avec le jeton d'accès de `signed_in`.
fn route(route: &str) -> MockBuilder {
    Mock::given(method("GET"))
        .and(path(format!("/v1/tmdb/{route}")))
        .and(header("authorization", "Bearer acces-1"))
}

fn ok(body: &str) -> ResponseTemplate {
    ResponseTemplate::new(200).set_body_raw(body, "application/json")
}

fn failure(status: u16, code: &str) -> ResponseTemplate {
    ResponseTemplate::new(status).set_body_json(json!({ "error": code }))
}

fn ids(page: &TitlePage) -> Vec<u64> {
    page.items.iter().map(|item| item.id).collect()
}

/// Corps d'une liste d'un seul titre, pour les tests qui ne regardent pas le détail.
fn one_title_page(page: u32) -> String {
    json!({
        "page": page,
        "results": [{ "id": 1, "title": "Titre", "name": "Titre", "media_type": "movie" }],
        "total_pages": 10
    })
    .to_string()
}

/// Serveur simulé, compte connecté, catalogue sans cache.
async fn setup() -> (MockServer, Arc<Catalog>) {
    let server = MockServer::start().await;
    let (account, _) = signed_in(&server).await;
    (server, Catalog::new(account, None))
}

// ------------------------------------------------------------------- listes

#[tokio::test]
async fn trending_is_read_with_the_session_and_unreadable_entries_are_skipped() {
    let (server, catalog) = setup().await;
    route("trending/all/week")
        .and(query_param("page", "1"))
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;

    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!((page.page, page.total_pages, page.stale), (1, 500, false));
    // Personne, entrées sans id, sans titre, au type inattendu : écartées.
    assert_eq!(ids(&page), vec![910001, 920002, 910004]);

    let movie = page.items.first().unwrap();
    assert_eq!(movie.media_type, MediaType::Movie);
    assert_eq!(movie.title, "Le Phare des brumes");
    assert_eq!(movie.year, Some(2026));
    assert_eq!(movie.release_date.as_deref(), Some("2026-10-14"));
    assert_eq!(movie.genre_ids, vec![18, 53]);
    assert_eq!(movie.vote_count, 1280);
    assert!((movie.rating - 7.412).abs() < 1e-9);
    assert_eq!(
        movie.poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w342/affichePhareBrumes01.jpg")
    );
    assert_eq!(
        movie.backdrop_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w780/fondPhareBrumes01.jpg")
    );

    let series = page.items.get(1).unwrap();
    assert_eq!(series.media_type, MediaType::Tv);
    assert_eq!(series.title, "L'Île aux marées");
    assert_eq!(series.year, Some(2026));

    // Tout est optionnel sauf l'identifiant et le titre.
    let bare = page.items.get(2).unwrap();
    assert_eq!((bare.year, bare.release_date.clone()), (None, None));
    assert_eq!(
        (bare.poster_url.clone(), bare.backdrop_url.clone()),
        (None, None)
    );
    assert_eq!(bare.overview, "");
}

#[tokio::test]
async fn every_shelf_calls_its_own_route_with_the_page() {
    let (server, catalog) = setup().await;
    let shelves = [
        (Shelf::TrendingWeek, "trending/all/week", MediaType::Movie),
        (
            Shelf::NowPlayingMovies,
            "movie/now_playing",
            MediaType::Movie,
        ),
        (Shelf::UpcomingMovies, "movie/upcoming", MediaType::Movie),
        (Shelf::TopRatedMovies, "movie/top_rated", MediaType::Movie),
        (Shelf::OnTheAirSeries, "tv/on_the_air", MediaType::Tv),
        (Shelf::TopRatedSeries, "tv/top_rated", MediaType::Tv),
    ];
    for (_, relayed, _) in shelves {
        route(relayed)
            .and(query_param("page", "3"))
            .respond_with(ok(&one_title_page(3)))
            .expect(1)
            .mount(&server)
            .await;
    }
    for (shelf, relayed, media_type) in shelves {
        let page = catalog.shelf(shelf, 3).await.unwrap();
        assert_eq!(page.page, 3, "{relayed}");
        let item = page.items.first().unwrap();
        // Une liste de séries donne des séries, même sans `media_type` ; les
        // tendances gardent le type de chaque titre (ici `movie`).
        assert_eq!(item.media_type, media_type, "{relayed}");
    }
}

#[tokio::test]
async fn series_lists_use_names_and_first_air_dates() {
    let (server, catalog) = setup().await;
    route("tv/on_the_air")
        .and(query_param("page", "2"))
        .respond_with(ok(TV_POPULAR))
        .mount(&server)
        .await;
    let page = catalog.shelf(Shelf::OnTheAirSeries, 2).await.unwrap();
    assert_eq!((page.page, page.total_pages), (2, 44));
    // La dernière entrée n'a pas de nom.
    assert_eq!(ids(&page), vec![920101, 920102]);
    let first = page.items.first().unwrap();
    assert_eq!(first.media_type, MediaType::Tv);
    assert_eq!(first.title, "L'Orbite lente");
    assert_eq!(first.year, Some(2025));
}

#[tokio::test]
async fn page_zero_is_the_first_page_and_pages_past_the_last_are_empty_without_a_request() {
    let (server, catalog) = setup().await;
    route("movie/now_playing")
        .and(query_param("page", "1"))
        .respond_with(ok(&one_title_page(1)))
        .expect(1)
        .mount(&server)
        .await;
    Mock::given(method("GET"))
        .and(path("/v1/tmdb/movie/now_playing"))
        .and(query_param("page", "501"))
        .respond_with(failure(400, "invalid_request"))
        .expect(0)
        .mount(&server)
        .await;
    assert_eq!(
        catalog
            .shelf(Shelf::NowPlayingMovies, 0)
            .await
            .unwrap()
            .page,
        1
    );
    let beyond = catalog.shelf(Shelf::NowPlayingMovies, 501).await.unwrap();
    assert!(beyond.items.is_empty());
    assert_eq!(
        (beyond.page, beyond.total_pages, beyond.stale),
        (501, 500, false)
    );
}

#[tokio::test]
async fn genres_are_listed_for_movies_and_series() {
    let (server, catalog) = setup().await;
    route("genre/movie/list")
        .respond_with(ok(GENRES))
        .expect(1)
        .mount(&server)
        .await;
    route("genre/tv/list")
        .respond_with(ok(
            r#"{"genres":[{"id":10759,"name":"Action et aventure"}]}"#,
        ))
        .expect(1)
        .mount(&server)
        .await;
    let movies = catalog.genres(MediaType::Movie).await.unwrap();
    let names: Vec<&str> = movies.iter().map(|genre| genre.name.as_str()).collect();
    assert_eq!(
        names,
        vec!["Action", "Aventure", "Animation", "Comédie", "Drame"]
    );
    assert_eq!(movies.first().unwrap().id, 28);
    let series = catalog.genres(MediaType::Tv).await.unwrap();
    assert_eq!(series.first().unwrap().id, 10759);
}

#[tokio::test]
async fn a_genre_is_browsed_by_popularity() {
    let (server, catalog) = setup().await;
    route("discover/movie")
        .and(query_param("with_genres", "28"))
        .and(query_param("sort_by", "popularity.desc"))
        .and(query_param("page", "2"))
        .respond_with(ok(&one_title_page(2)))
        .expect(1)
        .mount(&server)
        .await;
    route("discover/tv")
        .and(query_param("with_genres", "18"))
        .and(query_param("sort_by", "popularity.desc"))
        .and(query_param("page", "1"))
        .respond_with(ok(&one_title_page(1)))
        .expect(1)
        .mount(&server)
        .await;
    let movies = catalog.by_genre(MediaType::Movie, 28, 2).await.unwrap();
    assert_eq!(movies.items.first().unwrap().media_type, MediaType::Movie);
    let series = catalog.by_genre(MediaType::Tv, 18, 1).await.unwrap();
    assert_eq!(series.items.first().unwrap().media_type, MediaType::Tv);
}

/// Valeurs de `with_genres` reçues par `discover/<kind>`, dans l'ordre.
async fn requested_genres(server: &MockServer, kind: &str) -> Vec<String> {
    let discover = format!("/v1/tmdb/discover/{kind}");
    server
        .received_requests()
        .await
        .unwrap()
        .iter()
        .filter(|request| request.url.path() == discover)
        .filter_map(|request| {
            request
                .url
                .query_pairs()
                .find(|(key, _)| key == "with_genres")
                .map(|(_, value)| value.into_owned())
        })
        .collect()
}

#[tokio::test]
async fn a_movie_genre_is_translated_for_series() {
    let (server, catalog) = setup().await;
    route("discover/tv")
        .respond_with(ok(&one_title_page(1)))
        .mount(&server)
        .await;
    // (genre de film reçu, genre de série demandé à TMDB)
    let table = [
        (28, 10759),
        (12, 10759),
        (14, 10765),
        (878, 10765),
        (10752, 10768),
        (16, 16),
        (35, 35),
        (80, 80),
        (99, 99),
        (18, 18),
        (10751, 10751),
        (9648, 9648),
        (37, 37),
    ];
    for (movie_genre, _) in table {
        let page = catalog
            .by_genre(MediaType::Tv, movie_genre, 1)
            .await
            .unwrap();
        assert_eq!(
            page.items.first().unwrap().media_type,
            MediaType::Tv,
            "{movie_genre}"
        );
    }
    let expected: Vec<String> = table.iter().map(|(_, tv)| tv.to_string()).collect();
    assert_eq!(requested_genres(&server, "tv").await, expected);
}

#[tokio::test]
async fn a_movie_genre_without_a_series_equivalent_gives_an_empty_page_without_a_request() {
    let (server, catalog) = setup().await;
    Mock::given(method("GET"))
        .and(any())
        .respond_with(failure(500, "internal"))
        .expect(0)
        .mount(&server)
        .await;
    // Horreur, Musique, Romance, Thriller, Histoire, Téléfilm ; puis des
    // identifiants qui ne sont pas des genres de film (dont un genre de série).
    for genre in [27, 10402, 10749, 53, 36, 10770, 0, 10759] {
        for (asked, expected) in [(1, 1), (3, 3), (0, 1)] {
            let page = catalog.by_genre(MediaType::Tv, genre, asked).await.unwrap();
            assert!(page.items.is_empty(), "{genre}");
            assert_eq!(
                (page.page, page.total_pages, page.stale),
                (expected, 0, false),
                "{genre} page {asked}"
            );
        }
    }
}

#[tokio::test]
async fn a_movie_genre_is_never_translated_for_movies() {
    let (server, catalog) = setup().await;
    route("discover/movie")
        .respond_with(ok(&one_title_page(1)))
        .mount(&server)
        .await;
    // Même les genres sans équivalent série, et un identifiant de série, sont
    // transmis tels quels.
    let genres = [
        28, 12, 14, 878, 10752, 27, 10402, 10749, 53, 36, 10770, 10759,
    ];
    for genre in genres {
        let page = catalog.by_genre(MediaType::Movie, genre, 1).await.unwrap();
        assert_eq!(page.items.len(), 1, "{genre}");
    }
    let expected: Vec<String> = genres.iter().map(u32::to_string).collect();
    assert_eq!(requested_genres(&server, "movie").await, expected);
}

// ----------------------------------------------------------------- recherche

#[tokio::test]
async fn search_encodes_the_query_and_keeps_only_movies_and_series() {
    let (server, catalog) = setup().await;
    route("search/multi")
        .and(query_param("query", "lac & forêt"))
        .and(query_param("page", "1"))
        .respond_with(ok(SEARCH))
        .expect(1)
        .mount(&server)
        .await;
    // Les blancs de bord sont retirés.
    let page = catalog.search("  lac & forêt ".into(), 1).await.unwrap();
    // La personne et le film sans titre sont écartés.
    assert_eq!(ids(&page), vec![940001, 950002]);
    assert_eq!(page.total_pages, 3);
    assert_eq!(page.items.first().unwrap().media_type, MediaType::Movie);
    assert_eq!(page.items.get(1).unwrap().media_type, MediaType::Tv);
    assert!(!page.stale);
}

#[tokio::test]
async fn an_empty_search_gives_an_empty_page_without_a_request() {
    let (server, catalog) = setup().await;
    Mock::given(method("GET"))
        .and(any())
        .respond_with(failure(500, "internal"))
        .expect(0)
        .mount(&server)
        .await;
    for query in ["", "   ", "\n\t"] {
        let page = catalog.search(query.into(), 1).await.unwrap();
        assert!(page.items.is_empty(), "{query:?}");
        assert_eq!((page.page, page.total_pages, page.stale), (1, 1, false));
    }
}

#[tokio::test]
async fn a_long_search_is_cut_to_what_the_worker_accepts() {
    let (server, catalog) = setup().await;
    route("search/multi")
        .and(query_param("query", "é".repeat(100)))
        .respond_with(ok(SEARCH))
        .expect(1)
        .mount(&server)
        .await;
    catalog.search("é".repeat(150), 1).await.unwrap();
}

#[tokio::test]
async fn searches_are_never_cached_nor_read_from_the_cache() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;
    route("search/multi")
        .respond_with(ok(SEARCH))
        .expect(2)
        .mount(&server)
        .await;
    // Un premier appel crée le cache ; une entrée de recherche toute fraîche
    // y est posée à la main.
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    workspace
        .database()
        .execute(
            "INSERT INTO responses (cache_key, body, fetched_at)
             VALUES ('/v1/tmdb/search/multi?page=1&query=lac', CAST(?1 AS BLOB), strftime('%s','now'))",
            [SEARCH],
        )
        .unwrap();

    // Chaque recherche va au réseau, et n'enregistre rien.
    catalog.search("lac".into(), 1).await.unwrap();
    catalog.search("lac".into(), 1).await.unwrap();
    assert_eq!(workspace.entries(), 2);

    // Hors ligne, la recherche échoue au lieu de servir le cache.
    let offline = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    assert!(matches!(
        offline.search("lac".into(), 1).await,
        Err(CatalogError::Network)
    ));
}

// -------------------------------------------------------------------- fiches

#[tokio::test]
async fn a_movie_detail_is_complete() {
    let (server, catalog) = setup().await;
    route("movie/940001")
        .respond_with(ok(MOVIE_DETAIL))
        .expect(1)
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Movie, 940001).await.unwrap();

    let summary = &detail.summary;
    assert_eq!((summary.id, summary.media_type), (940001, MediaType::Movie));
    assert_eq!(summary.title, "La Maison du lac");
    assert_eq!(summary.year, Some(2019));
    assert_eq!(summary.genre_ids, vec![18, 53]);
    assert_eq!(
        summary.poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w500/afficheRecherche01.jpg")
    );
    assert_eq!(
        summary.backdrop_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w1280/fondMaisonLac01.jpg")
    );
    assert_eq!(
        detail.tagline.as_deref(),
        Some("Certains étés ne finissent jamais.")
    );
    let genres: Vec<&str> = detail
        .genres
        .iter()
        .map(|genre| genre.name.as_str())
        .collect();
    assert_eq!(genres, vec!["Drame", "Thriller"]);
    assert_eq!(detail.runtime_minutes, Some(112));
    assert_eq!(detail.status.as_deref(), Some("Released"));
    assert_eq!((detail.seasons_count, detail.episodes_count), (None, None));
    assert!(detail.seasons.is_empty());
    assert!(!detail.stale);

    // Casting : l'entrée sans nom et celle sans identifiant sont écartées.
    assert_eq!(detail.cast.len(), 2);
    let lead = detail.cast.first().unwrap();
    assert_eq!((lead.id, lead.name.as_str()), (5001, "Camille Exemple"));
    assert_eq!(lead.character.as_deref(), Some("Léa"));
    assert_eq!(
        lead.profile_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w185/profilCamille.jpg")
    );
    let second = detail.cast.get(1).unwrap();
    assert_eq!(
        (second.character.clone(), second.profile_url.clone()),
        (None, None)
    );
    assert_eq!(detail.directors, vec!["Alix Réalisateur"]);

    // Vidéos : YouTube seulement, clé piégée écartée, bande-annonce d'abord.
    let videos: Vec<(&str, VideoKind)> = detail
        .videos
        .iter()
        .map(|video| (video.youtube_key.as_str(), video.kind))
        .collect();
    assert_eq!(
        videos,
        vec![
            ("trailer-Key_01", VideoKind::Trailer),
            ("teaserKey001", VideoKind::Teaser)
        ]
    );
    assert_eq!(
        detail.videos.first().unwrap().name,
        "Bande-annonce officielle"
    );

    // Similaires : de petites affiches, du même type ; sans titre : écarté.
    assert_eq!(detail.similar.len(), 1);
    let similar = detail.similar.first().unwrap();
    assert_eq!((similar.id, similar.media_type), (940010, MediaType::Movie));
    assert_eq!(
        similar.poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w342/afficheSimilaire1.jpg")
    );
}

#[tokio::test]
async fn a_series_detail_has_seasons_and_creators() {
    let (server, catalog) = setup().await;
    route("tv/920002")
        .respond_with(ok(TV_DETAIL))
        .expect(1)
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Tv, 920002).await.unwrap();
    assert_eq!(detail.summary.media_type, MediaType::Tv);
    assert_eq!(detail.summary.title, "L'Île aux marées");
    assert_eq!(detail.summary.year, Some(2026));
    // Durée d'un épisode : `episode_run_time` est vide, repli sur le dernier.
    assert_eq!(detail.runtime_minutes, Some(51));
    assert_eq!(
        (detail.seasons_count, detail.episodes_count),
        (Some(1), Some(6))
    );
    assert_eq!(detail.status.as_deref(), Some("Returning Series"));
    assert_eq!(detail.tagline, None);
    assert_eq!(detail.directors, vec!["Inès Créatrice"]);
    let numbers: Vec<u32> = detail.seasons.iter().map(|season| season.number).collect();
    // Les épisodes spéciaux (saison 0) ne sont pas proposés.
    assert_eq!(numbers, vec![1]);
    let season = detail.seasons.first().unwrap();
    assert_eq!(
        (season.name.as_str(), season.episode_count),
        ("Saison 1", 6)
    );
    assert_eq!(season.air_date.as_deref(), Some("2026-09-03"));
    assert_eq!(
        season.poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w342/afficheSaison1.jpg")
    );
    assert!(detail.videos.is_empty());
    assert_eq!(detail.similar.first().unwrap().media_type, MediaType::Tv);
}

#[tokio::test]
async fn a_detail_cuts_the_cast_to_twenty() {
    let (server, catalog) = setup().await;
    let mut root: serde_json::Value = serde_json::from_str(MOVIE_DETAIL).unwrap();
    root["credits"]["cast"] = (0..35)
        .map(|i| json!({ "id": 100 + i, "name": format!("Acteur {i}"), "order": i }))
        .collect();
    route("movie/940001")
        .respond_with(ok(&root.to_string()))
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Movie, 940001).await.unwrap();
    assert_eq!(detail.cast.len(), 20);
    assert_eq!(detail.cast.first().unwrap().name, "Acteur 0");
    assert_eq!(detail.cast.get(19).unwrap().name, "Acteur 19");
}

#[tokio::test]
async fn a_detail_without_a_title_is_unexpected() {
    let (server, catalog) = setup().await;
    route("movie/5")
        .respond_with(ok(r#"{"id": 5, "overview": "Sans titre."}"#))
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.detail(MediaType::Movie, 5).await,
        Err(CatalogError::Unexpected)
    ));
}

#[tokio::test]
async fn a_season_lists_its_episodes() {
    let (server, catalog) = setup().await;
    route("tv/920002/season/1")
        .respond_with(ok(TV_SEASON))
        .expect(1)
        .mount(&server)
        .await;
    let season = catalog.season(920002, 1).await.unwrap();
    assert_eq!((season.number, season.name.as_str()), (1, "Saison 1"));
    assert_eq!(season.overview, "La première saison.");
    assert!(!season.stale);
    // Les deux entrées sans numéro lisible sont écartées.
    assert_eq!(season.episodes.len(), 2);
    let first = season.episodes.first().unwrap();
    assert_eq!((first.number, first.name.as_str()), (1, "Marée basse"));
    assert_eq!(first.runtime_minutes, Some(52));
    assert_eq!(first.air_date.as_deref(), Some("2026-09-03"));
    assert_eq!(
        first.still_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w300/stillEpisode1.jpg")
    );
    assert!((first.rating - 7.9).abs() < 1e-9);
    let second = season.episodes.get(1).unwrap();
    assert_eq!(
        (second.runtime_minutes, second.still_url.clone()),
        (None, None)
    );
    assert_eq!(second.overview, "");
}

#[tokio::test]
async fn identifiers_the_worker_would_refuse_are_not_found_without_a_request() {
    let (server, catalog) = setup().await;
    Mock::given(method("GET"))
        .and(any())
        .respond_with(failure(400, "invalid_request"))
        .expect(0)
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.detail(MediaType::Movie, 0).await,
        Err(CatalogError::NotFound)
    ));
    assert!(matches!(
        catalog.detail(MediaType::Tv, 10_000_000_000).await,
        Err(CatalogError::NotFound)
    ));
    assert!(matches!(
        catalog.season(0, 1).await,
        Err(CatalogError::NotFound)
    ));
    assert!(matches!(
        catalog.season(920002, 100).await,
        Err(CatalogError::NotFound)
    ));
}

// ------------------------------------------------------------------- erreurs

#[tokio::test]
async fn server_failures_map_to_catalog_errors() {
    let (server, catalog) = setup().await;
    route("movie/1")
        .respond_with(failure(404, "not_found"))
        .mount(&server)
        .await;
    route("movie/2")
        .respond_with(failure(503, "provider_unavailable"))
        .mount(&server)
        .await;
    route("movie/3")
        .respond_with(failure(500, "internal"))
        .mount(&server)
        .await;
    route("movie/4")
        .respond_with(ResponseTemplate::new(502).set_body_string("<html>"))
        .mount(&server)
        .await;
    route("movie/5")
        .respond_with(failure(400, "invalid_request"))
        .mount(&server)
        .await;
    route("movie/6")
        .respond_with(ResponseTemplate::new(200).set_body_string("<html>"))
        .mount(&server)
        .await;
    route("movie/7")
        .respond_with(ok(r#"{"partiel": true}"#))
        .mount(&server)
        .await;
    route("movie/8")
        .respond_with(ResponseTemplate::new(404).set_body_string("Not Found"))
        .mount(&server)
        .await;

    let detail = |id| catalog.detail(MediaType::Movie, id);
    assert!(matches!(detail(1).await, Err(CatalogError::NotFound)));
    assert!(matches!(detail(2).await, Err(CatalogError::Unavailable)));
    assert!(matches!(detail(3).await, Err(CatalogError::Server)));
    assert!(matches!(detail(4).await, Err(CatalogError::Server)));
    assert!(matches!(detail(5).await, Err(CatalogError::Unexpected)));
    assert!(matches!(detail(6).await, Err(CatalogError::Unexpected)));
    assert!(matches!(detail(7).await, Err(CatalogError::Unexpected)));
    assert!(matches!(detail(8).await, Err(CatalogError::Unexpected)));
}

#[tokio::test]
async fn lists_and_genres_with_an_unreadable_body_are_unexpected() {
    let (server, catalog) = setup().await;
    route("movie/now_playing")
        .respond_with(ok(r#"{"page": 1}"#))
        .mount(&server)
        .await;
    route("genre/tv/list")
        .respond_with(ok("[]"))
        .mount(&server)
        .await;
    route("tv/9/season/1")
        .respond_with(ok("{}"))
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.shelf(Shelf::NowPlayingMovies, 1).await,
        Err(CatalogError::Unexpected)
    ));
    assert!(matches!(
        catalog.genres(MediaType::Tv).await,
        Err(CatalogError::Unexpected)
    ));
    assert!(matches!(
        catalog.season(9, 1).await,
        Err(CatalogError::Unexpected)
    ));
}

#[tokio::test]
async fn without_a_session_the_catalog_is_signed_out_and_sends_nothing() {
    let server = MockServer::start().await;
    Mock::given(any())
        .respond_with(failure(500, "internal"))
        .expect(0)
        .mount(&server)
        .await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    let catalog = Catalog::new(account, None);
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::SignedOut)
    ));
}

#[tokio::test]
async fn a_rejected_token_is_renewed_once_and_the_call_retried() {
    let (server, catalog) = setup().await;
    route("trending/all/week")
        .respond_with(failure(401, "unauthorized"))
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
        .and(path("/v1/tmdb/trending/all/week"))
        .and(header("authorization", "Bearer acces-2"))
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;
    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(page.items.len(), 3);
}

#[tokio::test]
async fn a_revoked_session_is_signed_out() {
    let (server, catalog) = setup().await;
    route("trending/all/week")
        .respond_with(failure(401, "unauthorized"))
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(failure(401, "session_expired"))
        .expect(1)
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::SignedOut)
    ));
}

#[tokio::test]
async fn an_unreachable_server_is_a_network_error() {
    let server = MockServer::start().await;
    let (_, store) = signed_in(&server).await;
    let catalog = Catalog::new(offline_copy(&store), None);
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::Network)
    ));
    assert!(matches!(
        catalog.detail(MediaType::Movie, 1).await,
        Err(CatalogError::Network)
    ));
}

// --------------------------------------------------------------------- cache

/// Catalogue avec cache dans `workspace`, sur un serveur simulé.
async fn cached_setup(workspace: &Workspace) -> (MockServer, Arc<MemoryStore>, Arc<Catalog>) {
    let server = MockServer::start().await;
    let (account, store) = signed_in(&server).await;
    let catalog = Catalog::new(account, Some(workspace.cache_file()));
    (server, store, catalog)
}

#[tokio::test]
async fn a_fresh_entry_is_served_without_the_network_even_after_a_restart() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;

    let first = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    let second = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(first, second);
    assert!(!second.stale);
    assert_eq!(workspace.entries(), 1);
    assert_eq!(workspace.body_of(TRENDING_KEY).as_deref(), Some(TRENDING));

    // Nouveau lancement : même fichier, même réponse sans réseau.
    let (account, _) = signed_in(&server).await;
    let relaunched = Catalog::new(account, Some(workspace.cache_file()));
    assert_eq!(
        relaunched.shelf(Shelf::TrendingWeek, 1).await.unwrap(),
        first
    );
}

#[tokio::test]
async fn each_page_and_parameter_has_its_own_entry() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("movie/now_playing")
        .respond_with(ok(&one_title_page(1)))
        .expect(2)
        .mount(&server)
        .await;
    route("discover/movie")
        .respond_with(ok(&one_title_page(1)))
        .expect(2)
        .mount(&server)
        .await;
    catalog.shelf(Shelf::NowPlayingMovies, 1).await.unwrap();
    catalog.shelf(Shelf::NowPlayingMovies, 2).await.unwrap();
    catalog.by_genre(MediaType::Movie, 28, 1).await.unwrap();
    catalog.by_genre(MediaType::Movie, 35, 1).await.unwrap();
    assert_eq!(workspace.entries(), 4);
    assert!(
        workspace
            .body_of("/v1/tmdb/movie/now_playing?page=2")
            .is_some()
    );
    assert!(
        workspace
            .body_of("/v1/tmdb/discover/movie?page=1&sort_by=popularity.desc&with_genres=35")
            .is_some()
    );
}

#[tokio::test]
async fn an_entry_older_than_five_minutes_is_refreshed_from_the_network() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(&one_title_page(1)))
        .up_to_n_times(1)
        .expect(1)
        .mount(&server)
        .await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;

    assert_eq!(
        catalog
            .shelf(Shelf::TrendingWeek, 1)
            .await
            .unwrap()
            .items
            .len(),
        1
    );
    workspace.age_entries(301);
    let refreshed = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(refreshed.items.len(), 3);
    assert!(!refreshed.stale);
    // L'entrée remplacée est neuve : un troisième appel ne va plus au réseau.
    assert_eq!(workspace.body_of(TRENDING_KEY).as_deref(), Some(TRENDING));
    assert_eq!(
        catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap(),
        refreshed
    );
}

#[tokio::test]
async fn a_stale_entry_is_served_when_the_service_or_the_server_fails() {
    for (status, code) in [
        (503, "provider_unavailable"),
        (500, "internal"),
        (502, "bad_gateway"),
    ] {
        let workspace = Workspace::new();
        let (server, _, catalog) = cached_setup(&workspace).await;
        route("trending/all/week")
            .respond_with(ok(TRENDING))
            .up_to_n_times(1)
            .mount(&server)
            .await;
        route("trending/all/week")
            .respond_with(failure(status, code))
            .mount(&server)
            .await;

        let fresh = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
        workspace.age_entries(600);
        let stale = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
        assert!(stale.stale, "{status}");
        assert_eq!(stale.items, fresh.items);
        // Le périmé n'est pas retouché : il reste périmé.
        assert_eq!(workspace.entries(), 1);
    }
}

#[tokio::test]
async fn a_stale_entry_is_served_without_network_and_the_flag_reaches_details_and_seasons() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    route("movie/940001")
        .respond_with(ok(MOVIE_DETAIL))
        .expect(1)
        .mount(&server)
        .await;
    route("tv/920002/season/1")
        .respond_with(ok(TV_SEASON))
        .expect(1)
        .mount(&server)
        .await;
    route("genre/movie/list")
        .respond_with(ok(GENRES))
        .expect(1)
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Movie, 940001).await.unwrap();
    let season = catalog.season(920002, 1).await.unwrap();
    let genres = catalog.genres(MediaType::Movie).await.unwrap();
    workspace.age_entries(3_600);

    // Le serveur ne répond plus du tout.
    let offline = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    let stale_detail = offline.detail(MediaType::Movie, 940001).await.unwrap();
    assert!(stale_detail.stale);
    assert_eq!(stale_detail.summary, detail.summary);
    assert_eq!(stale_detail.cast, detail.cast);
    let stale_season = offline.season(920002, 1).await.unwrap();
    assert!(stale_season.stale);
    assert_eq!(stale_season.episodes, season.episodes);
    assert_eq!(offline.genres(MediaType::Movie).await.unwrap(), genres);
}

#[tokio::test]
async fn without_a_cached_copy_a_failure_stays_an_error() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(failure(503, "provider_unavailable"))
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::Unavailable)
    ));
    let offline = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    assert!(matches!(
        offline.shelf(Shelf::NowPlayingMovies, 1).await,
        Err(CatalogError::Network)
    ));
}

#[tokio::test]
async fn other_failures_never_fall_back_to_the_cache() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();

    // Introuvable : l'entrée en cache ne ressuscite pas un titre disparu.
    workspace.age_entries(600);
    route("trending/all/week")
        .respond_with(failure(404, "not_found"))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::NotFound)
    ));

    // Réponse illisible : erreur, et le bon corps en cache est conservé.
    route("trending/all/week")
        .respond_with(ok(r#"{"autre": true}"#))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::Unexpected)
    ));
    assert_eq!(workspace.body_of(TRENDING_KEY).as_deref(), Some(TRENDING));

    // Session expirée : se reconnecter, pas de contenu périmé.
    route("trending/all/week")
        .respond_with(failure(401, "unauthorized"))
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/refresh"))
        .respond_with(failure(401, "session_expired"))
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::SignedOut)
    ));
}

#[tokio::test]
async fn an_unreadable_body_is_never_cached() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ResponseTemplate::new(200).set_body_string("<html>maintenance</html>"))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .mount(&server)
        .await;

    assert!(matches!(
        catalog.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::Unexpected)
    ));
    assert_eq!(workspace.entries(), 0);
    // Le bon corps qui suit est, lui, enregistré.
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(workspace.entries(), 1);
}

#[tokio::test]
async fn an_unreadable_cached_body_is_ignored() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(2)
        .mount(&server)
        .await;
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    // Corps illisible en cache (ancienne version de l'app, corruption).
    workspace
        .database()
        .execute(
            "UPDATE responses SET body = CAST('pas du json' AS BLOB)",
            [],
        )
        .unwrap();

    // Frais mais illisible : le réseau est sollicité, le corps réparé.
    assert_eq!(
        catalog
            .shelf(Shelf::TrendingWeek, 1)
            .await
            .unwrap()
            .items
            .len(),
        3
    );
    assert_eq!(workspace.body_of(TRENDING_KEY).as_deref(), Some(TRENDING));

    // Périmé, illisible et hors ligne : l'erreur, pas du contenu cassé.
    workspace
        .database()
        .execute(
            "UPDATE responses SET body = CAST('pas du json' AS BLOB), fetched_at = 1",
            [],
        )
        .unwrap();
    let offline = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    assert!(matches!(
        offline.shelf(Shelf::TrendingWeek, 1).await,
        Err(CatalogError::Network)
    ));
}

#[tokio::test]
async fn old_and_surplus_entries_are_pruned_when_the_cache_opens() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    drop(catalog);

    let thirty_one_days = 31 * 24 * 3600;
    {
        let database = workspace.database();
        let now: i64 = database
            .query_row("SELECT MAX(fetched_at) FROM responses", [], |row| {
                row.get(0)
            })
            .unwrap();
        database
            .execute(
                "INSERT INTO responses (cache_key, body, fetched_at) VALUES ('vieille', x'00', ?1)",
                [now - thirty_one_days],
            )
            .unwrap();
        // 450 entrées récentes, de plus en plus anciennes : k0 la plus récente.
        for i in 0..450_i64 {
            database
                .execute(
                    "INSERT INTO responses (cache_key, body, fetched_at) VALUES (?1, x'00', ?2)",
                    rusqlite::params![format!("k{i}"), now - 1 - i],
                )
                .unwrap();
        }
    }
    assert_eq!(workspace.entries(), 452);

    // Un nouveau lancement ouvre le cache et l'élague.
    let (account, _) = signed_in(&server).await;
    let relaunched = Catalog::new(account, Some(workspace.cache_file()));
    relaunched.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(workspace.entries(), 400);
    assert!(workspace.body_of("vieille").is_none());
    assert!(workspace.body_of(TRENDING_KEY).is_some());
    assert!(workspace.body_of("k0").is_some());
    // Les plus anciennes au-delà du plafond sont parties.
    assert!(workspace.body_of("k449").is_none());
}

#[tokio::test]
async fn a_cache_that_cannot_open_is_never_fatal() {
    let workspace = Workspace::new();
    // Un dossier, un chemin sans parent, un chemin vide : aucun n'est une base.
    let unusable = [
        Some(workspace.directory()),
        Some(format!("{}/absent/cache.sqlite", workspace.directory())),
        Some(String::new()),
        None,
    ];
    for cache_path in unusable {
        let server = MockServer::start().await;
        let (account, _) = signed_in(&server).await;
        let catalog = Catalog::new(account, cache_path.clone());
        route("trending/all/week")
            .respond_with(ok(TRENDING))
            .expect(2)
            .mount(&server)
            .await;
        // Sans cache : chaque lecture va au réseau, et réussit.
        assert_eq!(
            catalog
                .shelf(Shelf::TrendingWeek, 1)
                .await
                .unwrap()
                .items
                .len(),
            3,
            "{cache_path:?}"
        );
        let again = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
        assert!(!again.stale);
    }
    // Rien n'a été créé à la place du dossier.
    assert!(!PathBuf::from(workspace.directory()).join("absent").exists());
}

#[tokio::test]
async fn a_corrupted_cache_file_is_never_fatal() {
    let workspace = Workspace::new();
    fs::write(
        workspace.cache_file(),
        b"ceci n'est pas une base SQLite, loin de l'etre",
    )
    .unwrap();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;
    assert_eq!(
        catalog
            .shelf(Shelf::TrendingWeek, 1)
            .await
            .unwrap()
            .items
            .len(),
        3
    );
}

// ------------------------------------------------- langue d'origine (Découvrir)

/// Page de titres `(id, langue d'origine, genres)`.
fn page_with_languages(
    page: u32,
    total_pages: u32,
    titles: &[(u64, Option<&str>, &[u32])],
) -> String {
    let results: Vec<serde_json::Value> = titles
        .iter()
        .map(|(id, language, genres)| {
            json!({
                "id": id, "title": "Titre", "media_type": "movie",
                "original_language": language, "genre_ids": genres
            })
        })
        .collect();
    json!({ "page": page, "results": results, "total_pages": total_pages }).to_string()
}

#[tokio::test]
async fn discover_keeps_european_titles_and_japanese_animation_only() {
    let (server, catalog) = setup().await;
    let body = page_with_languages(
        1,
        5,
        &[
            (1, Some("fr"), &[18]),
            (2, Some("ko"), &[18]),
            (3, Some("en"), &[28]),
            (4, Some("ja"), &[16, 10759]),
            (5, Some("ja"), &[18]),
            (6, Some("hi"), &[16]),
            (7, None, &[35]),
            (8, Some("ES"), &[]),
            (9, Some("zh"), &[]),
        ],
    );
    route("trending/all/week")
        .and(query_param("page", "1"))
        .respond_with(ok(&body))
        .mount(&server)
        .await;
    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    // Coréen, japonais hors animation, hindi et chinois écartés ; sans langue :
    // gardé.
    assert_eq!(ids(&page), vec![1, 3, 4, 7, 8]);
}

#[tokio::test]
async fn genres_and_similar_titles_are_sorted_by_language_too() {
    let (server, catalog) = setup().await;
    route("discover/movie")
        .respond_with(ok(&page_with_languages(
            1,
            5,
            &[(1, Some("th"), &[28]), (2, Some("it"), &[28])],
        )))
        .mount(&server)
        .await;
    let page = catalog.by_genre(MediaType::Movie, 28, 1).await.unwrap();
    assert_eq!(ids(&page), vec![2]);

    route("movie/42")
        .respond_with(ok(&json!({
            "id": 42, "title": "Fiche", "original_language": "ko",
            "similar": { "results": [
                { "id": 7, "title": "A", "original_language": "ko", "poster_path": "/a.jpg", "vote_count": 90 },
                { "id": 8, "title": "B", "original_language": "de", "poster_path": "/b.jpg", "vote_count": 90 }
            ] }
        })
        .to_string()))
        .mount(&server)
        .await;
    // La fiche elle-même reste lisible, quelle que soit sa langue.
    let detail = catalog.detail(MediaType::Movie, 42).await.unwrap();
    assert_eq!(detail.summary.id, 42);
    let similar: Vec<u64> = detail.similar.iter().map(|title| title.id).collect();
    assert_eq!(similar, vec![8]);
}

#[tokio::test]
async fn search_keeps_every_language() {
    let (server, catalog) = setup().await;
    route("search/multi")
        .respond_with(ok(&page_with_languages(
            1,
            1,
            &[(1, Some("ko"), &[18]), (2, Some("ja"), &[18])],
        )))
        .mount(&server)
        .await;
    let page = catalog.search("titre".to_owned(), 1).await.unwrap();
    assert_eq!(ids(&page), vec![1, 2]);
}

#[tokio::test]
async fn a_page_emptied_by_the_language_sort_is_skipped() {
    let (server, catalog) = setup().await;
    for (number, language) in [(2, "ko"), (3, "zh")] {
        route("movie/now_playing")
            .and(query_param("page", number.to_string()))
            .respond_with(ok(&page_with_languages(
                number,
                9,
                &[(number.into(), Some(language), &[])],
            )))
            .expect(1)
            .mount(&server)
            .await;
    }
    route("movie/now_playing")
        .and(query_param("page", "4"))
        .respond_with(ok(&page_with_languages(4, 9, &[(40, Some("en"), &[])])))
        .expect(1)
        .mount(&server)
        .await;
    let page = catalog.shelf(Shelf::NowPlayingMovies, 2).await.unwrap();
    // La page rendue porte son vrai numéro : l'interface reprend à la 5.
    assert_eq!((page.page, ids(&page)), (4, vec![40]));
}

#[tokio::test]
async fn skipping_stops_at_the_last_page_and_after_three_pages() {
    let (server, catalog) = setup().await;
    route("tv/on_the_air")
        .and(query_param("page", "9"))
        .respond_with(ok(&page_with_languages(9, 9, &[(1, Some("ko"), &[])])))
        .expect(1)
        .mount(&server)
        .await;
    let last = catalog.shelf(Shelf::OnTheAirSeries, 9).await.unwrap();
    assert_eq!((last.page, last.items.len()), (9, 0));

    for number in 1..=4 {
        route("tv/top_rated")
            .and(query_param("page", number.to_string()))
            .respond_with(ok(&page_with_languages(
                number,
                50,
                &[(1, Some("ja"), &[18])],
            )))
            .expect(1)
            .mount(&server)
            .await;
    }
    let page = catalog.shelf(Shelf::TopRatedSeries, 1).await.unwrap();
    // Trois pages vides sautées, la quatrième est rendue même vide.
    assert_eq!((page.page, page.items.len()), (4, 0));
}

// ---------------------------------------------------- découverte personnalisée

/// Un `GET` hors du relais TMDB, avec le jeton d'accès de `signed_in`.
fn worker_route(route: &str) -> MockBuilder {
    Mock::given(method("GET"))
        .and(path(route.to_owned()))
        .and(header("authorization", "Bearer acces-1"))
}

/// Titre d'une liste, proposable (affiche, votes) et de langue européenne.
fn listed(id: u64, media_type: &str) -> serde_json::Value {
    json!({
        "id": id, "media_type": media_type, "title": format!("Titre {id}"),
        "name": format!("Titre {id}"), "poster_path": "/p.jpg", "vote_count": 300,
        "original_language": "fr"
    })
}

fn on_plex(page: &TitlePage) -> Vec<(u64, bool)> {
    page.items
        .iter()
        .map(|item| (item.id, item.on_plex))
        .collect()
}

#[tokio::test]
async fn titles_present_on_plex_are_marked_with_one_library_read() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [2], "tv": [1, 3]}"#))
        .expect(1)
        .mount(&server)
        .await;
    route("trending/all/week")
        .respond_with(ok(&json!({ "page": 1, "total_pages": 1, "results": [
            listed(1, "movie"), listed(2, "movie"), listed(3, "tv")
        ]})
        .to_string()))
        .mount(&server)
        .await;
    route("search/multi")
        .respond_with(ok(
            &json!({ "page": 1, "total_pages": 1, "results": [listed(2, "movie")] }).to_string(),
        ))
        .mount(&server)
        .await;

    // Le type compte : le film 1 n'est pas la série 1.
    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(on_plex(&page), vec![(1, false), (2, true), (3, true)]);
    // La recherche est marquée aussi, sans relire la bibliothèque.
    let found = catalog.search("titre".into(), 1).await.unwrap();
    assert_eq!(on_plex(&found), vec![(2, true)]);
}

#[tokio::test]
async fn an_unreadable_library_marks_nothing_and_never_fails() {
    for reply in [
        ok("pas du json"),
        failure(503, "provider_unavailable"),
        failure(404, "not_found"),
    ] {
        let (server, catalog) = setup().await;
        worker_route("/v1/library")
            .respond_with(reply)
            .expect(1)
            .mount(&server)
            .await;
        route("trending/all/week")
            .respond_with(ok(
                &json!({ "page": 1, "total_pages": 1, "results": [listed(1, "movie")] })
                    .to_string(),
            ))
            .mount(&server)
            .await;
        // Deux lectures de suite : l'échec n'est pas retenté à chaque rangée.
        for _ in 0..2 {
            let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
            assert_eq!(on_plex(&page), vec![(1, false)]);
        }
    }
}

#[tokio::test]
async fn for_you_is_one_page_sorted_by_language_and_marked() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [], "tv": [12]}"#))
        .mount(&server)
        .await;
    let mut foreign = listed(13, "movie");
    foreign["original_language"] = json!("th");
    worker_route("/v1/discover/for-you")
        .respond_with(ok(&json!({ "source": "tmdb", "results": [
            listed(11, "movie"), listed(12, "tv"), foreign, { "id": 14 }
        ]})
        .to_string()))
        .expect(1)
        .mount(&server)
        .await;
    let for_you = catalog.for_you().await.unwrap();
    assert!(!for_you.by_assistant);
    let page = for_you.page;
    assert_eq!((page.page, page.total_pages, page.stale), (1, 1, false));
    assert_eq!(on_plex(&page), vec![(11, false), (12, true)]);
    assert_eq!(
        page.items.get(1).map(|item| item.media_type),
        Some(MediaType::Tv)
    );
}

#[tokio::test]
async fn an_empty_for_you_reads_no_library() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [], "tv": []}"#))
        .expect(0)
        .mount(&server)
        .await;
    worker_route("/v1/discover/for-you")
        .respond_with(ok(r#"{"results": []}"#))
        .mount(&server)
        .await;
    let for_you = catalog.for_you().await.unwrap();
    assert!(for_you.page.items.is_empty());
    // Serveur d'avant les choix de Claude : pas de `source`, donc TMDB.
    assert!(!for_you.by_assistant);
}

#[tokio::test]
async fn for_you_says_when_the_assistant_chose() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [11], "tv": []}"#))
        .mount(&server)
        .await;
    worker_route("/v1/discover/for-you")
        .respond_with(ok(&json!({ "source": "assistant", "results": [
            listed(12, "tv"), listed(11, "movie")
        ]})
        .to_string()))
        .mount(&server)
        .await;
    let for_you = catalog.for_you().await.unwrap();
    assert!(for_you.by_assistant);
    assert_eq!(on_plex(&for_you.page), vec![(12, false), (11, true)]);
}

#[tokio::test]
async fn recently_added_keeps_every_language() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [21, 22], "tv": []}"#))
        .mount(&server)
        .await;
    let mut foreign = listed(22, "movie");
    foreign["original_language"] = json!("ko");
    worker_route("/v1/library/recent")
        .respond_with(ok(
            &json!({ "results": [listed(21, "movie"), foreign] }).to_string()
        ))
        .mount(&server)
        .await;
    let page = catalog.recently_added().await.unwrap();
    assert_eq!(on_plex(&page), vec![(21, true), (22, true)]);
}

#[tokio::test]
async fn personalised_rows_map_failures_and_unreadable_bodies() {
    let (server, catalog) = setup().await;
    worker_route("/v1/discover/for-you")
        .respond_with(failure(503, "provider_unavailable"))
        .mount(&server)
        .await;
    worker_route("/v1/library/recent")
        .respond_with(ok(r#"{"results": "non"}"#))
        .mount(&server)
        .await;
    assert!(matches!(
        catalog.for_you().await,
        Err(CatalogError::Unavailable)
    ));
    assert!(matches!(
        catalog.recently_added().await,
        Err(CatalogError::Unexpected)
    ));
}

#[tokio::test]
async fn the_last_for_you_is_kept_for_its_account_only() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [31], "tv": []}"#))
        .mount(&server)
        .await;
    worker_route("/v1/discover/for-you")
        .respond_with(ok(&json!({ "source": "assistant", "results": [
            listed(31, "movie"), listed(32, "tv")
        ]})
        .to_string()))
        .expect(2)
        .mount(&server)
        .await;
    assert_eq!(catalog.cached_for_you().await, None);
    let read = catalog.for_you().await.unwrap();
    assert!(read.by_assistant);
    // Toujours relue sur le réseau, même juste après (accord, watchlist).
    assert_eq!(catalog.for_you().await.unwrap(), read);
    drop(catalog);
    workspace.age_entries(3 * 24 * 3600);

    // Nouveau lancement, serveur injoignable : la rangée et ses badges sont là.
    let relaunched = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    assert_eq!(relaunched.cached_for_you().await, Some(read));
    // Seulement la copie gardée : la lecture, elle, échoue faute de réseau.
    assert!(matches!(
        relaunched.for_you().await,
        Err(CatalogError::Network)
    ));

    // Un autre compte sur cet appareil ne lit jamais celle du précédent.
    let other_server = MockServer::start().await;
    let mut other = session_body("acces-2", "refresh-2");
    other["user"]["id"] = json!("u-2");
    Mock::given(method("POST"))
        .and(path("/v1/auth/sign-in"))
        .respond_with(ResponseTemplate::new(200).set_body_json(other))
        .mount(&other_server)
        .await;
    let other_account = Account::new(other_server.uri(), Arc::new(MemoryStore::default())).unwrap();
    other_account
        .sign_in(SignInRequest {
            provider: IdentityProvider::Apple,
            id_token: "jeton-apple".into(),
            nonce: "nonce".into(),
            given_name: None,
        })
        .await
        .unwrap();
    let other_catalog = Catalog::new(other_account.clone(), Some(workspace.cache_file()));
    assert_eq!(other_catalog.cached_for_you().await, None);

    // Sans compte connecté : rien.
    other_account.sign_out().await;
    assert_eq!(other_catalog.cached_for_you().await, None);
}

#[tokio::test]
async fn an_empty_or_failed_for_you_gives_no_kept_row() {
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    worker_route("/v1/discover/for-you")
        .respond_with(ok(r#"{"results": []}"#))
        .up_to_n_times(1)
        .mount(&server)
        .await;
    worker_route("/v1/discover/for-you")
        .respond_with(ok(r#"{"results": "non"}"#))
        .mount(&server)
        .await;
    assert!(catalog.for_you().await.unwrap().page.items.is_empty());
    assert_eq!(catalog.cached_for_you().await, None);
    // Une réponse illisible ne remplace pas ce qui est gardé.
    assert!(matches!(
        catalog.for_you().await,
        Err(CatalogError::Unexpected)
    ));
    assert_eq!(catalog.cached_for_you().await, None);
}

/// Fiche de film avec des titres proches et, si demandé, une saga.
fn detail_with_related(collection: Option<u64>) -> String {
    let mut root = json!({
        "id": 50, "title": "Fiche", "original_language": "fr",
        "recommendations": { "results": [listed(51, "movie"), listed(52, "movie"), listed(53, "movie")] },
        "similar": { "results": [listed(54, "movie")] }
    });
    if let Some(id) = collection {
        root["belongs_to_collection"] = json!({ "id": id, "name": "Saga" });
    }
    root.to_string()
}

#[tokio::test]
async fn related_titles_put_what_is_on_plex_first() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [50, 53, 54], "tv": []}"#))
        .mount(&server)
        .await;
    route("movie/50")
        .respond_with(ok(&detail_with_related(None)))
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Movie, 50).await.unwrap();
    assert!(detail.summary.on_plex);
    let related: Vec<(u64, bool)> = detail
        .similar
        .iter()
        .map(|title| (title.id, title.on_plex))
        .collect();
    assert_eq!(
        related,
        vec![(53, true), (54, true), (51, false), (52, false)]
    );
    assert!(detail.collection.is_empty());
}

#[tokio::test]
async fn a_film_of_a_saga_lists_the_other_films() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [61], "tv": []}"#))
        .mount(&server)
        .await;
    route("movie/50")
        .respond_with(ok(&detail_with_related(Some(9))))
        .mount(&server)
        .await;
    route("collection/9")
        .respond_with(ok(&json!({ "id": 9, "parts": [
            { "id": 62, "title": "Deux", "poster_path": "/2.jpg", "release_date": "2024-02-28" },
            { "id": 50, "title": "Fiche", "poster_path": "/f.jpg", "release_date": "2022-01-01" },
            { "id": 61, "title": "Un", "poster_path": "/1.jpg", "release_date": "2021-09-15" }
        ]})
        .to_string()))
        .expect(1)
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Movie, 50).await.unwrap();
    let saga: Vec<(u64, bool)> = detail
        .collection
        .iter()
        .map(|film| (film.id, film.on_plex))
        .collect();
    assert_eq!(saga, vec![(61, true), (62, false)]);
}

#[tokio::test]
async fn an_unreadable_saga_never_fails_the_detail() {
    for reply in [
        ok("{}"),
        failure(404, "not_found"),
        failure(503, "provider_unavailable"),
    ] {
        let (server, catalog) = setup().await;
        route("movie/50")
            .respond_with(ok(&detail_with_related(Some(9))))
            .mount(&server)
            .await;
        route("collection/9")
            .respond_with(reply)
            .mount(&server)
            .await;
        let detail = catalog.detail(MediaType::Movie, 50).await.unwrap();
        assert!(detail.collection.is_empty());
        assert_eq!(detail.similar.len(), 4);
    }
}

// ------------------------------------------------------ recherche avec l'IA

#[tokio::test]
async fn ask_sends_the_trimmed_sentence_and_marks_titles() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [21], "tv": []}"#))
        .mount(&server)
        .await;
    let mut foreign = listed(23, "movie");
    // La recherche avec l'IA garde toutes les langues : la personne a demandé.
    foreign["original_language"] = json!("ko");
    Mock::given(method("POST"))
        .and(path("/v1/discover/ask"))
        .and(header("authorization", "Bearer acces-1"))
        .and(body_json(json!({ "query": "un thriller coréen" })))
        .respond_with(ok(&json!({ "results": [
            listed(21, "movie"), listed(22, "tv"), foreign, { "id": "illisible" }
        ]})
        .to_string()))
        .expect(1)
        .mount(&server)
        .await;
    let page = catalog.ask("  un thriller coréen  ".into()).await.unwrap();
    assert_eq!(on_plex(&page), vec![(21, true), (22, false), (23, false)]);
}

#[tokio::test]
async fn ask_names_each_failure() {
    let (server, catalog) = setup().await;
    assert!(matches!(
        catalog.ask("   ".into()).await,
        Err(AskError::EmptyQuery)
    ));
    for (status, code, expected) in [
        (409, "assistant_not_configured", "NotAvailable"),
        (502, "assistant_auth_failed", "NotAvailable"),
        (503, "assistant_unavailable", "Busy"),
        (429, "rate_limited", "LimitReached"),
    ] {
        server.reset().await;
        Mock::given(method("POST"))
            .and(path("/v1/discover/ask"))
            .respond_with(failure(status, code))
            .mount(&server)
            .await;
        let error = catalog.ask("drôle".into()).await.unwrap_err();
        assert_eq!(format!("{error:?}"), expected, "{code}");
    }
}

#[tokio::test]
async fn ask_cuts_a_long_sentence() {
    let (server, catalog) = setup().await;
    let long = "é".repeat(300);
    Mock::given(method("POST"))
        .and(path("/v1/discover/ask"))
        .and(body_json(json!({ "query": "é".repeat(200) })))
        .respond_with(ok(r#"{"results": []}"#))
        .expect(1)
        .mount(&server)
        .await;
    assert!(catalog.ask(long).await.unwrap().items.is_empty());
    assert_eq!(heywatchlist_core::ask_query_max_length(), 200);
}

#[tokio::test]
async fn ask_counts_an_emoji_as_two_like_the_worker() {
    let (server, catalog) = setup().await;
    // 150 emojis = 300 unités UTF-16 : le Worker refuserait plus de 200.
    Mock::given(method("POST"))
        .and(path("/v1/discover/ask"))
        .and(body_json(json!({ "query": "🎬".repeat(100) })))
        .respond_with(ok(r#"{"results": []}"#))
        .expect(1)
        .mount(&server)
        .await;
    assert!(
        catalog
            .ask("🎬".repeat(150))
            .await
            .unwrap()
            .items
            .is_empty()
    );
}

// ------------------------------------------------------------ lien vers Plex

#[tokio::test]
async fn plex_link_is_read_and_any_failure_means_none() {
    let (server, catalog) = setup().await;
    let url = "https://app.plex.tv/desktop/#!/server/abc/details?key=%2Flibrary%2Fmetadata%2F11";
    worker_route("/v1/library/link")
        .and(query_param("media_type", "movie"))
        .and(query_param("id", "603"))
        .respond_with(ok(&json!({ "url": url, "app_url": "plex://libraries/abc/unmatched/%2Flibrary%2Fmetadata%2F11" }).to_string()))
        .mount(&server)
        .await;
    worker_route("/v1/library/link")
        .and(query_param("id", "604"))
        .respond_with(ok(r#"{"url": "javascript:alert(1)"}"#))
        .mount(&server)
        .await;
    worker_route("/v1/library/link")
        .and(query_param("id", "606"))
        .respond_with(ok(
            &json!({ "url": url, "app_url": "intent://x" }).to_string()
        ))
        .mount(&server)
        .await;
    worker_route("/v1/library/link")
        .and(query_param("id", "605"))
        .respond_with(failure(404, "not_found"))
        .mount(&server)
        .await;
    assert_eq!(
        catalog.plex_link(MediaType::Movie, 603).await,
        Some(PlexLink {
            web: url.to_owned(),
            app: Some("plex://libraries/abc/unmatched/%2Flibrary%2Fmetadata%2F11".to_owned()),
        })
    );
    // Un lien d'app qui n'est pas `plex:` est écarté ; le lien web reste.
    assert_eq!(
        catalog.plex_link(MediaType::Movie, 606).await,
        Some(PlexLink {
            web: url.to_owned(),
            app: None
        })
    );
    assert_eq!(catalog.plex_link(MediaType::Movie, 604).await, None);
    assert_eq!(catalog.plex_link(MediaType::Movie, 605).await, None);
    assert_eq!(catalog.plex_link(MediaType::Movie, 0).await, None);
}

// ------------------------------------------------- copie gardée, sans réseau

#[tokio::test]
async fn a_kept_shelf_is_given_at_any_age_without_the_network_even_after_a_restart() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .expect(1)
        .mount(&server)
        .await;

    // Rien de gardé tant que la liste n'a pas été lue.
    assert_eq!(catalog.cached_shelf(Shelf::TrendingWeek).await, None);
    let read = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();

    // Bien au-delà des 5 minutes : toujours rendue, sans second appel.
    workspace.age_entries(3 * 24 * 3600);
    let kept = catalog.cached_shelf(Shelf::TrendingWeek).await.unwrap();
    assert_eq!(kept, read);
    assert!(!kept.stale);
    // Une autre liste n'a rien de gardé.
    assert_eq!(catalog.cached_shelf(Shelf::NowPlayingMovies).await, None);

    // Nouveau lancement, serveur injoignable : la copie est là quand même.
    let relaunched = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    assert_eq!(
        relaunched.cached_shelf(Shelf::TrendingWeek).await,
        Some(read)
    );
}

#[tokio::test]
async fn kept_genres_and_recent_arrivals_are_given_without_the_network() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    route("genre/movie/list")
        .respond_with(ok(GENRES))
        .expect(1)
        .mount(&server)
        .await;
    worker_route("/v1/library/recent")
        .respond_with(ok(
            &json!({ "results": [listed(7, "movie"), listed(8, "tv")] }).to_string(),
        ))
        .expect(1)
        .mount(&server)
        .await;
    assert_eq!(catalog.cached_genres(MediaType::Movie).await, None);
    assert_eq!(catalog.cached_recently_added().await, None);

    let genres = catalog.genres(MediaType::Movie).await.unwrap();
    let recent = catalog.recently_added().await.unwrap();
    workspace.age_entries(3600);

    let relaunched = Catalog::new(offline_copy(&store), Some(workspace.cache_file()));
    assert_eq!(
        relaunched.cached_genres(MediaType::Movie).await,
        Some(genres)
    );
    assert_eq!(relaunched.cached_genres(MediaType::Tv).await, None);
    assert_eq!(relaunched.cached_recently_added().await, Some(recent));
}

#[tokio::test]
async fn a_kept_shelf_carries_the_plex_badges_of_the_kept_library() {
    let workspace = Workspace::new();
    let (server, store, catalog) = cached_setup(&workspace).await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [2], "tv": []}"#))
        .expect(1)
        .mount(&server)
        .await;
    route("trending/all/week")
        .respond_with(ok(&json!({ "page": 1, "total_pages": 1, "results": [
            listed(1, "movie"), listed(2, "movie")
        ]})
        .to_string()))
        .expect(1)
        .mount(&server)
        .await;
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    workspace.age_entries(3600);

    // Bibliothèque en mémoire, puis (nouveau lancement) seulement gardée.
    for catalog in [
        catalog,
        Catalog::new(offline_copy(&store), Some(workspace.cache_file())),
    ] {
        let kept = catalog.cached_shelf(Shelf::TrendingWeek).await.unwrap();
        assert_eq!(on_plex(&kept), vec![(1, false), (2, true)]);
    }
}

#[tokio::test]
async fn nothing_is_kept_without_a_cache_or_when_the_kept_copy_is_unusable() {
    // Sans cache.
    let (server, catalog) = setup().await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .mount(&server)
        .await;
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(catalog.cached_shelf(Shelf::TrendingWeek).await, None);

    // Copie illisible, puis copie lisible mais sans titre : rien à afficher.
    let workspace = Workspace::new();
    let (server, _, catalog) = cached_setup(&workspace).await;
    route("trending/all/week")
        .respond_with(ok(TRENDING))
        .mount(&server)
        .await;
    catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    for body in [
        "pas du json",
        r#"{"page": 1, "total_pages": 1, "results": []}"#,
    ] {
        workspace
            .database()
            .execute(
                "UPDATE responses SET body = CAST(?1 AS BLOB) WHERE cache_key = ?2",
                [body, TRENDING_KEY],
            )
            .unwrap();
        assert_eq!(catalog.cached_shelf(Shelf::TrendingWeek).await, None);
    }
}

// ------------------------------------------- compte libre, changement de compte

/// Fiche de film avec ses plateformes en France.
fn detail_with_providers() -> String {
    json!({
        "id": 70, "title": "Fiche", "original_language": "fr",
        "watch/providers": { "results": { "FR": {
            "flatrate": [{ "provider_id": 8, "provider_name": "Abonnement", "logo_path": "/a.jpg", "display_priority": 1 }],
            "ads": [{ "provider_id": 9, "provider_name": "Avec pub", "display_priority": 2 }],
            "buy": [{ "provider_id": 10, "provider_name": "Achat", "display_priority": 3 }]
        }}}
    })
    .to_string()
}

#[tokio::test]
async fn a_free_account_sees_nothing_from_plex_and_asks_nothing_about_it() {
    let workspace = Workspace::new();
    let server = MockServer::start().await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    sign_in_as(&server, &account, "u-libre", false).await;
    let catalog = Catalog::new(account, Some(workspace.cache_file()));
    for target in ["/v1/library", "/v1/library/recent", "/v1/library/link"] {
        worker_route(target)
            .respond_with(ok(
                r#"{"movie": [1, 70], "tv": [], "results": [], "url": "https://x.fr"}"#,
            ))
            .expect(0)
            .mount(&server)
            .await;
    }
    route("trending/all/week")
        .respond_with(ok(
            &json!({ "page": 1, "total_pages": 1, "results": [listed(1, "movie")] }).to_string(),
        ))
        .mount(&server)
        .await;
    route("movie/70")
        .respond_with(ok(&detail_with_providers()))
        .mount(&server)
        .await;

    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(on_plex(&page), vec![(1, false)]);
    let kept = catalog.cached_shelf(Shelf::TrendingWeek).await.unwrap();
    assert_eq!(on_plex(&kept), vec![(1, false)]);
    assert!(catalog.recently_added().await.unwrap().items.is_empty());
    assert_eq!(catalog.cached_recently_added().await, None);
    assert_eq!(catalog.plex_link(MediaType::Movie, 70).await, None);

    // « Où regarder » : pour un compte libre seulement.
    let detail = catalog.detail(MediaType::Movie, 70).await.unwrap();
    assert!(!detail.summary.on_plex);
    let watch = detail.watch.unwrap();
    assert_eq!(
        watch.subscription,
        vec![WatchProvider {
            id: 8,
            name: "Abonnement".into(),
            logo_url: Some("https://image.tmdb.org/t/p/w154/a.jpg".into()),
        }]
    );
    assert_eq!(watch.free.first().map(|p| p.id), Some(9));
    assert_eq!(watch.rent_or_buy.first().map(|p| p.id), Some(10));
}

#[tokio::test]
async fn an_account_in_plex_mode_has_no_watch_section() {
    let (server, catalog) = setup().await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [], "tv": []}"#))
        .mount(&server)
        .await;
    route("movie/70")
        .respond_with(ok(&detail_with_providers()))
        .mount(&server)
        .await;
    let detail = catalog.detail(MediaType::Movie, 70).await.unwrap();
    assert_eq!(detail.watch, None);
}

#[tokio::test]
async fn plex_badges_and_recent_arrivals_never_cross_to_another_account() {
    let workspace = Workspace::new();
    let server = MockServer::start().await;
    let account = Account::new(server.uri(), Arc::new(MemoryStore::default())).unwrap();
    sign_in_as(&server, &account, "u-cercle", true).await;
    let catalog = Catalog::new(account.clone(), Some(workspace.cache_file()));
    let library = worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [2], "tv": []}"#))
        .expect(1)
        .mount_as_scoped(&server)
        .await;
    worker_route("/v1/library/recent")
        .respond_with(ok(&json!({ "results": [listed(2, "movie")] }).to_string()))
        .expect(1)
        .mount(&server)
        .await;
    route("trending/all/week")
        .respond_with(ok(&json!({ "page": 1, "total_pages": 1, "results": [
            listed(1, "movie"), listed(2, "movie")
        ]})
        .to_string()))
        .mount(&server)
        .await;
    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(on_plex(&page), vec![(1, false), (2, true)]);
    assert_eq!(
        on_plex(&catalog.recently_added().await.unwrap()),
        vec![(2, true)]
    );
    drop(library);

    // Même appareil, même processus : un compte libre prend la suite.
    account.sign_out().await;
    sign_in_as(&server, &account, "u-libre", false).await;
    let kept = catalog.cached_shelf(Shelf::TrendingWeek).await.unwrap();
    assert_eq!(on_plex(&kept), vec![(1, false), (2, false)]);
    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(on_plex(&page), vec![(1, false), (2, false)]);
    assert_eq!(catalog.cached_recently_added().await, None);

    // Puis un autre compte du cercle : il relit sa propre bibliothèque, rien
    // de celle du premier n'est repris.
    account.sign_out().await;
    sign_in_as(&server, &account, "u-cercle-2", true).await;
    worker_route("/v1/library")
        .respond_with(ok(r#"{"movie": [1], "tv": []}"#))
        .expect(1)
        .mount(&server)
        .await;
    assert_eq!(catalog.cached_recently_added().await, None);
    let kept = catalog.cached_shelf(Shelf::TrendingWeek).await.unwrap();
    assert_eq!(on_plex(&kept), vec![(1, false), (2, false)]);
    let page = catalog.shelf(Shelf::TrendingWeek, 1).await.unwrap();
    assert_eq!(on_plex(&page), vec![(1, true), (2, false)]);
}

// --------------------------------------------------------------- compression

/// `{"genres":[{"id":28,"name":"Action"}]}` compressé en gzip.
const GZIPPED_GENRES: &[u8] = &[
    31, 139, 8, 0, 0, 0, 0, 0, 2, 255, 171, 86, 74, 79, 205, 43, 74, 45, 86, 178, 138, 174, 86,
    202, 76, 81, 178, 50, 178, 208, 81, 202, 75, 204, 77, 85, 178, 82, 114, 76, 46, 201, 204, 207,
    83, 170, 141, 173, 5, 0, 137, 224, 189, 244, 38, 0, 0, 0,
];

#[tokio::test]
async fn compressed_answers_are_asked_for_and_read() {
    let (server, catalog) = setup().await;
    route("genre/movie/list")
        .respond_with(
            ResponseTemplate::new(200)
                .insert_header("content-encoding", "gzip")
                .set_body_raw(GZIPPED_GENRES, "application/json"),
        )
        .mount(&server)
        .await;

    let genres = catalog.genres(MediaType::Movie).await.unwrap();
    assert_eq!(genres.len(), 1);
    assert_eq!(genres.first().unwrap().name, "Action");

    let requests = server.received_requests().await.unwrap();
    let asked = requests
        .iter()
        .find(|request| request.url.path() == "/v1/tmdb/genre/movie/list")
        .and_then(|request| request.headers.get("accept-encoding"))
        .and_then(|value| value.to_str().ok())
        .unwrap()
        .to_owned();
    assert!(asked.contains("gzip") && asked.contains("br"), "{asked}");
}
