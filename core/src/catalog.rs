//! Catalogue TMDB : tendances, listes, genres, recherche, fiches et saisons,
//! lus par le relais du Worker (`/v1/tmdb/…`) avec la session du compte.
//!
//! Le cœur ne produit aucun texte affiché : il rend des types, et les textes
//! venant de TMDB (titres, synopsis, noms) sont des données. Les réponses sont
//! décodées avec tolérance (voir `tmdb`) et gardées dans un cache SQLite pour
//! le hors ligne (voir `cache`).

use std::collections::HashSet;
use std::sync::Arc;

use tokio::sync::{Mutex, OnceCell};

use crate::account::Account;
use crate::api::ApiFailure;
use crate::cache::{Cache, unix_now};
use crate::tmdb::{self, Origin};

/// Dernière page acceptée par le Worker (et par TMDB).
const MAX_PAGE: u32 = 500;
/// Pages vides (tri par langue d'origine) sautées d'affilée, au plus.
const MAX_SKIPPED_PAGES: u32 = 3;
/// Longueur maximale d'une recherche acceptée par le Worker, en caractères.
const MAX_QUERY_CHARS: usize = 100;
/// Plus grand identifiant accepté par le Worker (10 chiffres).
pub(crate) const MAX_ID: u64 = 9_999_999_999;
/// Plus grand numéro de saison accepté par le Worker.
pub(crate) const MAX_SEASON: u32 = 99;

/// Film ou série.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum MediaType {
    Movie,
    Tv,
}

impl MediaType {
    pub(crate) fn wire(self) -> &'static str {
        match self {
            Self::Movie => "movie",
            Self::Tv => "tv",
        }
    }

    pub(crate) fn from_wire(raw: &str) -> Option<Self> {
        match raw {
            "movie" => Some(Self::Movie),
            "tv" => Some(Self::Tv),
            _ => None,
        }
    }
}

/// Liste du catalogue, une rangée de l'écran Découvrir.
///
/// `TrendingWeek` mêle films et séries ; les autres sont les listes TMDB
/// correspondantes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Shelf {
    TrendingWeek,
    PopularMovies,
    NowPlayingMovies,
    UpcomingMovies,
    TopRatedMovies,
    PopularSeries,
    OnTheAirSeries,
    TopRatedSeries,
}

impl Shelf {
    /// Chemin relayé (après `/v1/tmdb/`) et type des titres de la liste
    /// (`None` : mélange, chaque titre porte le sien).
    fn route(self) -> (&'static str, Option<MediaType>) {
        match self {
            Self::TrendingWeek => ("trending/all/week", None),
            Self::PopularMovies => ("movie/popular", Some(MediaType::Movie)),
            Self::NowPlayingMovies => ("movie/now_playing", Some(MediaType::Movie)),
            Self::UpcomingMovies => ("movie/upcoming", Some(MediaType::Movie)),
            Self::TopRatedMovies => ("movie/top_rated", Some(MediaType::Movie)),
            Self::PopularSeries => ("tv/popular", Some(MediaType::Tv)),
            Self::OnTheAirSeries => ("tv/on_the_air", Some(MediaType::Tv)),
            Self::TopRatedSeries => ("tv/top_rated", Some(MediaType::Tv)),
        }
    }
}

/// Un titre dans une liste (affiche, titre, année, note).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct TitleSummary {
    pub id: u64,
    pub media_type: MediaType,
    pub title: String,
    pub year: Option<u32>,
    /// `AAAA-MM-JJ`.
    pub release_date: Option<String>,
    pub overview: String,
    pub poster_url: Option<String>,
    pub backdrop_url: Option<String>,
    /// Note moyenne sur 10.
    pub rating: f64,
    pub vote_count: u32,
    pub genre_ids: Vec<u32>,
    /// Déjà présent sur Plex (une série : dès son premier épisode). Toujours
    /// `false` quand la bibliothèque n'a pas pu être lue.
    pub on_plex: bool,
}

/// Une page de titres. `stale` : lue dans le cache faute de réseau.
/// Titres proposés au compte sur Découvrir.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ForYou {
    pub page: TitlePage,
    /// Titres choisis par Claude d'après l'historique Plex (accord donné) :
    /// la rangée s'appelle « Choisi pour toi ». Sinon, recommandations de
    /// TMDB : « Pour toi ».
    pub by_assistant: bool,
}

