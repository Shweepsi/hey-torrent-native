//! Décodage tolérant des réponses TMDB relayées par le Worker.
//!
//! Chaque `decode_*` rend `None` quand le corps n'a pas la forme attendue : il
//! ne doit alors ni être servi ni être mis en cache. Dans un corps lisible,
//! une entrée illisible (champ essentiel manquant, type inattendu) est
//! ignorée, jamais fatale pour toute la liste ou la fiche.
//!
//! Les images sont des adresses construites ici sur la base publique des
//! images TMDB, à la taille adaptée à l'écran qui les montre.

use serde::Deserialize;
use serde::de::DeserializeOwned;
use serde_json::Value;

use crate::catalog::{
    CastMember, Episode, ForYou, Genre, MediaType, SeasonDetail, SeasonSummary, TitleDetail,
    TitlePage, TitleSummary, Video, VideoKind, WatchOptions, WatchProvider,
};

const IMAGE_BASE: &str = "https://image.tmdb.org/t/p/";
/// Acteurs gardés dans une fiche.
const MAX_CAST: usize = 20;

/// Langues d'origine (ISO 639-1) gardées dans Découvrir : les langues
/// d'Europe, anglais compris. Choix du propriétaire : un titre d'une autre
/// langue (Asie notamment) n'a presque jamais de version française sur ses
/// sources. TMDB n'a pas de popularité par pays : la langue d'origine est le
/// seul critère fiable.
const EUROPEAN_LANGUAGES: &[&str] = &[
    "bg", "bs", "ca", "cs", "cy", "da", "de", "el", "en", "es", "et", "eu", "fi", "fr", "ga", "gl",
    "hr", "hu", "is", "it", "lb", "lt", "lv", "mk", "mt", "nb", "nl", "nn", "no", "pl", "pt", "ro",
    "ru", "sk", "sl", "sq", "sr", "sv", "uk",
];
/// Exception voulue par le propriétaire : l'animation japonaise (animés),
/// presque toujours disponible en français.
const JAPANESE: &str = "ja";
/// Genre Animation, identique pour les films et les séries TMDB.
const ANIMATION_GENRE: u32 = 16;

/// Titres gardés dans une liste.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Origin {
    /// Tous (recherche).
    Any,
    /// Langue d'origine européenne, ou animation japonaise (Découvrir,
    /// genres, similaires). Un titre sans langue d'origine lisible est
    /// gardé : le cœur reste tolérant.
    European,
}

impl Origin {
    fn keeps(self, language: Option<&str>, genre_ids: Option<&[u32]>) -> bool {
        let code = match (
            self,
            language.map(str::trim).filter(|code| !code.is_empty()),
        ) {
            (Origin::Any, _) | (Origin::European, None) => return true,
            (Origin::European, Some(code)) => code,
        };
        let european = EUROPEAN_LANGUAGES
            .iter()
            .any(|known| known.eq_ignore_ascii_case(code));
        let anime = code.eq_ignore_ascii_case(JAPANESE)
            && genre_ids.is_some_and(|ids| ids.contains(&ANIMATION_GENRE));
        european || anime
    }
}

/// Tailles d'affiche et de fond selon l'écran.
#[derive(Clone, Copy)]
struct Sizes {
    poster: &'static str,
    backdrop: &'static str,
}

/// Titres gardés au plus dans la section « Titres similaires » d'une fiche.
const MAX_RELATED: usize = 20;
/// En dessous, les recommandations de TMDB sont complétées par ses
/// « similaires » (rapprochés par genres et mots-clés, moins pertinents).
const MIN_RECOMMENDED: usize = 10;
/// Votes en dessous desquels un titre est trop confidentiel pour être proposé.
const MIN_RELATED_VOTES: u32 = 50;

/// Listes, grilles, similaires.
const LIST: Sizes = Sizes {
    poster: "w342",
    backdrop: "w780",
};
/// Fiche plein écran.
const DETAIL: Sizes = Sizes {
    poster: "w500",
    backdrop: "w1280",
};
const PROFILE_SIZE: &str = "w185";
const STILL_SIZE: &str = "w300";

/// Adresse d'une image, ou `None` si le chemin est absent ou suspect (TMDB ne
/// donne que `/nom.jpg`).
pub(crate) fn image_url(path: Option<&str>, size: &str) -> Option<String> {
    let path = path?.trim();
    let plain = path.len() > 1
        && path.starts_with('/')
        && !path.contains("..")
        && path
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '/' | '.' | '_' | '-'));
    plain.then(|| format!("{IMAGE_BASE}{size}{path}"))
}

/// Affiche d'une liste (watchlist) à partir du chemin TMDB gardé par le Worker.
pub(crate) fn list_poster_url(path: Option<&str>) -> Option<String> {
    image_url(path, LIST.poster)
}

/// Texte sans blancs de bord, `None` s'il est absent ou vide.
fn text(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_owned)
}

/// Date `AAAA-MM-JJ` ; TMDB envoie `""` pour une date inconnue.
fn date(raw: Option<&str>) -> Option<String> {
    let raw = raw?.trim();
    let shaped = raw.len() == 10
        && raw.bytes().enumerate().all(|(i, b)| match i {
            4 | 7 => b == b'-',
            _ => b.is_ascii_digit(),
        });
    shaped.then(|| raw.to_owned())
}

fn year(date: &str) -> Option<u32> {
    date.get(..4)?.parse().ok()
}

/// Entier positif (durées : TMDB met `0` pour « inconnu »).
fn positive(value: Option<&Value>) -> Option<u32> {
    unsigned(value).filter(|n| *n > 0)
}

fn unsigned(value: Option<&Value>) -> Option<u32> {
    value?.as_u64().and_then(|n| u32::try_from(n).ok())
}

/// Éléments d'un tableau JSON qui se lisent comme `T` ; les autres sont
/// ignorés.
fn lenient<T: DeserializeOwned>(items: &[Value]) -> Vec<T> {
    items
        .iter()
        .filter_map(|item| T::deserialize(item).ok())
        .collect()
}

/// Tableau JSON à `pointer` (RFC 6901), vide s'il est absent ou d'un autre type.
fn array<'a>(root: &'a Value, pointer: &str) -> &'a [Value] {
    root.pointer(pointer)
        .and_then(Value::as_array)
        .map_or(&[], Vec::as_slice)
}

