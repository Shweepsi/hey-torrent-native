//! Titre lisible d'un téléchargement, tiré du nom de la release quand il ne
//! vient pas d'une demande : `Englouti.2026.MULTi.2160p.WEB.DV.x265.mkv` →
//! « Englouti », 2026. Rien n'est inventé : un repère absent reste vide.

use super::release::{self, Resolution};
use super::text::{as_year, contains_phrase, leading_number, normalize, season_tag, words};

/// Plage dynamique de l'image, pour l'étiquette de la liste.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DynamicRange {
    /// Image standard, ou rien dans le nom.
    Standard,
    /// HDR10 ou HDR10+.
    Hdr,
    DolbyVision,
}

/// Ce qu'on lit d'un nom de release pour l'afficher.
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct DisplayName {
    /// Titre, avec la casse d'origine ; le nom entier s'il n'y a rien d'autre.
    pub title: String,
    pub year: Option<u32>,
    pub season: Option<u32>,
    pub episode: Option<u32>,
    pub resolution: Resolution,
    pub range: DynamicRange,
}

/// Extensions de fichiers vidéo retirées du nom (`.ts` n'en est pas une : c'est
/// aussi le repère des copies filmées en salle).
const EXTENSIONS: &[&str] = &["mkv", "mp4", "avi", "m4v", "mov", "wmv"];

/// Mots qui marquent la fin du titre : qualité, langue, source, codec.
const TAGS: &[&str] = &[
    "2160p",
    "1080p",
    "1080i",
    "720p",
    "576p",
    "480p",
    "4k",
    "uhd",
    "multi",
    "french",
    "truefrench",
    "vff",
    "vf",
    "vf2",
    "vfq",
    "vfi",
    "vostfr",
    "subfrench",
    "web",
    "webrip",
    "webdl",
    "bluray",
    "bdrip",
    "brrip",
    "remux",
    "hdtv",
    "hdrip",
    "dvdrip",
    "x264",
    "x265",
    "h264",
    "h265",
    "hevc",
    "av1",
    "hdr",
    "hdr10",
    "hdr10plus",
    "dv",
    "complete",
    "integrale",
    "saison",
    "season",
    "proper",
    "repack",
    "extended",
    "imax",
];

fn without_extension(name: &str) -> &str {
    match name.rsplit_once('.') {
        Some((stem, ext))
            if !stem.is_empty() && EXTENSIONS.contains(&ext.to_ascii_lowercase().as_str()) =>
        {
            stem
        }
        _ => name,
    }
}

/// Retire un groupe entre crochets en tête (`[Groupe] Titre`).
fn without_leading_group(name: &str) -> &str {
    let trimmed = name.trim_start();
    if let Some(rest) = trimmed.strip_prefix('[')
        && let Some((_, after)) = rest.split_once(']')
    {
        return after;
    }
    trimmed
}

/// Épisode d'un marqueur `s01e05` : la suite `e05`.
fn episode_of(rest: &str) -> Option<u32> {
    leading_number(rest.strip_prefix('e')?).map(|(n, _)| n)
}

/// Le mot (normalisé) arrête le titre.
fn ends_title(word: &str, position: usize) -> bool {
    TAGS.contains(&word)
        || season_tag(word).is_some()
        // Une année en tête est un titre (« 1917 »), pas la date de sortie.
        || (position > 0 && as_year(word).is_some())
}

pub(crate) fn parse(name: &str) -> DisplayName {
    let info = release::parse(name);
    let normalized = normalize(name);
    let all_words = words(&normalized);
    let range = if all_words.iter().any(|w| matches!(*w, "dv" | "dovi"))
        || contains_phrase(&all_words, &["dolby", "vision"])
    {
        DynamicRange::DolbyVision
    } else if info.hdr {
        DynamicRange::Hdr
    } else {
        DynamicRange::Standard
    };

    let base = without_leading_group(without_extension(name.trim()));
    let tokens: Vec<&str> = base
        .split(['.', '_', ' ', '[', ']', '(', ')', '{', '}'])
        .filter(|t| !t.is_empty())
        .collect();

    let mut title: Vec<&str> = Vec::new();
    let mut year = None;
    let mut season = None;
    let mut episode = None;
    let mut in_title = true;
    let mut previous: Option<String> = None;
    for (position, token) in tokens.iter().enumerate() {
        let normalized_token = normalize(token);
        let token_words = words(&normalized_token);
        if in_title && token_words.iter().any(|w| ends_title(w, position)) {
            in_title = false;
        }
        if in_title {
            // Un jeton sans lettre ni chiffre latin (« - ») ne fait pas partie du titre.
            if !token_words.is_empty() {
                title.push(token);
            }
            continue;
        }
        for word in &token_words {
            if year.is_none() && season.is_none() {
                year = as_year(word).and_then(|y| u32::try_from(y).ok());
            }
            if season.is_none() {
                if let Some((number, rest)) = season_tag(word) {
                    season = Some(number);
                    episode = episode_of(rest);
                } else if matches!(previous.as_deref(), Some("saison" | "season")) {
                    season = leading_number(word).map(|(n, _)| n);
                }
            }
            previous = Some((*word).to_owned());
        }
    }

    let title = title.join(" ");
    DisplayName {
        title: if title.is_empty() {
            name.trim().to_owned()
        } else {
            title
        },
        year,
        season,
        episode,
        resolution: info.resolution,
        range,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_a_movie() {
        let name = parse(
            "Warrior.Kid.2026.AD.Multi.VFF.2160p.Webrip.DV.HDR10Plus.EAC3.Atmos.5.1.x265-GRP.mkv",
        );
        assert_eq!(name.title, "Warrior Kid");
        assert_eq!(name.year, Some(2026));
        assert_eq!(name.season, None);
        assert_eq!(name.resolution, Resolution::Uhd);
        assert_eq!(name.range, DynamicRange::DolbyVision);
    }

    #[test]
    fn reads_an_episode_and_a_season() {
        let episode = parse("Slow.Horses.S05E06.MULTi.1080p.WEB.H264-GRP");
        assert_eq!(episode.title, "Slow Horses");
        assert_eq!((episode.season, episode.episode), (Some(5), Some(6)));
        assert_eq!(episode.year, None);
        assert_eq!(episode.range, DynamicRange::Standard);

        let season = parse("Severance (2022) Saison 2 MULTi 2160p HDR10 x265");
        assert_eq!(season.title, "Severance");
        assert_eq!(season.year, Some(2022));
        assert_eq!((season.season, season.episode), (Some(2), None));
        assert_eq!(season.range, DynamicRange::Hdr);
    }

    #[test]
    fn keeps_titles_that_look_like_years_or_carry_punctuation() {
        let first = parse("1917.2019.MULTi.1080p.BluRay.x264");
        assert_eq!(first.title, "1917");
        assert_eq!(first.year, Some(2019));
        assert_eq!(
            parse("Spider-Man.No.Way.Home.2021.1080p").title,
            "Spider-Man No Way Home"
        );
        assert_eq!(
            parse("[GRP] Le Comte de Monte-Cristo 2024 VFF 2160p").title,
            "Le Comte de Monte-Cristo"
        );
    }

    #[test]
    fn falls_back_to_the_whole_name() {
        assert_eq!(parse("2160p.WEB").title, "2160p.WEB");
        assert_eq!(parse("Concert").title, "Concert");
        assert_eq!(parse("Concert").resolution, Resolution::Unknown);
    }
}