/// Liens « Ouvrir dans Plex » : `web` (app.plex.tv, ouvert dans le
/// navigateur) et `app`, lien `plex:` de l'app Plex pour Android, à essayer
/// d'abord ; l'app retombe sur `web` si l'app Plex ne l'ouvre pas.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlexLink {
    pub web: String,
    pub app: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct TitlePage {
    pub items: Vec<TitleSummary>,
    pub page: u32,
    pub total_pages: u32,
    pub stale: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Genre {
    pub id: u32,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CastMember {
    pub id: u64,
    pub name: String,
    pub character: Option<String>,
    pub profile_url: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum VideoKind {
    Trailer,
    Teaser,
    Clip,
    Featurette,
    Other,
}

/// Vidéo hébergée par YouTube (les autres hébergeurs sont écartés).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Video {
    /// Identifiant de la vidéo : `https://www.youtube.com/watch?v=<clé>`.
    pub youtube_key: String,
    pub name: String,
    pub kind: VideoKind,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SeasonSummary {
    pub number: u32,
    pub name: String,
    pub episode_count: u32,
    pub air_date: Option<String>,
    pub poster_url: Option<String>,
}

/// Plateforme où regarder un titre en France (données de JustWatch, par TMDB).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WatchProvider {
    pub id: u32,
    pub name: String,
    pub logo_url: Option<String>,
}

/// « Où regarder » un titre en France, par type d'offre ; chaque liste dans
/// l'ordre de TMDB, sans doublon. Toutes vides : aucune offre connue en France.
/// L'interface cite JustWatch, la source de TMDB.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WatchOptions {
    /// Inclus dans un abonnement.
    pub subscription: Vec<WatchProvider>,
    /// Gratuit, avec ou sans publicité.
    pub free: Vec<WatchProvider>,
    /// À louer ou à acheter.
    pub rent_or_buy: Vec<WatchProvider>,
}

/// Fiche complète d'un film ou d'une série.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct TitleDetail {
    pub summary: TitleSummary,
    pub tagline: Option<String>,
    pub genres: Vec<Genre>,
    /// Film : durée ; série : durée d'un épisode.
    pub runtime_minutes: Option<u32>,
    pub status: Option<String>,
    pub seasons_count: Option<u32>,
    pub episodes_count: Option<u32>,
    pub seasons: Vec<SeasonSummary>,
    /// Vingt acteurs au plus, dans l'ordre du générique.
    pub cast: Vec<CastMember>,
    /// Réalisateurs (film) ou créateurs (série).
    pub directors: Vec<String>,
    /// Bandes-annonces d'abord.
    pub videos: Vec<Video>,
    /// Titres proches (recommandations de TMDB, complétées par ses
    /// similaires), ceux présents sur Plex d'abord. Vingt au plus.
    pub similar: Vec<TitleSummary>,
    /// Film d'une saga : les autres films de la saga, dans l'ordre de sortie.
    /// Vide pour une série, un film hors saga ou une saga illisible.
    pub collection: Vec<TitleSummary>,
    /// « Où regarder », pour un compte libre seulement : un compte associé
    /// regarde sur Plex. `None` : pas de section (compte associé, ou fiche
    /// gardée sur l'appareil d'avant les plateformes).
    pub watch: Option<WatchOptions>,
    pub stale: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Episode {
    pub number: u32,
    pub name: String,
    pub overview: String,
    pub air_date: Option<String>,
    pub runtime_minutes: Option<u32>,
    pub still_url: Option<String>,
    pub rating: f64,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SeasonDetail {
    pub number: u32,
    pub name: String,
    pub overview: String,
    pub episodes: Vec<Episode>,
    pub stale: bool,
}

/// Erreur d'une lecture du catalogue. L'interface traduit chaque cas en
/// français ; le texte ci-dessous ne sert qu'aux journaux.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum CatalogError {
    /// Pas de réseau, serveur injoignable ou délai dépassé (et rien en cache).
    #[error("network unavailable")]
    Network,
    /// Session absente, expirée ou révoquée : se reconnecter.
    #[error("signed out")]
    SignedOut,
    /// Titre, saison ou page inconnus.
    #[error("not found")]
    NotFound,
    /// Le service du catalogue (TMDB) ne répond pas (et rien en cache).
    #[error("catalog unavailable")]
    Unavailable,
    /// Erreur du serveur (5xx) (et rien en cache).
    #[error("server error")]
    Server,
    /// Réponse imprévue : statut, format illisible.
    #[error("unexpected response")]
    Unexpected,
    /// Défaillance interne.
    #[error("internal error")]
    Internal,
}

impl From<ApiFailure> for CatalogError {
    fn from(failure: ApiFailure) -> Self {
        match failure {
            ApiFailure::Network => Self::Network,
            ApiFailure::SignedOut => Self::SignedOut,
            ApiFailure::NotFound => Self::NotFound,
            ApiFailure::Unavailable => Self::Unavailable,
            ApiFailure::Server => Self::Server,
            // Le catalogue n'envoie que des requêtes valides : un refus est imprévu.
            ApiFailure::Rejected
            | ApiFailure::Unexpected
            | ApiFailure::AssistantOff
            | ApiFailure::AssistantBusy
            | ApiFailure::LimitReached => Self::Unexpected,
            ApiFailure::Internal => Self::Internal,
        }
    }
}

/// Longueur maximale (en unités UTF-16, comme `String.length` du Worker) d'une phrase de recherche avec l'IA.
const MAX_ASK_QUERY: usize = 200;

/// Longueur maximale d'une phrase de recherche avec l'IA, pour le champ de saisie.
#[uniffi::export]
pub fn ask_query_max_length() -> u32 {
    MAX_ASK_QUERY as u32
}

/// Erreur d'une recherche avec l'IA. L'interface traduit chaque cas en
/// français ; le texte ci-dessous ne sert qu'aux journaux.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum AskError {
    /// Pas de réseau, serveur injoignable ou délai dépassé.
    #[error("network unavailable")]
    Network,
    /// Session absente, expirée ou révoquée : se reconnecter.
    #[error("signed out")]
    SignedOut,
    /// Phrase vide.
    #[error("empty query")]
    EmptyQuery,
    /// L'administrateur n'a pas réglé Claude, ou sa clé est refusée.
    #[error("assistant not available")]
    NotAvailable,
    /// Claude ne répond pas pour l'instant : réessayer plus tard.
    #[error("assistant busy")]
    Busy,
    /// Limite de recherches du jour atteinte.
    #[error("daily limit reached")]
    LimitReached,
    /// Réponse imprévue.
    #[error("unexpected response")]
    Unexpected,
    /// Défaillance interne.
    #[error("internal error")]
    Internal,
}