/// Titre tel que TMDB l'envoie dans une liste ou en tête d'une fiche. Seuls
/// `id` et un titre sont indispensables ; un type inattendu rend l'entrée
/// illisible.
#[derive(Deserialize)]
struct WireTitle {
    id: u64,
    media_type: Option<String>,
    /// Films.
    title: Option<String>,
    /// Séries.
    name: Option<String>,
    release_date: Option<String>,
    first_air_date: Option<String>,
    overview: Option<String>,
    poster_path: Option<String>,
    backdrop_path: Option<String>,
    vote_average: Option<f64>,
    vote_count: Option<u32>,
    genre_ids: Option<Vec<u32>>,
    original_language: Option<String>,
}

impl WireTitle {
    /// `context` : type connu par la requête (liste de films, de séries,
    /// similaires…) ; sans lui, le titre doit porter `media_type` `movie` ou
    /// `tv` (tendances, recherche : les personnes sont écartées).
    fn into_summary(self, context: Option<MediaType>, sizes: Sizes) -> Option<TitleSummary> {
        let media_type = context.or(match self.media_type.as_deref() {
            Some("movie") => Some(MediaType::Movie),
            Some("tv") => Some(MediaType::Tv),
            _ => None,
        })?;
        let (name, other_name, release, other_release) = match media_type {
            MediaType::Movie => (
                self.title,
                self.name,
                self.release_date,
                self.first_air_date,
            ),
            MediaType::Tv => (
                self.name,
                self.title,
                self.first_air_date,
                self.release_date,
            ),
        };
        let title = text(name.as_deref()).or_else(|| text(other_name.as_deref()))?;
        let release_date = date(release.as_deref()).or_else(|| date(other_release.as_deref()));
        Some(TitleSummary {
            id: self.id,
            media_type,
            title,
            year: release_date.as_deref().and_then(year),
            release_date,
            overview: text(self.overview.as_deref()).unwrap_or_default(),
            poster_url: image_url(self.poster_path.as_deref(), sizes.poster),
            backdrop_url: image_url(self.backdrop_path.as_deref(), sizes.backdrop),
            rating: self.vote_average.unwrap_or(0.0),
            vote_count: self.vote_count.unwrap_or(0),
            genre_ids: self.genre_ids.unwrap_or_default(),
            on_plex: false,
        })
    }
}

/// Titres lisibles d'un tableau `results`, ceux que `origin` garde.
fn titles(
    items: &[Value],
    context: Option<MediaType>,
    sizes: Sizes,
    origin: Origin,
) -> Vec<TitleSummary> {
    lenient::<WireTitle>(items)
        .into_iter()
        .filter(|wire| origin.keeps(wire.original_language.as_deref(), wire.genre_ids.as_deref()))
        .filter_map(|wire| wire.into_summary(context, sizes))
        .collect()
}

/// Page de liste ou de recherche (`results`, `page`, `total_pages`).
/// `requested` complète une réponse sans numéro de page.
pub(crate) fn decode_page(
    body: &[u8],
    context: Option<MediaType>,
    requested: u32,
    origin: Origin,
) -> Option<TitlePage> {
    #[derive(Deserialize)]
    struct Envelope {
        page: Option<u32>,
        total_pages: Option<u32>,
        results: Vec<Value>,
    }
    let envelope: Envelope = serde_json::from_slice(body).ok()?;
    let page = envelope.page.filter(|p| *p > 0).unwrap_or(requested);
    Some(TitlePage {
        items: titles(&envelope.results, context, LIST, origin),
        page,
        total_pages: envelope.total_pages.unwrap_or(page),
        stale: false,
    })
}

/// « Pour toi » : une page de titres européens, et qui les a choisis
/// (`source` vaut `assistant` pour Claude ; absent ou autre : TMDB).
pub(crate) fn decode_for_you(body: &[u8]) -> Option<ForYou> {
    #[derive(Deserialize)]
    struct Envelope {
        source: Option<String>,
    }
    let envelope: Envelope = serde_json::from_slice(body).ok()?;
    Some(ForYou {
        page: decode_page(body, None, 1, Origin::European)?,
        by_assistant: envelope.source.as_deref() == Some("assistant"),
    })
}

#[derive(Deserialize)]
struct WireGenre {
    id: u32,
    name: Option<String>,
}

fn genres(items: &[Value]) -> Vec<Genre> {
    lenient::<WireGenre>(items)
        .into_iter()
        .filter_map(|genre| {
            Some(Genre {
                id: genre.id,
                name: text(genre.name.as_deref())?,
            })
        })
        .collect()
}

/// Liste des genres (`{"genres": [...]}`).
pub(crate) fn decode_genres(body: &[u8]) -> Option<Vec<Genre>> {
    let root: Value = serde_json::from_slice(body).ok()?;
    let items = root.get("genres")?.as_array()?;
    Some(genres(items))
}

#[derive(Deserialize)]
struct WireCast {
    id: u64,
    name: Option<String>,
    character: Option<String>,
    profile_path: Option<String>,
    order: Option<u32>,
}

/// Personne de l'équipe (`crew`) ou créateur d'une série (`created_by`).
#[derive(Deserialize)]
struct WirePerson {
    name: Option<String>,
    job: Option<String>,
}

#[derive(Deserialize)]
struct WireVideo {
    key: Option<String>,
    name: Option<String>,
    site: Option<String>,
    #[serde(rename = "type")]
    kind: Option<String>,
}

#[derive(Deserialize)]
struct WireSeason {
    season_number: u32,
    name: Option<String>,
    episode_count: Option<u32>,
    air_date: Option<String>,
    poster_path: Option<String>,
}

fn cast(root: &Value) -> Vec<CastMember> {
    let mut members = lenient::<WireCast>(array(root, "/credits/cast"));
    // Ordre du générique ; sans rang, à la fin.
    members.sort_by_key(|member| member.order.unwrap_or(u32::MAX));
    members
        .into_iter()
        .filter_map(|member| {
            Some(CastMember {
                id: member.id,
                name: text(member.name.as_deref())?,
                character: text(member.character.as_deref()),
                profile_url: image_url(member.profile_path.as_deref(), PROFILE_SIZE),
            })
        })
        .take(MAX_CAST)
        .collect()
}

