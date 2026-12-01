//! Statistiques de l'espace admin (`GET /v1/admin/stats`) : cercle, demandes,
//! titres les plus suivis, coût de Claude et état des services. Lecture
//! tolérante : un champ absent vaut zéro, une entrée illisible est ignorée.

use serde::Deserialize;

use super::AdminError;
use crate::catalog::MediaType;
use crate::watchlist::RequestStatus;

/// Le cercle : comptes acceptés et leur activité.
#[derive(Debug, Clone, Default, PartialEq, Eq, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct CircleStats {
    pub members: u32,
    /// Comptes qui attendent d'être acceptés.
    pub pending: u32,
    pub new_30_days: u32,
    /// Comptes qui ont ouvert l'app ces 7 et 30 derniers jours.
    pub active_7_days: u32,
    pub active_30_days: u32,
    /// Comptes avec un téléphone inscrit aux notifications, par système.
    pub android: u32,
    pub ios: u32,
}

/// La file, aujourd'hui.
#[derive(Debug, Clone, Default, PartialEq, Eq, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct QueueStats {
    /// Demandes en attente et en cours de téléchargement.
    pub waiting: u32,
    pub in_progress: u32,
    /// En attente sans release convenable depuis plus de 3 semaines.
    pub waiting_long: u32,
    /// Cherchées par la recherche automatique, sans release convenable.
    pub without_release: u32,
    /// Dernière recherche automatique impossible (sources ou Claude en échec).
    pub search_failed: u32,
}

/// Un titre du classement des plus suivis.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TopTitle {
    pub media_type: MediaType,
    pub tmdb_id: u64,
    pub title: String,
    pub year: Option<u32>,
    pub poster_url: Option<String>,
    pub status: RequestStatus,
    /// Personnes qui l'ont ajouté pendant la période.
    pub followers: u32,
}

/// Les demandes d'une période (30 jours, ou depuis le début).
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct PeriodStats {
    pub added: u32,
    pub added_movies: u32,
    pub added_series: u32,
    /// Arrivées sur Plex pendant la période.
    pub available: u32,
    pub refused: u32,
    /// Délai médian entre la demande et l'arrivée sur Plex, en secondes.
    pub median_delay_seconds: Option<i64>,
    pub top: Vec<TopTitle>,
}

/// Usage de Claude suivi à part.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AiUse {
    /// Recommandation d'une release (à la main ou par la recherche automatique).
    Recommend,
    /// « Choisi pour toi ».
    Picks,
    /// Recherche avec l'IA.
    Ask,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AiUseCost {
    pub usage: AiUse,
    pub calls: u32,
    pub cost_cents: u32,
}

/// Coût estimé de Claude pour le mois en cours (UTC).
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct AiCost {
    /// `AAAA-MM`.
    pub month: String,
    /// En centimes de dollar, au tarif public du modèle.
    pub cost_cents: u32,
    pub calls: u32,
    pub uses: Vec<AiUseCost>,
}