impl From<ApiFailure> for AskError {
    fn from(failure: ApiFailure) -> Self {
        match failure {
            ApiFailure::Network => Self::Network,
            ApiFailure::SignedOut => Self::SignedOut,
            ApiFailure::AssistantOff => Self::NotAvailable,
            ApiFailure::AssistantBusy | ApiFailure::Unavailable | ApiFailure::Server => Self::Busy,
            ApiFailure::LimitReached => Self::LimitReached,
            ApiFailure::Internal => Self::Internal,
            ApiFailure::NotFound | ApiFailure::Rejected | ApiFailure::Unexpected => {
                Self::Unexpected
            }
        }
    }
}

/// Catalogue de l'app. Un seul par processus suffit, construit avec l'unique
/// [`Account`] : la session et le renouvellement du jeton sont ceux du compte.
#[derive(uniffi::Object)]
pub struct Catalog {
    account: Arc<Account>,
    cache_path: Option<String>,
    /// Ouvert à la première lecture, hors du fil de l'interface. `None` dedans :
    /// ouverture impossible, on se passe de cache.
    cache: OnceCell<Option<Cache>>,
    /// Titres présents sur Plex, gardés en mémoire quelques minutes : toutes
    /// les rangées d'un écran partagent une seule lecture.
    library: Mutex<Option<Library>>,
}

/// Titres présents sur Plex lus pour le compte `owner`, et l'heure (secondes
/// Unix) où les relire.
struct Library {
    owner: String,
    present: Arc<HashSet<(MediaType, u64)>>,
    expires_at: i64,
}

/// « Arrivé récemment », servi par le Worker hors du relais TMDB.
const RECENT_TARGET: &str = "/v1/library/recent";
/// « Pour toi », calculé par le Worker pour le compte connecté.
const FOR_YOU_TARGET: &str = "/v1/discover/for-you";
/// Titres présents sur Plex, servis par le Worker.
const LIBRARY_TARGET: &str = "/v1/library";

/// Durée de vie en mémoire de la bibliothèque lue.
const LIBRARY_TTL: i64 = 300;
/// Après un échec de lecture : nouvel essai, sans insister à chaque rangée.
const LIBRARY_RETRY: i64 = 30;

#[uniffi::export(async_runtime = "tokio")]
impl Catalog {
    /// `cache_path` : fichier du cache hors ligne (dossier privé de l'app).
    /// `None`, ou un fichier inutilisable : pas de cache, jamais d'échec.
    #[uniffi::constructor]
    pub fn new(account: Arc<Account>, cache_path: Option<String>) -> Arc<Self> {
        Arc::new(Self {
            account,
            cache_path,
            cache: OnceCell::new(),
            library: Mutex::new(None),
        })
    }

    /// Une page d'une liste du catalogue.
    pub async fn shelf(&self, shelf: Shelf, page: u32) -> Result<TitlePage, CatalogError> {
        let (path, context) = shelf.route();
        self.titles(path, context, &[], page, true, Origin::European)
            .await
    }