/// Réalisateurs d'un film, créateurs d'une série (sans doublon).
fn directors(root: &Value, media_type: MediaType) -> Vec<String> {
    let names: Vec<String> = match media_type {
        MediaType::Movie => lenient::<WirePerson>(array(root, "/credits/crew"))
            .into_iter()
            .filter(|person| person.job.as_deref() == Some("Director"))
            .filter_map(|person| text(person.name.as_deref()))
            .collect(),
        MediaType::Tv => lenient::<WirePerson>(array(root, "/created_by"))
            .into_iter()
            .filter_map(|person| text(person.name.as_deref()))
            .collect(),
    };
    let mut unique: Vec<String> = Vec::with_capacity(names.len());
    for name in names {
        if !unique.contains(&name) {
            unique.push(name);
        }
    }
    unique
}

/// L'identifiant part tel quel dans une adresse YouTube : seuls les caractères
/// d'un identifiant YouTube passent.
fn is_youtube_key(key: &str) -> bool {
    !key.is_empty()
        && key.len() <= 32
        && key
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_'))
}

fn video_kind(raw: Option<&str>) -> VideoKind {
    match raw {
        Some("Trailer") => VideoKind::Trailer,
        Some("Teaser") => VideoKind::Teaser,
        Some("Clip") => VideoKind::Clip,
        Some("Featurette") => VideoKind::Featurette,
        _ => VideoKind::Other,
    }
}

/// Vidéos YouTube, bandes-annonces d'abord (l'ordre de TMDB sinon).
fn videos(root: &Value) -> Vec<Video> {
    let mut videos: Vec<Video> = lenient::<WireVideo>(array(root, "/videos/results"))
        .into_iter()
        .filter(|video| {
            video
                .site
                .as_deref()
                .is_some_and(|site| site.eq_ignore_ascii_case("youtube"))
        })
        .filter_map(|video| {
            let key = video.key?.trim().to_owned();
            is_youtube_key(&key).then(|| Video {
                youtube_key: key,
                name: text(video.name.as_deref()).unwrap_or_default(),
                kind: video_kind(video.kind.as_deref()),
            })
        })
        .collect();
    videos.sort_by_key(|video| video.kind != VideoKind::Trailer);
    videos
}

/// Saisons d'une série, sans la saison 0 de TMDB (épisodes spéciaux) : elle
/// ne se demande pas.
fn seasons(root: &Value) -> Vec<SeasonSummary> {
    lenient::<WireSeason>(array(root, "/seasons"))
        .into_iter()
        .filter(|season| season.season_number > 0)
        .map(|season| SeasonSummary {
            number: season.season_number,
            name: text(season.name.as_deref()).unwrap_or_default(),
            episode_count: season.episode_count.unwrap_or(0),
            air_date: date(season.air_date.as_deref()),
            poster_url: image_url(season.poster_path.as_deref(), LIST.poster),
        })
        .collect()
}

/// Titres proches d'une fiche : les recommandations de TMDB (ce que regardent
/// les gens qui ont aimé le titre), complétées par ses « similaires » quand
/// elles sont trop peu nombreuses. Sont écartés : la fiche elle-même, les
/// doublons, les titres sans affiche, trop confidentiels, ou d'une langue que
/// Découvrir ne garde pas.
fn related(root: &Value, media_type: MediaType, own_id: u64) -> Vec<TitleSummary> {
    let list = |pointer: &str| {
        titles(
            array(root, pointer),
            Some(media_type),
            LIST,
            Origin::European,
        )
        .into_iter()
        .filter(|title| {
            title.id != own_id
                && title.poster_url.is_some()
                && title.vote_count >= MIN_RELATED_VOTES
        })
    };
    let mut kept: Vec<TitleSummary> = Vec::new();
    for title in list("/recommendations/results") {
        if kept.iter().all(|known| known.id != title.id) {
            kept.push(title);
        }
    }
    if kept.len() < MIN_RECOMMENDED {
        for title in list("/similar/results") {
            if kept.iter().all(|known| known.id != title.id) {
                kept.push(title);
            }
        }
    }
    kept.truncate(MAX_RELATED);
    kept
}

/// Région des plateformes : l'app n'est publiée qu'en France.
const WATCH_REGION: &str = "FR";
const LOGO_SIZE: &str = "w154";
/// Plateformes gardées au plus par type d'offre.
const MAX_PROVIDERS: usize = 20;

#[derive(Deserialize)]
struct WireProvider {
    provider_id: u32,
    provider_name: Option<String>,
    logo_path: Option<String>,
    /// Rang d'affichage de TMDB ; un type inattendu vaut « inconnu ».
    #[serde(default)]
    display_priority: Value,
}

/// Plateformes en France des offres `categories` de `watch/providers`, par
/// rang de TMDB (l'ordre des offres départage), sans doublon : une plateforme
/// qui loue et vend n'apparaît qu'une fois.
fn providers(root: &Value, categories: &[&str]) -> Vec<WatchProvider> {
    let mut ranked: Vec<(i64, WatchProvider)> = Vec::new();
    for category in categories {
        // La barre du nom de clé `watch/providers` s'écrit `~1` dans un pointeur.
        let pointer = format!("/watch~1providers/results/{WATCH_REGION}/{category}");
        for wire in lenient::<WireProvider>(array(root, &pointer)) {
            let Some(name) = text(wire.provider_name.as_deref()) else {
                continue;
            };
            let rank = wire.display_priority.as_i64().unwrap_or(i64::MAX);
            ranked.push((
                rank,
                WatchProvider {
                    id: wire.provider_id,
                    name,
                    logo_url: image_url(wire.logo_path.as_deref(), LOGO_SIZE),
                },
            ));
        }
    }
    // Tri stable : à rang égal, l'ordre des offres puis celui de TMDB.
    ranked.sort_by_key(|(rank, _)| *rank);
    let mut seen = std::collections::HashSet::new();
    ranked
        .into_iter()
        .map(|(_, provider)| provider)
        .filter(|provider| seen.insert(provider.id))
        .take(MAX_PROVIDERS)
        .collect()
}

/// « Où regarder » en France. `None` si la fiche n'a pas de `watch/providers`
/// (gardée d'avant les plateformes) : on ne sait rien, plutôt que « aucune
/// offre ».
fn watch_options(root: &Value) -> Option<WatchOptions> {
    root.get("watch/providers")?;
    Some(WatchOptions {
        subscription: providers(root, &["flatrate"]),
        free: providers(root, &["free", "ads"]),
        rent_or_buy: providers(root, &["rent", "buy"]),
    })
}