/// Service surveillé.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum MonitoredService {
    Plex,
    /// Testé depuis le téléphone à la lecture des statistiques.
    Qbittorrent,
    /// Sources de la recherche automatique, vues depuis le Worker.
    Sources,
    Assistant,
    /// Tâche horaire du Worker.
    Tasks,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ServiceState {
    Ok,
    /// Marche en partie (une source sur plusieurs, Claude indisponible une fois).
    Warning,
    Down,
    /// Pas encore vu.
    Unknown,
    /// Pas réglé.
    Off,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ServiceHealth {
    pub service: MonitoredService,
    pub state: ServiceState,
    /// Début de la panne en cours, en secondes Unix.
    pub since: Option<i64>,
    /// Dernière vérification, en secondes Unix.
    pub checked_at: Option<i64>,
}

/// Tout l'écran Statistiques.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AdminStats {
    pub generated_at: i64,
    pub circle: CircleStats,
    pub queue: QueueStats,
    pub last_30_days: PeriodStats,
    pub all_time: PeriodStats,
    pub ai: AiCost,
    pub services: Vec<ServiceHealth>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WireTop {
    media_type: String,
    tmdb_id: u64,
    title: String,
    year: Option<u32>,
    poster_path: Option<String>,
    status: String,
    followers: u32,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WirePeriod {
    added: u32,
    added_movies: u32,
    added_series: u32,
    available: u32,
    refused: u32,
    median_delay: Option<i64>,
    top: Vec<serde_json::Value>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WirePeriods {
    last_30_days: WirePeriod,
    all_time: WirePeriod,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WireUse {
    kind: String,
    calls: u32,
    cost_micros: u64,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WireAi {
    month: String,
    cost_micros: u64,
    calls: u32,
    by_use: Vec<serde_json::Value>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WireService {
    service: String,
    state: String,
    since: Option<i64>,
    checked_at: Option<i64>,
}

#[derive(Deserialize)]
struct WireStats {
    generated_at: i64,
    #[serde(default)]
    circle: Option<serde_json::Value>,
    #[serde(default)]
    queue: Option<serde_json::Value>,
    #[serde(default)]
    periods: WirePeriods,
    #[serde(default)]
    ai: WireAi,
    #[serde(default)]
    services: Vec<serde_json::Value>,
}

/// Millionièmes de dollar en centimes, arrondis.
fn cents(micros: u64) -> u32 {
    u32::try_from(micros.saturating_add(5_000) / 10_000).unwrap_or(u32::MAX)
}

fn top_title(value: serde_json::Value) -> Option<TopTitle> {
    let wire: WireTop = serde_json::from_value(value).ok()?;
    let title = wire.title.trim();
    if title.is_empty() || wire.tmdb_id == 0 {
        return None;
    }
    Some(TopTitle {
        media_type: MediaType::from_wire(&wire.media_type)?,
        tmdb_id: wire.tmdb_id,
        title: title.to_owned(),
        year: wire.year,
        poster_url: crate::tmdb::image_url(wire.poster_path.as_deref(), "w185"),
        status: super::worker::parse_status(&wire.status)?,
        followers: wire.followers,
    })
}

fn period(wire: WirePeriod) -> PeriodStats {
    PeriodStats {
        added: wire.added,
        added_movies: wire.added_movies,
        added_series: wire.added_series,
        available: wire.available,
        refused: wire.refused,
        median_delay_seconds: wire.median_delay.filter(|d| *d >= 0),
        top: wire.top.into_iter().filter_map(top_title).collect(),
    }
}

fn ai_use(value: serde_json::Value) -> Option<AiUseCost> {
    let wire: WireUse = serde_json::from_value(value).ok()?;
    let usage = match wire.kind.as_str() {
        "recommend" => AiUse::Recommend,
        "picks" => AiUse::Picks,
        "ask" => AiUse::Ask,
        _ => return None,
    };
    Some(AiUseCost {
        usage,
        calls: wire.calls,
        cost_cents: cents(wire.cost_micros),
    })
}

fn service(value: serde_json::Value) -> Option<ServiceHealth> {
    let wire: WireService = serde_json::from_value(value).ok()?;
    let service = match wire.service.as_str() {
        "plex" => MonitoredService::Plex,
        "qbittorrent" => MonitoredService::Qbittorrent,
        "sources" => MonitoredService::Sources,
        "assistant" => MonitoredService::Assistant,
        "tasks" => MonitoredService::Tasks,
        _ => return None,
    };
    let state = match wire.state.as_str() {
        "ok" => ServiceState::Ok,
        "warning" => ServiceState::Warning,
        "down" => ServiceState::Down,
        "off" => ServiceState::Off,
        _ => ServiceState::Unknown,
    };
    Some(ServiceHealth {
        service,
        state,
        since: wire.since,
        checked_at: wire.checked_at,
    })
}

/// Un bloc lisible en entier, sinon des zéros.
fn read<T: serde::de::DeserializeOwned + Default>(value: Option<serde_json::Value>) -> T {
    value
        .and_then(|v| serde_json::from_value(v).ok())
        .unwrap_or_default()
}

/// Lit la réponse du Worker.
pub(crate) fn parse(bytes: &[u8]) -> Result<AdminStats, AdminError> {
    let wire: WireStats = serde_json::from_slice(bytes).map_err(|_| AdminError::Unexpected)?;
    Ok(AdminStats {
        generated_at: wire.generated_at,
        circle: read(wire.circle),
        queue: read(wire.queue),
        last_30_days: period(wire.periods.last_30_days),
        all_time: period(wire.periods.all_time),
        ai: AiCost {
            month: wire.ai.month,
            cost_cents: cents(wire.ai.cost_micros),
            calls: wire.ai.calls,
            uses: wire.ai.by_use.into_iter().filter_map(ai_use).collect(),
        },
        services: wire.services.into_iter().filter_map(service).collect(),
    })
}

/// Ajoute l'état de qBittorrent, testé depuis le téléphone, juste après Plex.
pub(crate) fn with_qbittorrent(mut stats: AdminStats, qbit: ServiceHealth) -> AdminStats {
    let at = stats
        .services
        .iter()
        .position(|s| s.service == MonitoredService::Plex)
        .map_or(0, |index| index + 1);
    stats.services.insert(at, qbit);
    stats
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_the_worker_answer_and_skips_unreadable_entries() {
        let body = serde_json::json!({
            "generated_at": 1_800_000_000,
            "circle": { "members": 9, "pending": 1, "active_30_days": 7, "android": 6, "ios": "deux" },
            "queue": { "waiting": 4, "waiting_long": 1 },
            "periods": {
                "last_30_days": {
                    "added": 3, "added_movies": 2, "added_series": 1, "available": 2, "refused": 0,
                    "median_delay": 172_800,
                    "top": [
                        { "media_type": "movie", "tmdb_id": 603, "title": "Matrix", "year": 1999,
                          "poster_path": "/m.jpg", "status": "available", "followers": 3 },
                        { "media_type": "podcast", "tmdb_id": 1, "title": "x", "status": "requested", "followers": 1 },
                        { "media_type": "tv", "tmdb_id": 0, "title": " ", "status": "requested" }
                    ]
                }
            },
            "ai": { "month": "2027-01", "cost_micros": 1_234_567, "calls": 12,
                    "by_use": [{ "kind": "picks", "calls": 10, "cost_micros": 1_000_000 }, { "kind": "autre" }] },
            "services": [
                { "service": "plex", "state": "down", "since": 1_799_990_000, "checked_at": 1_799_999_000 },
                { "service": "sources", "state": "bizarre" },
                { "service": "imprimante", "state": "ok" }
            ]
        });
        let stats = parse(&serde_json::to_vec(&body).unwrap()).unwrap();
        // Un champ illisible du cercle : le cercle entier retombe à zéro, la suite reste lue.
        assert_eq!(stats.circle, CircleStats::default());
        assert_eq!(stats.queue.waiting, 4);
        assert_eq!(stats.last_30_days.median_delay_seconds, Some(172_800));
        assert_eq!(stats.last_30_days.top.len(), 1);
        assert_eq!(stats.last_30_days.top[0].status, RequestStatus::Available);
        assert!(stats.last_30_days.top[0].poster_url.is_some());
        assert_eq!(stats.all_time, PeriodStats::default());
        assert_eq!(stats.ai.cost_cents, 123);
        assert_eq!(
            stats.ai.uses,
            vec![AiUseCost {
                usage: AiUse::Picks,
                calls: 10,
                cost_cents: 100
            }]
        );
        assert_eq!(stats.services.len(), 2);
        assert_eq!(stats.services[1].state, ServiceState::Unknown);
    }

    #[test]
    fn a_body_without_date_is_unexpected() {
        assert!(matches!(parse(b"{}"), Err(AdminError::Unexpected)));
        assert!(matches!(parse(b"<html>"), Err(AdminError::Unexpected)));
    }

    #[test]
    fn qbittorrent_goes_right_after_plex() {
        let health = |service| ServiceHealth {
            service,
            state: ServiceState::Ok,
            since: None,
            checked_at: None,
        };
        let stats = parse(
            br#"{"generated_at": 1, "services": [
            {"service": "plex", "state": "ok"}, {"service": "tasks", "state": "ok"}]}"#,
        )
        .unwrap();
        let stats = with_qbittorrent(stats, health(MonitoredService::Qbittorrent));
        let order: Vec<_> = stats.services.iter().map(|s| s.service).collect();
        assert_eq!(
            order,
            vec![
                MonitoredService::Plex,
                MonitoredService::Qbittorrent,
                MonitoredService::Tasks
            ]
        );
    }
}