    /// Première page d'une liste telle qu'elle est gardée sur l'appareil,
    /// quel que soit son âge et sans appel réseau : l'écran l'affiche tout de
    /// suite ; [`Catalog::shelf`] met la copie à jour pour la prochaine fois. `None` : rien de gardé
    /// (ou rien de lisible), l'écran attend alors la lecture.
    pub async fn cached_shelf(&self, shelf: Shelf) -> Option<TitlePage> {
        let (path, context) = shelf.route();
        let target = target(path, &[("page", "1")]);
        self.kept_page(&target, context, Origin::European).await
    }

    /// Comme [`Catalog::cached_shelf`], pour les genres.
    pub async fn cached_genres(&self, media_type: MediaType) -> Option<Vec<Genre>> {
        let target = target(&format!("genre/{}/list", media_type.wire()), &[]);
        self.kept(&target, tmdb::decode_genres)
            .await
            .filter(|genres| !genres.is_empty())
    }

    /// Comme [`Catalog::cached_shelf`], pour « Arrivé récemment » : la copie
    /// du compte connecté, s'il est en mode Plex ; `None` sinon.
    pub async fn cached_recently_added(&self) -> Option<TitlePage> {
        let owner = self.plex_owner().await?;
        self.kept_page(&account_key(RECENT_TARGET, &owner), None, Origin::Any)
            .await
    }

    /// Genres de films ou de séries, en français.
    pub async fn genres(&self, media_type: MediaType) -> Result<Vec<Genre>, CatalogError> {
        let target = target(&format!("genre/{}/list", media_type.wire()), &[]);
        let (genres, _) = self.fetch(target, true, tmdb::decode_genres).await?;
        Ok(genres)
    }

    /// Titres d'un genre, du plus populaire au moins populaire.
    ///
    /// `genre_id` est toujours un identifiant de genre de **film** (celui de
    /// `genres(MediaType::Movie)`), y compris pour les séries : le cœur le
    /// traduit en genre de série, les interfaces n'ont aucune correspondance
    /// à faire. Un genre de film sans équivalent série (Horreur, Musique,
    /// Romance, Thriller, Histoire, Téléfilm) rend une page vide
    /// (`total_pages` à 0) sans appel réseau.
    pub async fn by_genre(
        &self,
        media_type: MediaType,
        genre_id: u32,
        page: u32,
    ) -> Result<TitlePage, CatalogError> {
        let genre_id = match media_type {
            MediaType::Movie => genre_id,
            MediaType::Tv => match tv_genre(genre_id) {
                Some(tv_id) => tv_id,
                None => return Ok(empty_page(page.max(1), 0)),
            },
        };
        let genre = genre_id.to_string();
        let params = [
            ("sort_by", "popularity.desc"),
            ("with_genres", genre.as_str()),
        ];
        self.titles(
            &format!("discover/{}", media_type.wire()),
            Some(media_type),
            &params,
            page,
            true,
            Origin::European,
        )
        .await
    }

    /// Recherche de films et de séries. Une requête vide ou blanche rend une
    /// page vide sans appel réseau. Jamais mise en cache.
    pub async fn search(&self, query: String, page: u32) -> Result<TitlePage, CatalogError> {
        let query: String = query.trim().chars().take(MAX_QUERY_CHARS).collect();
        let query = query.trim_end();
        if query.is_empty() {
            return Ok(empty_page(page.max(1), 1));
        }
        self.titles(
            "search/multi",
            None,
            &[("query", query)],
            page,
            false,
            Origin::Any,
        )
        .await
    }

    /// « Pour toi » : titres recommandés par TMDB à partir des derniers ajouts
    /// de la watchlist du compte (calcul du Worker), jamais un titre déjà dans
    /// sa watchlist. Une seule page ; vide tant que la watchlist est vide.
    ///
    /// Toujours lue sur le réseau (accord, watchlist et choix du jour changent) ;
    /// une réponse lisible est gardée au nom du compte pour
    /// [`Catalog::cached_for_you`].
    pub async fn for_you(&self) -> Result<ForYou, CatalogError> {
        let body = self.account.get_bytes(FOR_YOU_TARGET).await?;
        let mut for_you = tmdb::decode_for_you(&body).ok_or(CatalogError::Unexpected)?;
        if let Some(user_id) = self.account.user_id().await
            && let Some(cache) = self.cache().await
        {
            let key = account_key(FOR_YOU_TARGET, &user_id);
            cache.put(&key, &body, unix_now());
        }
        if !for_you.page.items.is_empty() {
            mark(self.library().await.as_ref(), &mut for_you.page.items);
        }
        Ok(for_you)
    }

    /// Dernier « Pour toi » (ou « Choisi pour toi ») lu pour le compte
    /// connecté, quel que soit son âge et sans appel réseau : l'écran
    /// l'affiche tout de suite ; [`Catalog::for_you`] met la copie à jour.
    /// `None` : aucun compte, rien de gardé pour lui, ou une rangée vide.
    pub async fn cached_for_you(&self) -> Option<ForYou> {
        let key = account_key(FOR_YOU_TARGET, &self.account.user_id().await?);
        let mut for_you = self
            .kept(&key, tmdb::decode_for_you)
            .await
            .filter(|for_you| !for_you.page.items.is_empty())?;
        self.mark_known(&mut for_you.page.items).await;
        Some(for_you)
    }