/// Une fiche décodée et, pour un film d'une saga, l'identifiant TMDB de la
/// saga (`belongs_to_collection`), que le catalogue lit ensuite.
pub(crate) struct DecodedDetail {
    pub(crate) detail: TitleDetail,
    pub(crate) collection_id: Option<u64>,
}

/// Films d'une saga (`collection/{id}`), dans l'ordre de sortie ; ceux sans
/// date (annoncés) à la fin. Un film sans affiche est écarté.
pub(crate) fn decode_collection(body: &[u8]) -> Option<Vec<TitleSummary>> {
    let root: Value = serde_json::from_slice(body).ok()?;
    let parts = root.get("parts")?.as_array()?;
    let mut films: Vec<TitleSummary> = titles(parts, Some(MediaType::Movie), LIST, Origin::Any)
        .into_iter()
        .filter(|title| title.poster_url.is_some())
        .collect();
    films.sort_by(|a, b| match (&a.release_date, &b.release_date) {
        (Some(a), Some(b)) => a.cmp(b),
        (Some(_), None) => std::cmp::Ordering::Less,
        (None, Some(_)) => std::cmp::Ordering::Greater,
        (None, None) => std::cmp::Ordering::Equal,
    });
    Some(films)
}

/// Titres présents sur Plex (`GET /v1/library` : `{"movie": [id…], "tv":
/// [id…]}`). Un identifiant illisible est ignoré.
pub(crate) fn decode_library(body: &[u8]) -> Option<std::collections::HashSet<(MediaType, u64)>> {
    let root: Value = serde_json::from_slice(body).ok()?;
    root.as_object()?;
    let mut present = std::collections::HashSet::new();
    for media_type in [MediaType::Movie, MediaType::Tv] {
        let pointer = format!("/{}", media_type.wire());
        for id in array(&root, &pointer).iter().filter_map(Value::as_u64) {
            present.insert((media_type, id));
        }
    }
    Some(present)
}

/// Fiche d'un film ou d'une série, avec `append_to_response` (casting,
/// vidéos, plateformes, recommandations, similaires). Une fiche sans titre est
/// illisible ; une partie illisible (casting, vidéos…) est simplement vide.
pub(crate) fn decode_detail(body: &[u8], media_type: MediaType) -> Option<DecodedDetail> {
    let root: Value = serde_json::from_slice(body).ok()?;
    let wire = WireTitle::deserialize(&root).ok()?;
    let genre_list = genres(array(&root, "/genres"));
    let mut summary = wire.into_summary(Some(media_type), DETAIL)?;
    summary.genre_ids = genre_list.iter().map(|genre| genre.id).collect();

    let is_tv = media_type == MediaType::Tv;
    let runtime_minutes = match media_type {
        MediaType::Movie => positive(root.get("runtime")),
        // `episode_run_time` est souvent vide : repli sur le dernier épisode.
        MediaType::Tv => array(&root, "/episode_run_time")
            .iter()
            .find_map(|minutes| positive(Some(minutes)))
            .or_else(|| positive(root.pointer("/last_episode_to_air/runtime"))),
    };
    let similar = related(&root, media_type, summary.id);
    let collection_id = match media_type {
        MediaType::Movie => root
            .pointer("/belongs_to_collection/id")
            .and_then(Value::as_u64)
            .filter(|id| *id > 0),
        MediaType::Tv => None,
    };
    let detail = TitleDetail {
        summary,
        tagline: text(root.get("tagline").and_then(Value::as_str)),
        genres: genre_list,
        runtime_minutes,
        status: text(root.get("status").and_then(Value::as_str)),
        seasons_count: if is_tv {
            unsigned(root.get("number_of_seasons"))
        } else {
            None
        },
        episodes_count: if is_tv {
            unsigned(root.get("number_of_episodes"))
        } else {
            None
        },
        seasons: if is_tv { seasons(&root) } else { Vec::new() },
        cast: cast(&root),
        directors: directors(&root, media_type),
        videos: videos(&root),
        similar,
        collection: Vec::new(),
        watch: watch_options(&root),
        stale: false,
    };
    Some(DecodedDetail {
        detail,
        collection_id,
    })
}

#[derive(Deserialize)]
struct WireEpisode {
    episode_number: u32,
    name: Option<String>,
    overview: Option<String>,
    air_date: Option<String>,
    runtime: Option<u32>,
    still_path: Option<String>,
    vote_average: Option<f64>,
}