    /// Recherche avec l'IA : Claude propose des titres pour une phrase libre
    /// (« un thriller nordique des années 2010 »), retrouvés sur TMDB par le
    /// Worker. Seule la phrase part chez Anthropic ; rien n'est gardé sur
    /// l'appareil. La phrase est coupée à [`MAX_ASK_QUERY`] unités UTF-16,
    /// comme le Worker les compte (un emoji en vaut deux).
    pub async fn ask(&self, query: String) -> Result<TitlePage, AskError> {
        let mut units = 0;
        let query: String = query
            .trim()
            .chars()
            .take_while(|c| {
                units += c.len_utf16();
                units <= MAX_ASK_QUERY
            })
            .collect();
        if query.is_empty() {
            return Err(AskError::EmptyQuery);
        }
        let body = serde_json::json!({ "query": query });
        let bytes = self
            .account
            .send_bytes(reqwest::Method::POST, "/v1/discover/ask", Some(&body))
            .await?;
        let mut page =
            tmdb::decode_page(&bytes, None, 1, Origin::Any).ok_or(AskError::Unexpected)?;
        if !page.items.is_empty() {
            mark(self.library().await.as_ref(), &mut page.items);
        }
        Ok(page)
    }

    /// Liens qui ouvrent un titre présent sur Plex. `None` si le titre n'y
    /// est pas, si le serveur ne connaît pas encore le lien, en cas d'échec,
    /// ou pour un compte libre (sans appel) : la fiche se passe alors du bouton.
    pub async fn plex_link(&self, media_type: MediaType, id: u64) -> Option<PlexLink> {
        #[derive(serde::Deserialize)]
        struct Wire {
            url: String,
            #[serde(default)]
            app_url: Option<String>,
        }
        if !(1..=MAX_ID).contains(&id) {
            return None;
        }
        self.plex_owner().await?;
        let target = format!("/v1/library/link?media_type={}&id={id}", media_type.wire());
        let bytes = self.account.get_bytes(&target).await.ok()?;
        let wire: Wire = serde_json::from_slice(&bytes).ok()?;
        let web = url::Url::parse(&wire.url).ok()?;
        if web.scheme() != "https" {
            return None;
        }
        // Lien de l'app : seulement le schéma `plex:`, sinon on s'en passe.
        let app = wire
            .app_url
            .filter(|app| url::Url::parse(app).is_ok_and(|parsed| parsed.scheme() == "plex"));
        Some(PlexLink { web: wire.url, app })
    }

    /// Derniers titres ajoutés à Plex, du plus récent au plus ancien. Une
    /// seule page ; vide tant que la bibliothèque n'a pas été lue, et toujours
    /// vide (sans appel) pour un compte libre.
    pub async fn recently_added(&self) -> Result<TitlePage, CatalogError> {
        let Some(owner) = self.plex_owner().await else {
            return Ok(empty_page(1, 0));
        };
        self.single_page(
            RECENT_TARGET,
            &account_key(RECENT_TARGET, &owner),
            Origin::Any,
        )
        .await
    }

    /// Fiche complète : casting, vidéos, titres proches, saga et, pour un
    /// compte libre, « Où regarder ».
    pub async fn detail(
        &self,
        media_type: MediaType,
        id: u64,
    ) -> Result<TitleDetail, CatalogError> {
        if !(1..=MAX_ID).contains(&id) {
            return Err(CatalogError::NotFound);
        }
        let target = target(&format!("{}/{id}", media_type.wire()), &[]);
        let (decoded, stale) = self
            .fetch(target, true, |body| tmdb::decode_detail(body, media_type))
            .await?;
        let mut detail = decoded.detail;
        detail.stale = stale;
        if let Some(collection_id) = decoded.collection_id {
            detail.collection = self.collection(collection_id, detail.summary.id).await;
        }
        if self.plex_owner().await.is_some() {
            // Un compte associé regarde sur Plex.
            detail.watch = None;
        }
        let library = self.library().await;
        mark(&library, std::slice::from_mut(&mut detail.summary));
        mark(&library, &mut detail.similar);
        mark(&library, &mut detail.collection);
        // Ce qui est déjà sur Plex d'abord, sans changer l'ordre du reste.
        detail.similar.sort_by_key(|title| !title.on_plex);
        Ok(detail)
    }