/// Saison d'une série et ses épisodes. `requested` complète une réponse sans
/// numéro de saison.
pub(crate) fn decode_season(body: &[u8], requested: u32) -> Option<SeasonDetail> {
    let root: Value = serde_json::from_slice(body).ok()?;
    let items = root.get("episodes")?.as_array()?;
    let episodes = lenient::<WireEpisode>(items)
        .into_iter()
        .map(|episode| Episode {
            number: episode.episode_number,
            name: text(episode.name.as_deref()).unwrap_or_default(),
            overview: text(episode.overview.as_deref()).unwrap_or_default(),
            air_date: date(episode.air_date.as_deref()),
            runtime_minutes: episode.runtime.filter(|minutes| *minutes > 0),
            still_url: image_url(episode.still_path.as_deref(), STILL_SIZE),
            rating: episode.vote_average.unwrap_or(0.0),
        })
        .collect();
    Some(SeasonDetail {
        number: unsigned(root.get("season_number")).unwrap_or(requested),
        name: text(root.get("name").and_then(Value::as_str)).unwrap_or_default(),
        overview: text(root.get("overview").and_then(Value::as_str)).unwrap_or_default(),
        episodes,
        stale: false,
    })
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    fn bytes(value: &Value) -> Vec<u8> {
        serde_json::to_vec(value).unwrap()
    }

    fn page_of(results: Value) -> Vec<u8> {
        bytes(&json!({ "page": 3, "total_pages": 9, "results": results }))
    }

    #[test]
    fn image_urls_use_the_size_of_their_screen() {
        assert_eq!(
            image_url(Some("/abc.jpg"), "w342").as_deref(),
            Some("https://image.tmdb.org/t/p/w342/abc.jpg")
        );
        assert_eq!(
            image_url(Some(" /a-b_c.png "), "w92").as_deref(),
            Some("https://image.tmdb.org/t/p/w92/a-b_c.png")
        );
    }

    #[test]
    fn suspect_image_paths_give_no_url() {
        for path in [
            None,
            Some(""),
            Some("/"),
            Some("abc.jpg"),
            Some("/a b.jpg"),
            Some("/a?x=1.jpg"),
            Some("/../secret.jpg"),
            Some("/é.jpg"),
        ] {
            assert_eq!(image_url(path, "w342"), None, "chemin accepté : {path:?}");
        }
    }

    #[test]
    fn dates_must_be_complete_iso_dates() {
        assert_eq!(date(Some("2026-10-14")).as_deref(), Some("2026-10-14"));
        for raw in [
            None,
            Some(""),
            Some("2026"),
            Some("2026-10"),
            Some("14/10/2026"),
            Some("2026-1-14"),
        ] {
            assert_eq!(date(raw), None, "date acceptée : {raw:?}");
        }
        assert_eq!(year("2026-10-14"), Some(2026));
    }

    #[test]
    fn list_entries_decode_with_the_context_media_type() {
        let body = page_of(json!([
            {
                "id": 11, "title": "Un film", "release_date": "2025-03-02",
                "overview": "  Synopsis.  ", "poster_path": "/p.jpg", "backdrop_path": "/b.jpg",
                "vote_average": 7.5, "vote_count": 120, "genre_ids": [18, 53]
            },
            { "id": 12, "title": "Autre film", "vote_average": 6 }
        ]));
        let page = decode_page(&body, Some(MediaType::Movie), 1, Origin::Any).unwrap();
        assert_eq!((page.page, page.total_pages, page.stale), (3, 9, false));
        let first = page.items.first().unwrap();
        assert_eq!(first.id, 11);
        assert_eq!(first.media_type, MediaType::Movie);
        assert_eq!(first.title, "Un film");
        assert_eq!(first.year, Some(2025));
        assert_eq!(first.release_date.as_deref(), Some("2025-03-02"));
        assert_eq!(first.overview, "Synopsis.");
        assert_eq!(
            first.poster_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w342/p.jpg")
        );
        assert_eq!(
            first.backdrop_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w780/b.jpg")
        );
        assert_eq!((first.rating, first.vote_count), (7.5, 120));
        assert_eq!(first.genre_ids, vec![18, 53]);
        // Champs absents : valeurs neutres, jamais d'échec.
        let second = page.items.get(1).unwrap();
        assert_eq!(second.rating, 6.0);
        assert_eq!(second.overview, "");
        assert_eq!((second.year, second.poster_url.clone()), (None, None));
        assert!(second.genre_ids.is_empty());
    }

    #[test]
    fn series_use_name_and_first_air_date() {
        let body = page_of(json!([
            { "id": 5, "name": "Une série", "first_air_date": "2024-09-01", "title": "ignoré" }
        ]));
        let page = decode_page(&body, Some(MediaType::Tv), 1, Origin::Any).unwrap();
        let item = page.items.first().unwrap();
        assert_eq!(item.media_type, MediaType::Tv);
        assert_eq!(item.title, "Une série");
        assert_eq!(item.year, Some(2024));
    }

    #[test]
    fn a_title_falls_back_to_the_other_name_field() {
        let body = page_of(json!([
            { "id": 5, "name": "Seulement name", "release_date": "2020-01-01" }
        ]));
        let page = decode_page(&body, Some(MediaType::Movie), 1, Origin::Any).unwrap();
        let item = page.items.first().unwrap();
        assert_eq!(item.title, "Seulement name");
        assert_eq!(item.release_date.as_deref(), Some("2020-01-01"));
    }

    #[test]
    fn unreadable_entries_are_skipped_not_fatal() {
        let body = page_of(json!([
            { "id": 1, "title": "Bon" },
            { "title": "Sans id" },
            { "id": "1", "title": "Id texte" },
            { "id": 2 },
            { "id": 3, "title": "   " },
            { "id": 4, "title": "Note texte", "vote_average": "bonne" },
            { "id": 6, "title": "Genres faux", "genre_ids": ["a"] },
            { "id": 7, "title": null },
            [1, 2],
            "texte",
            null,
            { "id": 8, "title": "Autre bon" }
        ]));
        let page = decode_page(&body, Some(MediaType::Movie), 1, Origin::Any).unwrap();
        let ids: Vec<u64> = page.items.iter().map(|item| item.id).collect();
        assert_eq!(ids, vec![1, 8]);
    }

    #[test]
    fn mixed_lists_keep_only_movies_and_series() {
        let body = page_of(json!([
            { "id": 1, "title": "Film", "media_type": "movie" },
            { "id": 2, "name": "Série", "media_type": "tv" },
            { "id": 3, "name": "Personne", "media_type": "person" },
            { "id": 4, "title": "Sans type" },
            { "id": 5, "title": "Type inconnu", "media_type": "collection" }
        ]));
        let page = decode_page(&body, None, 1, Origin::Any).unwrap();
        let kinds: Vec<(u64, MediaType)> = page
            .items
            .iter()
            .map(|item| (item.id, item.media_type))
            .collect();
        assert_eq!(kinds, vec![(1, MediaType::Movie), (2, MediaType::Tv)]);
    }

    #[test]
    fn page_numbers_default_to_the_requested_page() {
        let body = bytes(&json!({ "results": [] }));
        let page = decode_page(&body, Some(MediaType::Movie), 4, Origin::Any).unwrap();
        assert_eq!((page.page, page.total_pages), (4, 4));
        assert!(page.items.is_empty());
    }

    #[test]
    fn an_unreadable_body_is_not_a_page() {
        for body in [
            &b""[..],
            b"<html>",
            b"[]",
            b"{}",
            b"{\"results\": null}",
            b"{\"results\": {}}",
            b"{\"page\": \"1\", \"results\": []}",
        ] {
            assert!(
                decode_page(body, None, 1, Origin::Any).is_none(),
                "corps accepté : {}",
                String::from_utf8_lossy(body)
            );
        }
    }

    #[test]
    fn genres_skip_unreadable_entries() {
        let body = bytes(&json!({ "genres": [
            { "id": 28, "name": "Action" },
            { "id": 12 },
            { "id": 14, "name": " " },
            { "name": "Sans id" },
            { "id": "x", "name": "Id texte" },
            { "id": 35, "name": "Comédie" }
        ]}));
        let genres = decode_genres(&body).unwrap();
        let names: Vec<&str> = genres.iter().map(|genre| genre.name.as_str()).collect();
        assert_eq!(names, vec!["Action", "Comédie"]);
        assert!(decode_genres(b"{}").is_none());
        assert!(decode_genres(b"{\"genres\": 1}").is_none());
    }

    fn movie_root() -> Value {
        json!({
            "id": 77, "title": "Le Film", "tagline": "  Une accroche.  ",
            "overview": "Résumé.", "release_date": "2026-01-02",
            "poster_path": "/p.jpg", "backdrop_path": "/b.jpg",
            "vote_average": 8.2, "vote_count": 10, "runtime": 0, "status": "Released",
            "genres": [{ "id": 18, "name": "Drame" }, { "id": 53, "name": "Thriller" }]
        })
    }

    #[test]
    fn detail_uses_the_big_image_sizes_and_genres() {
        let detail = decode_detail(&bytes(&movie_root()), MediaType::Movie)
            .unwrap()
            .detail;
        assert_eq!(
            detail.summary.poster_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w500/p.jpg")
        );
        assert_eq!(
            detail.summary.backdrop_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w1280/b.jpg")
        );
        assert_eq!(detail.summary.genre_ids, vec![18, 53]);
        assert_eq!(detail.genres.len(), 2);
        assert_eq!(detail.tagline.as_deref(), Some("Une accroche."));
        assert_eq!(detail.status.as_deref(), Some("Released"));
        // `0` minute : durée inconnue.
        assert_eq!(detail.runtime_minutes, None);
        assert_eq!((detail.seasons_count, detail.episodes_count), (None, None));
        assert!(detail.seasons.is_empty() && detail.cast.is_empty());
        assert!(detail.videos.is_empty() && detail.similar.is_empty());
        assert!(!detail.stale);
    }

    #[test]
    fn a_detail_without_title_or_id_is_unreadable() {
        let mut root = movie_root();
        root["title"] = json!("   ");
        assert!(decode_detail(&bytes(&root), MediaType::Movie).is_none());
        let mut root = movie_root();
        root.as_object_mut().unwrap().remove("id");
        assert!(decode_detail(&bytes(&root), MediaType::Movie).is_none());
        assert!(decode_detail(b"[]", MediaType::Movie).is_none());
        assert!(decode_detail(b"nope", MediaType::Movie).is_none());
    }

    #[test]
    fn unreadable_parts_of_a_detail_are_empty_not_fatal() {
        let mut root = movie_root();
        root["credits"] = json!("cassé");
        root["videos"] = json!({ "results": 3 });
        root["similar"] = json!({ "results": "non" });
        root["runtime"] = json!("long");
        let detail = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail;
        assert!(detail.cast.is_empty() && detail.directors.is_empty());
        assert!(detail.videos.is_empty() && detail.similar.is_empty());
        assert_eq!(detail.runtime_minutes, None);
    }

    fn provider(id: u32, name: &str, rank: i64) -> Value {
        json!({ "provider_id": id, "provider_name": name, "logo_path": format!("/l{id}.jpg"), "display_priority": rank })
    }

    fn names(providers: &[WatchProvider]) -> Vec<&str> {
        providers.iter().map(|p| p.name.as_str()).collect()
    }

    #[test]
    fn watch_options_come_from_france_grouped_by_offer() {
        let mut root = movie_root();
        root["watch/providers"] = json!({ "results": {
            "US": { "flatrate": [provider(1, "Américaine", 0)] },
            "FR": {
                "link": "https://example.com/fr",
                "flatrate": [provider(8, "Abonnement B", 5), provider(9, "Abonnement A", 1)],
                "free": [provider(20, "Gratuite", 3)],
                "ads": [provider(21, "Avec pub", 2), provider(20, "Gratuite", 3)],
                "rent": [provider(30, "Loue et vend", 4), provider(31, "Loue", 9)],
                "buy": [provider(30, "Loue et vend", 4), provider(32, "Vend", 6)]
            }
        }});
        let watch = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail
            .watch
            .unwrap();
        assert_eq!(
            names(&watch.subscription),
            vec!["Abonnement A", "Abonnement B"]
        );
        assert_eq!(names(&watch.free), vec!["Avec pub", "Gratuite"]);
        assert_eq!(
            names(&watch.rent_or_buy),
            vec!["Loue et vend", "Vend", "Loue"]
        );
        assert_eq!(
            watch.subscription.first().unwrap().logo_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w154/l9.jpg")
        );
    }

    #[test]
    fn unreadable_providers_are_skipped_and_france_may_have_nothing() {
        let mut root = movie_root();
        root["watch/providers"] = json!({ "results": { "FR": { "flatrate": [
            { "provider_id": 8, "provider_name": "Sans logo" },
            { "provider_id": 9 },
            { "provider_name": "Sans id" },
            { "provider_id": 10, "provider_name": "  ", "display_priority": "haut" },
            "cassé"
        ]}}});
        let watch = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail
            .watch
            .unwrap();
        assert_eq!(names(&watch.subscription), vec!["Sans logo"]);
        assert_eq!(watch.subscription.first().unwrap().logo_url, None);
        assert!(watch.free.is_empty() && watch.rent_or_buy.is_empty());

        // Rien pour la France, ou une partie illisible : aucune offre connue.
        for providers in [json!({ "results": { "US": {} } }), json!([])] {
            root["watch/providers"] = providers;
            let watch = decode_detail(&bytes(&root), MediaType::Movie)
                .unwrap()
                .detail
                .watch
                .unwrap();
            assert!(watch.subscription.is_empty() && watch.free.is_empty());
            assert!(watch.rent_or_buy.is_empty());
        }
    }

    #[test]
    fn a_detail_without_watch_providers_says_nothing_about_them() {
        let detail = decode_detail(&bytes(&movie_root()), MediaType::Movie)
            .unwrap()
            .detail;
        assert_eq!(detail.watch, None);
    }

    #[test]
    fn cast_is_ordered_capped_and_tolerant() {
        let mut members: Vec<Value> = (0..30)
            .map(|i| json!({ "id": 100 + i, "name": format!("Acteur {i}"), "order": 29 - i }))
            .collect();
        members.push(json!({ "id": 1, "name": "", "order": 0 }));
        members.push(json!({ "name": "Sans id" }));
        let mut root = movie_root();
        root["credits"] = json!({ "cast": members });
        let detail = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail;
        assert_eq!(detail.cast.len(), MAX_CAST);
        // Rang 0 d'abord (« Acteur 29 »), l'entrée sans nom est écartée.
        assert_eq!(detail.cast.first().unwrap().name, "Acteur 29");
        assert_eq!(detail.cast.get(19).unwrap().name, "Acteur 10");
    }

    #[test]
    fn cast_members_carry_character_and_profile() {
        let mut root = movie_root();
        root["credits"] = json!({ "cast": [
            { "id": 9, "name": "Une Actrice", "character": " Marie ", "profile_path": "/face.jpg" },
            { "id": 10, "name": "Un Acteur", "character": "", "profile_path": null }
        ]});
        let detail = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail;
        let first = detail.cast.first().unwrap();
        assert_eq!(first.character.as_deref(), Some("Marie"));
        assert_eq!(
            first.profile_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w185/face.jpg")
        );
        let second = detail.cast.get(1).unwrap();
        assert_eq!(
            (second.character.clone(), second.profile_url.clone()),
            (None, None)
        );
    }

    #[test]
    fn movie_directors_come_from_the_crew_without_duplicates() {
        let mut root = movie_root();
        root["credits"] = json!({ "crew": [
            { "name": "Réal Un", "job": "Director" },
            { "name": "Compositeur", "job": "Original Music Composer" },
            { "name": "Réal Un", "job": "Director" },
            { "name": "Réal Deux", "job": "Director" },
            { "job": "Director" }
        ]});
        let detail = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail;
        assert_eq!(detail.directors, vec!["Réal Un", "Réal Deux"]);
    }

    #[test]
    fn series_have_creators_seasons_counts_and_an_episode_runtime() {
        let root = json!({
            "id": 5, "name": "La Série", "first_air_date": "2024-09-01",
            "number_of_seasons": 2, "number_of_episodes": 0,
            "episode_run_time": [0, 52, 40],
            "created_by": [{ "id": 1, "name": "Créatrice" }, { "id": 2, "name": "Créateur" }],
            "credits": { "crew": [{ "name": "Réal", "job": "Director" }] },
            "seasons": [
                { "season_number": 0, "name": "Spéciaux", "episode_count": 2, "air_date": "" },
                { "season_number": 1, "name": "Saison 1", "episode_count": 8,
                  "air_date": "2024-09-01", "poster_path": "/s1.jpg" },
                { "season_number": 2, "name": "Saison 2", "air_date": "" },
                { "name": "Sans numéro" }
            ]
        });
        let detail = decode_detail(&bytes(&root), MediaType::Tv).unwrap().detail;
        assert_eq!(detail.summary.media_type, MediaType::Tv);
        assert_eq!(detail.summary.year, Some(2024));
        assert_eq!(detail.runtime_minutes, Some(52));
        assert_eq!(
            (detail.seasons_count, detail.episodes_count),
            (Some(2), Some(0))
        );
        assert_eq!(detail.directors, vec!["Créatrice", "Créateur"]);
        // La saison 0 (épisodes spéciaux) n'est pas proposée.
        let numbers: Vec<u32> = detail.seasons.iter().map(|s| s.number).collect();
        assert_eq!(numbers, vec![1, 2]);
        let season = detail.seasons.first().unwrap();
        assert_eq!(season.episode_count, 8);
        assert_eq!(season.air_date.as_deref(), Some("2024-09-01"));
        assert_eq!(
            season.poster_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w342/s1.jpg")
        );
        assert_eq!(detail.seasons.get(1).unwrap().air_date, None);
    }

    #[test]
    fn a_series_runtime_falls_back_to_the_last_episode() {
        let root = json!({
            "id": 5, "name": "La Série", "episode_run_time": [],
            "last_episode_to_air": { "runtime": 47 }
        });
        let detail = decode_detail(&bytes(&root), MediaType::Tv).unwrap().detail;
        assert_eq!(detail.runtime_minutes, Some(47));
    }

    #[test]
    fn only_youtube_videos_with_a_safe_key_are_kept_trailers_first() {
        let mut root = movie_root();
        root["videos"] = json!({ "results": [
            { "key": "abcDEF12345", "site": "YouTube", "type": "Teaser", "name": "Teaser" },
            { "key": "vimeo123", "site": "Vimeo", "type": "Trailer", "name": "Vimeo" },
            { "key": "x&y=1", "site": "YouTube", "type": "Trailer", "name": "Clé piégée" },
            { "key": "", "site": "YouTube", "type": "Trailer", "name": "Clé vide" },
            { "site": "YouTube", "type": "Trailer", "name": "Sans clé" },
            { "key": "trailer-1_a", "site": "youtube", "type": "Trailer", "name": "Bande-annonce" },
            { "key": "clip00000001", "site": "YouTube", "type": "Behind the Scenes" },
            { "key": "trailer-2", "site": "YouTube", "type": "Trailer", "name": "Seconde" }
        ]});
        let detail = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail;
        let seen: Vec<(&str, VideoKind)> = detail
            .videos
            .iter()
            .map(|video| (video.youtube_key.as_str(), video.kind))
            .collect();
        assert_eq!(
            seen,
            vec![
                ("trailer-1_a", VideoKind::Trailer),
                ("trailer-2", VideoKind::Trailer),
                ("abcDEF12345", VideoKind::Teaser),
                ("clip00000001", VideoKind::Other),
            ]
        );
        assert_eq!(detail.videos.first().unwrap().name, "Bande-annonce");
    }

    /// Titre proposable : affiche et assez de votes.
    fn proposed(id: u64) -> Value {
        json!({ "id": id, "title": format!("Film {id}"), "poster_path": "/q.jpg", "vote_count": 80 })
    }

    fn related_ids(root: &Value) -> Vec<u64> {
        let detail = decode_detail(&bytes(root), MediaType::Movie)
            .unwrap()
            .detail;
        detail.similar.iter().map(|title| title.id).collect()
    }

    #[test]
    fn similar_titles_take_the_type_of_the_detail() {
        let mut root = movie_root();
        root["similar"] = json!({ "page": 1, "results": [proposed(21), { "id": 22 }] });
        let detail = decode_detail(&bytes(&root), MediaType::Movie)
            .unwrap()
            .detail;
        assert_eq!(detail.similar.len(), 1);
        let similar = detail.similar.first().unwrap();
        assert_eq!(similar.media_type, MediaType::Movie);
        assert!(!similar.on_plex);
        assert_eq!(
            similar.poster_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w342/q.jpg")
        );
    }

    #[test]
    fn related_titles_are_recommendations_first_then_similar_ones() {
        let own_id = movie_root()["id"].as_u64().unwrap();
        let mut root = movie_root();
        root["recommendations"] = json!({ "results": [
            proposed(31),
            proposed(own_id),
            { "id": 32, "title": "Sans affiche", "vote_count": 500 },
            { "id": 33, "title": "Confidentiel", "poster_path": "/q.jpg", "vote_count": 49 },
            { "id": 34, "title": "Hors langue", "poster_path": "/q.jpg", "vote_count": 500,
              "original_language": "ko" },
            proposed(31),
            proposed(35)
        ]});
        root["similar"] = json!({ "results": [proposed(35), proposed(41), proposed(own_id)] });
        // Moins de dix recommandations : complétées par les similaires, sans doublon.
        assert_eq!(related_ids(&root), vec![31, 35, 41]);
    }

    #[test]
    fn enough_recommendations_leave_similar_titles_out_and_stop_at_twenty() {
        let mut root = movie_root();
        let ten: Vec<Value> = (100..110).map(proposed).collect();
        root["recommendations"] = json!({ "results": ten });
        root["similar"] = json!({ "results": [proposed(41)] });
        assert_eq!(related_ids(&root), (100..110).collect::<Vec<u64>>());

        let many: Vec<Value> = (100..130).map(proposed).collect();
        root["recommendations"] = json!({ "results": many });
        assert_eq!(related_ids(&root), (100..120).collect::<Vec<u64>>());
    }

    #[test]
    fn a_film_names_its_saga_and_a_series_never_does() {
        let mut root = movie_root();
        assert!(
            decode_detail(&bytes(&root), MediaType::Movie)
                .unwrap()
                .collection_id
                .is_none()
        );
        root["belongs_to_collection"] = json!({ "id": 726871, "name": "Saga" });
        let saga = |media_type| {
            decode_detail(&bytes(&root), media_type)
                .unwrap()
                .collection_id
        };
        assert_eq!(saga(MediaType::Movie), Some(726871));
        assert_eq!(saga(MediaType::Tv), None);
        root["belongs_to_collection"] = json!({ "id": "x" });
        assert!(
            decode_detail(&bytes(&root), MediaType::Movie)
                .unwrap()
                .collection_id
                .is_none()
        );
    }

    #[test]
    fn a_saga_lists_its_films_by_release_date() {
        let body = bytes(&json!({ "id": 9, "name": "Saga", "parts": [
            { "id": 3, "title": "Trois", "poster_path": "/3.jpg", "release_date": "" },
            { "id": 2, "title": "Deux", "poster_path": "/2.jpg", "release_date": "2024-02-28",
              "original_language": "ko" },
            { "id": 1, "title": "Un", "poster_path": "/1.jpg", "release_date": "2021-09-15" },
            { "id": 4, "title": "Sans affiche", "release_date": "2020-01-01" },
            { "title": "Sans identifiant" }
        ]}));
        let films = decode_collection(&body).unwrap();
        let ids: Vec<u64> = films.iter().map(|film| film.id).collect();
        assert_eq!(ids, vec![1, 2, 3]);
        assert!(films.iter().all(|film| film.media_type == MediaType::Movie));
        assert!(decode_collection(b"{}").is_none());
        assert!(decode_collection(br#"{"parts": "non"}"#).is_none());
    }

    #[test]
    fn the_library_keeps_readable_identifiers_by_type() {
        let present =
            decode_library(br#"{"movie": [603, "x", -1, 11], "tv": [1399], "autre": [5]}"#)
                .unwrap();
        assert_eq!(present.len(), 3);
        assert!(present.contains(&(MediaType::Movie, 603)));
        assert!(present.contains(&(MediaType::Tv, 1399)));
        assert!(!present.contains(&(MediaType::Tv, 603)));
        assert!(decode_library(b"{}").unwrap().is_empty());
        assert!(decode_library(b"[]").is_none());
        assert!(decode_library(b"nope").is_none());
    }

    #[test]
    fn seasons_decode_their_episodes() {
        let body = bytes(&json!({
            "season_number": 2, "name": "Saison 2", "overview": "Suite.",
            "episodes": [
                { "episode_number": 1, "name": "Retour", "overview": "Début.",
                  "air_date": "2025-01-10", "runtime": 48, "still_path": "/e1.jpg",
                  "vote_average": 7.9 },
                { "episode_number": 2, "runtime": 0, "air_date": "" },
                { "name": "Sans numéro" },
                { "episode_number": "3" }
            ]
        }));
        let season = decode_season(&body, 9).unwrap();
        assert_eq!((season.number, season.name.as_str()), (2, "Saison 2"));
        assert_eq!(season.overview, "Suite.");
        assert_eq!(season.episodes.len(), 2);
        let first = season.episodes.first().unwrap();
        assert_eq!(first.number, 1);
        assert_eq!(first.runtime_minutes, Some(48));
        assert_eq!(
            first.still_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w300/e1.jpg")
        );
        assert_eq!(first.rating, 7.9);
        let second = season.episodes.get(1).unwrap();
        assert_eq!(second.name, "");
        assert_eq!(
            (second.runtime_minutes, second.air_date.clone()),
            (None, None)
        );
        assert_eq!(second.rating, 0.0);
    }

    #[test]
    fn a_season_without_number_takes_the_requested_one() {
        let season = decode_season(b"{\"episodes\": []}", 4).unwrap();
        assert_eq!(season.number, 4);
        assert!(season.episodes.is_empty());
        assert!(decode_season(b"{}", 4).is_none());
        assert!(decode_season(b"{\"episodes\": {}}", 4).is_none());
        assert!(decode_season(b"oops", 4).is_none());
    }
}