    /// Épisodes d'une saison d'une série (`0` : épisodes spéciaux).
    pub async fn season(
        &self,
        tv_id: u64,
        season_number: u32,
    ) -> Result<SeasonDetail, CatalogError> {
        if !(1..=MAX_ID).contains(&tv_id) || season_number > MAX_SEASON {
            return Err(CatalogError::NotFound);
        }
        let target = target(&format!("tv/{tv_id}/season/{season_number}"), &[]);
        let (mut season, stale) = self
            .fetch(target, true, |body| {
                tmdb::decode_season(body, season_number)
            })
            .await?;
        season.stale = stale;
        Ok(season)
    }
}

impl Catalog {
    /// Cache ouvert au premier besoin, `None` s'il est inutilisable.
    async fn cache(&self) -> Option<&Cache> {
        self.cache
            .get_or_init(|| async {
                self.cache_path
                    .as_deref()
                    .and_then(|path| Cache::open(path, unix_now()))
            })
            .await
            .as_ref()
    }

    /// Identifiant du compte connecté s'il est en mode Plex. `None` : compte
    /// libre ou aucun compte, et alors rien de Plex (ni badge, ni « Arrivé
    /// récemment », ni lien).
    async fn plex_owner(&self) -> Option<String> {
        let profile = self.account.current_user().await?;
        profile.plex_mode.then_some(profile.id)
    }

    /// Titres présents sur Plex, pour un compte en mode Plex (sinon, sans
    /// appel, un ensemble vide). Jamais d'échec : sans réponse lisible, un
    /// ensemble vide (aucun badge), relu un peu plus tard. La copie gardée
    /// sur l'appareil est propre au compte.
    async fn library(&self) -> Arc<HashSet<(MediaType, u64)>> {
        let Some(owner) = self.plex_owner().await else {
            return Arc::default();
        };
        let mut slot = self.library.lock().await;
        let now = unix_now();
        if let Some(library) = slot.as_ref()
            && library.owner == owner
            && library.expires_at > now
        {
            return library.present.clone();
        }
        let key = account_key(LIBRARY_TARGET, &owner);
        let read = self
            .fetch_keyed(LIBRARY_TARGET, Some(&key), tmdb::decode_library)
            .await;
        let (present, ttl) = match read {
            Ok((present, _)) => (present, LIBRARY_TTL),
            Err(_) => (HashSet::new(), LIBRARY_RETRY),
        };
        let present = Arc::new(present);
        *slot = Some(Library {
            owner,
            present: present.clone(),
            expires_at: now.saturating_add(ttl),
        });
        present
    }

    /// Valeur gardée sur l'appareil pour `target`, quel que soit son âge, sans
    /// appel réseau.
    async fn kept<T>(&self, target: &str, decode: impl Fn(&[u8]) -> Option<T>) -> Option<T> {
        let entry = self.cache().await?.get(target)?;
        decode(&entry.body)
    }

    /// Page gardée sur l'appareil, avec les badges « Sur Plex » d'après la
    /// bibliothèque déjà connue (en mémoire, sinon gardée elle aussi), sans
    /// appel réseau. Une page sans titre vaut `None`.
    async fn kept_page(
        &self,
        target: &str,
        context: Option<MediaType>,
        origin: Origin,
    ) -> Option<TitlePage> {
        let mut page = self
            .kept(target, |body| tmdb::decode_page(body, context, 1, origin))
            .await
            .filter(|page| !page.items.is_empty())?;
        self.mark_known(&mut page.items).await;
        Some(page)
    }

    /// Badges « Sur Plex » d'après la bibliothèque déjà connue du compte
    /// connecté (en mémoire, sinon gardée sur l'appareil), sans appel réseau ;
    /// aucun pour un compte libre.
    async fn mark_known(&self, items: &mut [TitleSummary]) {
        let Some(owner) = self.plex_owner().await else {
            return;
        };
        // Sans attendre le verrou : une lecture de la bibliothèque en cours le
        // tient le temps de son appel réseau.
        let known = self.library.try_lock().ok().and_then(|slot| {
            slot.as_ref()
                .filter(|library| library.owner == owner)
                .map(|library| library.present.clone())
        });
        let library = match known {
            Some(present) => Some(present),
            None => self
                .kept(&account_key(LIBRARY_TARGET, &owner), tmdb::decode_library)
                .await
                .map(Arc::new),
        };
        if let Some(library) = library {
            mark(&library, items);
        }
    }

    /// Liste d'une seule page servie par le Worker hors du relais TMDB
    /// (« Arrivé récemment »), au format d'une page TMDB, gardée sous `key`.
    async fn single_page(
        &self,
        target: &str,
        key: &str,
        origin: Origin,
    ) -> Result<TitlePage, CatalogError> {
        let (mut titles, stale) = self
            .fetch_keyed(target, Some(key), |body| {
                tmdb::decode_page(body, None, 1, origin)
            })
            .await?;
        titles.stale = stale;
        if !titles.items.is_empty() {
            mark(self.library().await.as_ref(), &mut titles.items);
        }
        Ok(titles)
    }

    /// Autres films de la saga `collection_id`. Jamais d'échec : une saga
    /// illisible ou injoignable ne retire rien à la fiche.
    async fn collection(&self, collection_id: u64, own_id: u64) -> Vec<TitleSummary> {
        if collection_id > MAX_ID {
            return Vec::new();
        }
        let target = target(&format!("collection/{collection_id}"), &[]);
        match self.fetch(target, true, tmdb::decode_collection).await {
            Ok((films, _)) => films.into_iter().filter(|film| film.id != own_id).collect(),
            Err(_) => Vec::new(),
        }
    }

    /// Page de titres : `page` est ramenée à 1 au moins ; au-delà de la
    /// dernière page du Worker, page vide sans appel réseau.
    ///
    /// Une page que le tri par langue d'origine vide entièrement est sautée
    /// (jusqu'à [`MAX_SKIPPED_PAGES`] fois) : la page rendue porte alors son
    /// vrai numéro, et les interfaces enchaînent depuis celui-ci. Sans cela,
    /// le défilement infini s'arrêterait sur une page vide.
    async fn titles(
        &self,
        path: &str,
        context: Option<MediaType>,
        params: &[(&str, &str)],
        page: u32,
        cacheable: bool,
        origin: Origin,
    ) -> Result<TitlePage, CatalogError> {
        let mut page = page.max(1);
        let mut skipped = 0;
        loop {
            if page > MAX_PAGE {
                return Ok(empty_page(page, MAX_PAGE));
            }
            let page_text = page.to_string();
            let mut query = vec![("page", page_text.as_str())];
            query.extend_from_slice(params);
            let (mut titles, stale) = self
                .fetch(target(path, &query), cacheable, |body| {
                    tmdb::decode_page(body, context, page, origin)
                })
                .await?;
            titles.stale = stale;
            let last = titles.page >= titles.total_pages;
            if !titles.items.is_empty() || last || skipped >= MAX_SKIPPED_PAGES {
                if !titles.items.is_empty() {
                    mark(self.library().await.as_ref(), &mut titles.items);
                }
                return Ok(titles);
            }
            skipped += 1;
            page = titles.page.saturating_add(1);
        }
    }

    /// Lit `target` et le décode. Rend aussi `true` si la valeur vient du cache
    /// faute de réseau.
    ///
    /// - Entrée de moins de 5 minutes : servie sans réseau.
    /// - Sinon réseau ; réponse décodée avec succès : mise en cache (corps
    ///   brut) ; réponse illisible : [`CatalogError::Unexpected`], jamais
    ///   mise en cache.
    /// - Réseau, service ou serveur en échec : l'entrée en cache, si elle
    ///   existe et se lit encore, est servie comme périmée.
    async fn fetch<T>(
        &self,
        target: String,
        cacheable: bool,
        decode: impl Fn(&[u8]) -> Option<T>,
    ) -> Result<(T, bool), CatalogError> {
        let key = cacheable.then_some(target.as_str());
        self.fetch_keyed(&target, key, decode).await
    }

    /// Comme [`Catalog::fetch`], la réponse étant gardée sous `key` (`None` :
    /// jamais gardée) : une clé propre au compte pour ce qui en dépend.
    async fn fetch_keyed<T>(
        &self,
        target: &str,
        key: Option<&str>,
        decode: impl Fn(&[u8]) -> Option<T>,
    ) -> Result<(T, bool), CatalogError> {
        let cache = match key {
            Some(key) => self.cache().await.map(|cache| (cache, key)),
            None => None,
        };
        let cached = cache.and_then(|(cache, key)| cache.get(key));
        if let Some(entry) = &cached
            && entry.is_fresh(unix_now())
            && let Some(value) = decode(&entry.body)
        {
            return Ok((value, false));
        }
        match self.account.get_bytes(target).await {
            Ok(body) => {
                let value = decode(&body).ok_or(CatalogError::Unexpected)?;
                if let Some((cache, key)) = cache {
                    cache.put(key, &body, unix_now());
                }
                Ok((value, false))
            }
            Err(failure @ (ApiFailure::Network | ApiFailure::Unavailable | ApiFailure::Server)) => {
                cached
                    .and_then(|entry| decode(&entry.body))
                    .map(|value| (value, true))
                    .ok_or_else(|| CatalogError::from(failure))
            }
            Err(failure) => Err(failure.into()),
        }
    }
}

/// Genre de série correspondant à un genre de film, `None` s'il n'y en a pas.
///
/// TMDB a deux listes de genres : celle des films (`genre/movie/list`) et
/// celle des séries (`genre/tv/list`), dont les identifiants sont stables. Les
/// interfaces ne connaissent que les genres de films ; cette table est la
/// seule correspondance, voulue par le cœur (règle métier) :
///
/// - Action (28) et Aventure (12) → Action et aventure (10759) ;
/// - Fantastique (14) et Science-fiction (878) → Science-fiction et
///   fantastique (10765) ;
/// - Guerre (10752) → Guerre et politique (10768) ;
/// - Animation (16), Comédie (35), Crime (80), Documentaire (99), Drame (18),
///   Familial (10751), Mystère (9648) et Western (37) existent à l'identique ;
/// - Horreur (27), Musique (10402), Romance (10749), Thriller (53), Histoire
///   (36) et Téléfilm (10770) n'ont aucun équivalent série, comme tout
///   identifiant qui n'est pas un genre de film.
fn tv_genre(movie_genre_id: u32) -> Option<u32> {
    match movie_genre_id {
        28 | 12 => Some(10759),
        14 | 878 => Some(10765),
        10752 => Some(10768),
        16 | 35 | 80 | 99 | 18 | 10751 | 9648 | 37 => Some(movie_genre_id),
        _ => None,
    }
}

/// Clé de cache d'une réponse propre au compte : un autre compte connecté
/// ensuite sur l'appareil ne lit jamais celle du précédent. Jamais envoyée au
/// Worker.
fn account_key(target: &str, user_id: &str) -> String {
    format!("{target}#{user_id}")
}

/// Marque les titres présents sur Plex.
fn mark(library: &HashSet<(MediaType, u64)>, titles: &mut [TitleSummary]) {
    for title in titles {
        title.on_plex = library.contains(&(title.media_type, title.id));
    }
}

/// Page sans titre.
fn empty_page(page: u32, total_pages: u32) -> TitlePage {
    TitlePage {
        items: Vec::new(),
        page,
        total_pages,
        stale: false,
    }
}

/// Chemin et requête envoyés au Worker, aussi clé du cache : les paramètres
/// sont triés et encodés, la clé d'API TMDB n'en fait jamais partie (c'est le
/// Worker qui l'ajoute).
fn target(path: &str, params: &[(&str, &str)]) -> String {
    let mut target = format!("/v1/tmdb/{path}");
    if !params.is_empty() {
        let mut sorted = params.to_vec();
        sorted.sort_unstable();
        let query = url::form_urlencoded::Serializer::new(String::new())
            .extend_pairs(sorted)
            .finish();
        target.push('?');
        target.push_str(&query);
    }
    target
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn targets_sort_and_encode_their_parameters() {
        assert_eq!(target("genre/tv/list", &[]), "/v1/tmdb/genre/tv/list");
        assert_eq!(
            target(
                "discover/movie",
                &[
                    ("with_genres", "28"),
                    ("sort_by", "popularity.desc"),
                    ("page", "2")
                ]
            ),
            "/v1/tmdb/discover/movie?page=2&sort_by=popularity.desc&with_genres=28"
        );
        assert_eq!(
            target("search/multi", &[("query", "l'été & co/é"), ("page", "1")]),
            "/v1/tmdb/search/multi?page=1&query=l%27%C3%A9t%C3%A9+%26+co%2F%C3%A9"
        );
    }

    #[test]
    fn shelves_map_to_the_relayed_lists() {
        assert_eq!(Shelf::TrendingWeek.route(), ("trending/all/week", None));
        assert_eq!(
            Shelf::NowPlayingMovies.route(),
            ("movie/now_playing", Some(MediaType::Movie))
        );
        assert_eq!(
            Shelf::OnTheAirSeries.route(),
            ("tv/on_the_air", Some(MediaType::Tv))
        );
    }

    #[test]
    fn every_movie_genre_maps_to_its_series_genre_or_to_none() {
        let table = [
            (28, Some(10759)),
            (12, Some(10759)),
            (14, Some(10765)),
            (878, Some(10765)),
            (10752, Some(10768)),
            (16, Some(16)),
            (35, Some(35)),
            (80, Some(80)),
            (99, Some(99)),
            (18, Some(18)),
            (10751, Some(10751)),
            (9648, Some(9648)),
            (37, Some(37)),
            (27, None),
            (10402, None),
            (10749, None),
            (53, None),
            (36, None),
            (10770, None),
            // Pas un genre de film : un genre de série, zéro, hors plage.
            (10759, None),
            (0, None),
            (u32::MAX, None),
        ];
        for (movie_genre, expected) in table {
            assert_eq!(tv_genre(movie_genre), expected, "{movie_genre}");
        }
    }

    #[test]
    fn catalog_errors_have_english_log_messages() {
        assert_eq!(CatalogError::Network.to_string(), "network unavailable");
        assert_eq!(CatalogError::NotFound.to_string(), "not found");
    }
}
