//! Watchlist et demandes (`/v1/watchlist`). Pour un compte en mode Plex,
//! ajouter un titre crée sa demande (ou rattache à la demande existante) sur
//! le Worker ; pour un compte libre, la watchlist est personnelle, sans
//! demande (état `None`). Dans les deux modes, un titre peut être marqué
//! « Vu » : il passe dans les « Déjà vus », après les titres à voir, sans
//! demande (état `None`).
//!
//! D1 est la source de vérité. Le téléphone en garde une copie dans SQLite et
//! une **file d'attente** des changements pas encore reçus par le serveur : un
//! ajout, un retrait ou un « Vu » est écrit en local et rendu **aussitôt**,
//! sans attendre le réseau (l'interface le montre tout de suite) ; l'envoi au
//! Worker est un second temps, [`Watchlist::refresh`], que l'interface lance en
//! arrière-plan. Une seule modification en attente par titre : la dernière
//! remplace la précédente. Les envois sont idempotents et la dernière
//! modification reçue par le Worker l'emporte.
//!
//! La copie locale appartient à un compte : un autre compte connecté sur le
//! même téléphone repart d'une watchlist vide.

use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use tokio::sync::{Mutex as AsyncMutex, OnceCell};

use crate::account::Account;
use crate::api::ApiFailure;
use crate::cache::{open_connection, unix_now};
use crate::catalog::{MAX_ID, MAX_SEASON, MediaType, TitleSummary};
use crate::tmdb;

const LIST_PATH: &str = "/v1/watchlist";
/// Liste complète, titres marqués « Vu » compris (sans le paramètre, le Worker
/// les cache aux versions de l'app qui ne les connaissent pas).
const LIST_WITH_WATCHED: &str = "/v1/watchlist?watched=1";

/// État d'une demande, partagé par toutes les personnes qui l'attendent.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum RequestStatus {
    /// Demandée, pas encore traitée par l'administrateur.
    Requested,
    /// Téléchargement lancé par l'administrateur.
    InProgress,
    /// Disponible sur le serveur Plex.
    Available,
    /// Refusée par l'administrateur (motif facultatif).
    Refused,
}

impl RequestStatus {
    fn wire(self) -> &'static str {
        match self {
            Self::Requested => "requested",
            Self::InProgress => "in_progress",
            Self::Available => "available",
            Self::Refused => "refused",
        }
    }

    /// `saved` : entrée d'une watchlist personnelle, sans demande. Un état
    /// inconnu (version future du serveur) vaut « demandée ».
    fn from_wire(raw: &str) -> Option<Self> {
        match raw {
            SAVED => None,
            "in_progress" => Some(Self::InProgress),
            "available" => Some(Self::Available),
            "refused" => Some(Self::Refused),
            _ => Some(Self::Requested),
        }
    }
}

/// État d'une entrée sans demande (compte libre), sur le réseau et en local.
const SAVED: &str = "saved";

fn status_wire(status: Option<RequestStatus>) -> &'static str {
    status.map_or(SAVED, RequestStatus::wire)
}

/// Où en est chaque saison voulue d'une série, quand elles n'en sont pas
/// toutes au même point que sa demande.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SeasonProgress {
    /// Sur Plex, avec tous leurs épisodes déjà diffusés.
    pub on_plex: Vec<u32>,
    /// Parmi `on_plex` : celles que cette personne a déjà vues.
    #[uniffi(default = [])]
    pub seen: Vec<u32>,
    /// Envoyées, pas encore sur Plex.
    pub downloading: Vec<u32>,
    /// Sorties en entier, pas encore envoyées.
    pub waiting: Vec<u32>,
    /// Pas envoyées : la diffusion n'est pas finie.
    pub airing: Vec<u32>,
    /// Pas envoyées : aucun épisode diffusé.
    pub announced: Vec<u32>,
}

/// [`SeasonProgress`] sur le réseau et dans la copie locale.
#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
struct WireProgress {
    on_plex: Vec<u32>,
    seen: Vec<u32>,
    downloading: Vec<u32>,
    waiting: Vec<u32>,
    airing: Vec<u32>,
    announced: Vec<u32>,
}

impl SeasonProgress {
    /// `None` si la valeur est absente, illisible ou ne dit rien.
    pub(crate) fn from_wire(value: Value) -> Option<Self> {
        let wire: WireProgress = serde_json::from_value(value).ok()?;
        let progress = Self {
            on_plex: wire.on_plex,
            seen: wire.seen,
            downloading: wire.downloading,
            waiting: wire.waiting,
            airing: wire.airing,
            announced: wire.announced,
        };
        let known = [
            &progress.on_plex,
            &progress.downloading,
            &progress.waiting,
            &progress.airing,
            &progress.announced,
        ];
        known
            .iter()
            .any(|seasons| !seasons.is_empty())
            .then_some(progress)
    }

    /// Texte gardé dans la copie locale.
    fn to_text(&self) -> Option<String> {
        serde_json::to_string(&WireProgress {
            on_plex: self.on_plex.clone(),
            seen: self.seen.clone(),
            downloading: self.downloading.clone(),
            waiting: self.waiting.clone(),
            airing: self.airing.clone(),
            announced: self.announced.clone(),
        })
        .ok()
    }
}

/// Un titre de la watchlist et l'état de sa demande.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WatchlistItem {
    pub media_type: MediaType,
    pub tmdb_id: u64,
    pub title: String,
    pub year: Option<u32>,
    pub poster_url: Option<String>,
    /// Série : saisons demandées ; `None` : film ou série entière.
    pub seasons: Option<Vec<u32>>,
    /// Date d'ajout, en secondes Unix.
    pub added_at: i64,
    /// État de la demande ; `None` : pas de demande (compte libre, watchlist
    /// personnelle ; ou titre « Vu », dans les deux modes), ou ajout pas encore
    /// reçu par le serveur d'un compte libre.
    pub status: Option<RequestStatus>,
    /// Motif d'un refus, écrit par l'administrateur (donnée, pas un texte de l'app).
    pub refusal_reason: Option<String>,
    /// Changement fait sur ce téléphone, pas encore reçu par le serveur.
    pub pending: bool,
    /// Marqué « Vu » à cette date (secondes Unix) ; `None` : à voir.
    pub watched_at: Option<i64>,
    /// Série demandée : détail par saison ; `None` : l'état suffit.
    #[uniffi(default = None)]
    pub season_progress: Option<SeasonProgress>,
}

/// La watchlist après un changement local ou une synchronisation.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WatchlistSnapshot {
    /// La plus récente d'abord.
    pub items: Vec<WatchlistItem>,
    /// Le serveur n'a pas pu être joint à la dernière synchronisation : la
    /// liste est la copie locale, et les changements en attente partiront
    /// plus tard. Après un changement local, c'est ce que la dernière
    /// synchronisation a su.
    pub offline: bool,
    /// Le serveur a refusé un changement de cette synchronisation (titre
    /// inconnu, saisons invalides) : il est abandonné et le titre a disparu de
    /// la liste. Toujours faux après un changement local.
    pub rejected: bool,
}

/// Erreur d'une opération sur la watchlist. Le réseau n'en est jamais une :
/// les changements attendent dans la file. L'interface traduit chaque cas en
/// français ; le texte ci-dessous ne sert qu'aux journaux.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum WatchlistError {
    /// Session absente, expirée ou révoquée : se reconnecter.
    #[error("signed out")]
    SignedOut,
    /// Le serveur refuse ce changement (titre inconnu, saisons invalides) : il
    /// est abandonné.
    #[error("rejected")]
    Rejected,
    /// Défaillance interne (copie locale inutilisable).
    #[error("internal error")]
    Internal,
}

/// Watchlist de l'app. Une seule par processus, construite avec l'unique
/// [`Account`] : la session et le renouvellement du jeton sont ceux du compte.
#[derive(uniffi::Object)]
pub struct Watchlist {
    account: Arc<Account>,
    store_path: Option<String>,
    /// Ouverte au premier besoin, hors du fil de l'interface.
    store: OnceCell<Option<Store>>,
    /// Une seule synchronisation à la fois : la file part dans l'ordre.
    sync_lock: AsyncMutex<()>,
    /// La dernière synchronisation n'a pas joint le serveur ; rendu tel quel
    /// avec un changement local, qui ne touche pas au réseau.
    offline: AtomicBool,
}

#[uniffi::export(async_runtime = "tokio")]
impl Watchlist {
    /// `store_path` : fichier de la copie locale (dossier privé de l'app).
    /// `None`, ou un fichier inutilisable : copie en mémoire, perdue à la
    /// fermeture de l'app, jamais d'échec.
    #[uniffi::constructor]
    pub fn new(account: Arc<Account>, store_path: Option<String>) -> Arc<Self> {
        Arc::new(Self {
            account,
            store_path,
            store: OnceCell::new(),
            sync_lock: AsyncMutex::new(()),
            offline: AtomicBool::new(false),
        })
    }

    /// Watchlist connue sur ce téléphone, changements en attente compris, sans
    /// appel réseau : les titres à voir (le dernier ajouté d'abord), puis les
    /// « Déjà vus » (le dernier vu d'abord). Vide si personne n'est connecté.
    pub async fn items(&self) -> Vec<WatchlistItem> {
        match self.store_for_user().await {
            Ok(store) => store.view(self.new_entry_status().await),
            Err(_) => Vec::new(),
        }
    }

    /// Ce titre, s'il est dans la watchlist (sans appel réseau).
    pub async fn entry(&self, media_type: MediaType, tmdb_id: u64) -> Option<WatchlistItem> {
        self.items()
            .await
            .into_iter()
            .find(|item| item.media_type == media_type && item.tmdb_id == tmdb_id)
    }

    /// Envoie les changements en attente, puis relit la watchlist du serveur.
    /// C'est le seul appel qui touche au réseau : la session expirée y est
    /// signalée ([`WatchlistError::SignedOut`], la file reste), et un changement
    /// refusé par le serveur y est abandonné (`rejected`).
    pub async fn refresh(&self) -> Result<WatchlistSnapshot, WatchlistError> {
        let store = self.store_for_user().await?;
        let outcome = self.sync(store).await?;
        self.offline.store(outcome.offline, Ordering::Relaxed);
        Ok(WatchlistSnapshot {
            items: store.view(self.new_entry_status().await),
            offline: outcome.offline,
            rejected: outcome.rejected,
        })
    }

    /// Ajoute le titre à voir (ou change les saisons demandées) ; un titre
    /// marqué « Vu » redevient à voir. Le changement est mis en file et rendu
    /// aussitôt, `pending` ; [`Watchlist::refresh`] l'envoie. En mode Plex, sa
    /// demande est alors créée, ou la personne est rattachée à celle qui
    /// existe. `seasons` : `None` pour un film ou une série entière ; une liste
    /// non vide de saisons sinon (ignorée pour un film).
    ///
    /// [`WatchlistError::Rejected`] : saisons ou identifiant invalides, refusés
    /// sans réseau. Un refus du serveur ne vient qu'à la synchronisation.
    pub async fn add(
        &self,
        title: TitleSummary,
        seasons: Option<Vec<u32>>,
    ) -> Result<WatchlistSnapshot, WatchlistError> {
        if !(1..=MAX_ID).contains(&title.id) {
            return Err(WatchlistError::Rejected);
        }
        let seasons = normalize_seasons(title.media_type, seasons)?;
        let store = self.store_for_user().await?;
        store.queue(&Change {
            media_type: title.media_type,
            tmdb_id: title.id,
            action: Action::Put(Draft {
                title: title.title,
                year: title.year,
                poster_url: title.poster_url,
                seasons,
                watched: false,
                seen_seasons: None,
            }),
        })?;
        Ok(self.local_snapshot(store).await)
    }

    /// Marque le titre « Vu » (il passe dans les « Déjà vus », ajouté s'il
    /// n'était pas dans la watchlist), ou le remet à voir. Les saisons choisies
    /// restent. En mode Plex, un titre vu quitte sa demande (qui disparaît si
    /// personne d'autre ne l'attend) et, remis à voir, sa demande est refaite.
    /// Mis en file et rendu aussitôt, comme [`Watchlist::add`] ; le serveur
    /// peut encore refuser (titre inconnu) à la synchronisation.
    pub async fn set_watched(
        &self,
        title: TitleSummary,
        watched: bool,
    ) -> Result<WatchlistSnapshot, WatchlistError> {
        if !(1..=MAX_ID).contains(&title.id) {
            return Err(WatchlistError::Rejected);
        }
        let store = self.store_for_user().await?;
        let seasons = store
            .view(None)
            .into_iter()
            .find(|item| item.media_type == title.media_type && item.tmdb_id == title.id)
            .and_then(|item| item.seasons);
        store.queue(&Change {
            media_type: title.media_type,
            tmdb_id: title.id,
            action: Action::Put(Draft {
                title: title.title,
                year: title.year,
                poster_url: title.poster_url,
                seasons,
                watched,
                seen_seasons: None,
            }),
        })?;
        Ok(self.local_snapshot(store).await)
    }

    /// Marque vues les saisons de cette série qui sont sur Plex ; celles qui
    /// n'y sont pas encore restent demandées. Sans effet si aucune saison n'est
    /// connue sur Plex. Mis en file et rendu aussitôt, comme
    /// [`Watchlist::add`].
    pub async fn mark_seasons_seen(
        &self,
        tmdb_id: u64,
    ) -> Result<WatchlistSnapshot, WatchlistError> {
        let store = self.store_for_user().await?;
        let known = store
            .view(None)
            .into_iter()
            .find(|item| item.media_type == MediaType::Tv && item.tmdb_id == tmdb_id);
        if let Some(item) = known {
            let on_plex = item.season_progress.map(|p| p.on_plex).unwrap_or_default();
            if !on_plex.is_empty() {
                store.queue(&Change {
                    media_type: MediaType::Tv,
                    tmdb_id,
                    action: Action::Put(Draft {
                        title: item.title,
                        year: item.year,
                        poster_url: item.poster_url,
                        seasons: item.seasons,
                        watched: false,
                        seen_seasons: Some(on_plex),
                    }),
                })?;
            }
        }
        Ok(self.local_snapshot(store).await)
    }

    /// Retire le titre, aussitôt de la liste. La demande disparaît du serveur,
    /// à la synchronisation, si personne d'autre ne l'attend et qu'elle n'est
    /// pas encore lancée (règle du serveur).
    pub async fn remove(
        &self,
        media_type: MediaType,
        tmdb_id: u64,
    ) -> Result<WatchlistSnapshot, WatchlistError> {
        let store = self.store_for_user().await?;
        store.queue(&Change {
            media_type,
            tmdb_id,
            action: Action::Delete,
        })?;
        Ok(self.local_snapshot(store).await)
    }
}

impl Watchlist {
    /// État montré d'un ajout pas encore reçu par le serveur : « demandé » en
    /// mode Plex, aucun pour un compte libre.
    async fn new_entry_status(&self) -> Option<RequestStatus> {
        let profile = self.account.current_user().await?;
        profile.plex_mode.then_some(RequestStatus::Requested)
    }

    /// Copie locale, ouverte au premier besoin : le fichier, sinon la mémoire.
    async fn store(&self) -> Option<&Store> {
        self.store
            .get_or_init(|| async {
                self.store_path
                    .as_deref()
                    .and_then(Store::open)
                    .or_else(|| Store::open(":memory:"))
            })
            .await
            .as_ref()
    }

    /// Copie locale du compte connecté ; vidée si elle était à un autre compte.
    async fn store_for_user(&self) -> Result<&Store, WatchlistError> {
        let user_id = self
            .account
            .user_id()
            .await
            .ok_or(WatchlistError::SignedOut)?;
        let store = self.store().await.ok_or(WatchlistError::Internal)?;
        store.bind_user(&user_id)?;
        Ok(store)
    }

    /// La copie locale avec ses changements en attente, sans réseau.
    async fn local_snapshot(&self, store: &Store) -> WatchlistSnapshot {
        WatchlistSnapshot {
            items: store.view(self.new_entry_status().await),
            offline: self.offline.load(Ordering::Relaxed),
            rejected: false,
        }
    }

    /// Vide la file dans l'ordre, puis relit la liste du serveur.
    ///
    /// - Réseau, service ou serveur en échec : arrêt, la file reste (`offline`).
    /// - Changement refusé par le Worker (titre inconnu, requête invalide) :
    ///   abandonné, pour ne pas bloquer la file.
    /// - Réponse imprévue (intermédiaire, limitation) : le changement reste en
    ///   file pour la prochaine fois, les suivants partent (`offline`).
    /// - Session expirée : [`WatchlistError::SignedOut`], la file reste.
    async fn sync(&self, store: &Store) -> Result<SyncOutcome, WatchlistError> {
        let _guard = self.sync_lock.lock().await;
        let mut rejected = false;
        let mut postponed = Vec::new();
        while let Some(change) = store.next_change(&postponed) {
            let target = format!(
                "{LIST_PATH}/{}/{}",
                change.change.media_type.wire(),
                change.change.tmdb_id
            );
            let result = match &change.change.action {
                Action::Put(draft) => {
                    let mut body =
                        serde_json::json!({ "seasons": draft.seasons, "watched": draft.watched });
                    if let (Some(seen), Some(fields)) = (&draft.seen_seasons, body.as_object_mut())
                    {
                        fields.insert("seen_seasons".to_owned(), serde_json::json!(seen));
                    }
                    self.account
                        .send_bytes(reqwest::Method::PUT, &target, Some(&body))
                        .await
                }
                Action::Delete => {
                    self.account
                        .send_bytes(reqwest::Method::DELETE, &target, None)
                        .await
                }
            };
            match result {
                Ok(body) => store.complete(&change, decode_put(&body)),
                Err(ApiFailure::SignedOut) => return Err(WatchlistError::SignedOut),
                Err(ApiFailure::NotFound | ApiFailure::Rejected) => {
                    store.drop_change(&change);
                    rejected = true;
                }
                Err(ApiFailure::Unexpected) => postponed.push(change.seq),
                Err(_) => {
                    return Ok(SyncOutcome {
                        offline: true,
                        rejected,
                    });
                }
            }
        }
        let offline = match self.account.get_bytes(LIST_WITH_WATCHED).await {
            Ok(body) => match decode_list(&body) {
                Some(items) => {
                    store.replace_items(&items);
                    false
                }
                None => true,
            },
            Err(ApiFailure::SignedOut) => return Err(WatchlistError::SignedOut),
            Err(_) => true,
        };
        Ok(SyncOutcome {
            offline: offline || !postponed.is_empty(),
            rejected,
        })
    }
}

struct SyncOutcome {
    offline: bool,
    /// Au moins un changement refusé par le serveur, abandonné.
    rejected: bool,
}

/// Saisons demandées, triées et sans doublon. Un film n'en a pas ; une liste
/// vide ou hors bornes est refusée.
fn normalize_seasons(
    media_type: MediaType,
    seasons: Option<Vec<u32>>,
) -> Result<Option<Vec<u32>>, WatchlistError> {
    match (media_type, seasons) {
        (MediaType::Movie, _) | (MediaType::Tv, None) => Ok(None),
        (MediaType::Tv, Some(mut list)) => {
            list.sort_unstable();
            list.dedup();
            if list.is_empty() || list.iter().any(|season| *season > MAX_SEASON) {
                return Err(WatchlistError::Rejected);
            }
            Ok(Some(list))
        }
    }
}

/// Entrée telle que le Worker la renvoie.
#[derive(Deserialize)]
struct WireItem {
    media_type: String,
    tmdb_id: u64,
    title: String,
    poster_path: Option<String>,
    year: Option<u32>,
    seasons: Option<Vec<u32>>,
    added_at: i64,
    status: String,
    refusal_reason: Option<String>,
    /// Absent d'un serveur antérieur : à voir.
    #[serde(default)]
    watched_at: Option<i64>,
    #[serde(default)]
    season_progress: Option<Value>,
}

impl WireItem {
    fn into_item(self) -> Option<WatchlistItem> {
        let title = self.title.trim();
        if title.is_empty() || !(1..=MAX_ID).contains(&self.tmdb_id) {
            return None;
        }
        Some(WatchlistItem {
            media_type: MediaType::from_wire(&self.media_type)?,
            tmdb_id: self.tmdb_id,
            title: title.to_owned(),
            year: self.year,
            poster_url: tmdb::list_poster_url(self.poster_path.as_deref()),
            seasons: self.seasons.filter(|list| !list.is_empty()),
            added_at: self.added_at,
            status: RequestStatus::from_wire(&self.status),
            refusal_reason: self
                .refusal_reason
                .map(|reason| reason.trim().to_owned())
                .filter(|reason| !reason.is_empty()),
            pending: false,
            watched_at: self.watched_at,
            season_progress: self.season_progress.and_then(SeasonProgress::from_wire),
        })
    }
}

/// Liste du Worker ; une entrée illisible est ignorée, un corps illisible
/// donne `None`.
fn decode_list(body: &[u8]) -> Option<Vec<WatchlistItem>> {
    #[derive(Deserialize)]
    struct Envelope {
        items: Vec<Value>,
    }
    let envelope: Envelope = serde_json::from_slice(body).ok()?;
    Some(
        envelope
            .items
            .into_iter()
            .filter_map(|value| serde_json::from_value::<WireItem>(value).ok())
            .filter_map(WireItem::into_item)
            .collect(),
    )
}

/// Entrée renvoyée par un `PUT` ; `None` si elle est illisible (la relecture
/// de la liste corrigera).
fn decode_put(body: &[u8]) -> Option<WatchlistItem> {
    #[derive(Deserialize)]
    struct Envelope {
        item: WireItem,
    }
    serde_json::from_slice::<Envelope>(body)
        .ok()
        .and_then(|envelope| envelope.item.into_item())
}

/// Ce que l'app sait d'un titre ajouté avant que le serveur réponde.
#[derive(Debug, Clone, PartialEq, Eq)]
struct Draft {
    title: String,
    year: Option<u32>,
    poster_url: Option<String>,
    seasons: Option<Vec<u32>>,
    /// « Vu » ; faux : à voir.
    watched: bool,
    /// Saisons que la personne vient de marquer vues ; la suite reste demandée.
    seen_seasons: Option<Vec<u32>>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
enum Action {
    Put(Draft),
    Delete,
}

#[derive(Debug, Clone, PartialEq, Eq)]
struct Change {
    media_type: MediaType,
    tmdb_id: u64,
    action: Action,
}

/// Changement lu dans la file, avec son rang et sa date.
struct Queued {
    seq: i64,
    queued_at: i64,
    change: Change,
}

/// Copie locale : la liste du serveur (`items`), la file des changements
/// (`pending`, un seul par titre) et le compte propriétaire (`meta`).
struct Store {
    connection: Mutex<Connection>,
}

const SCHEMA: &str = "
CREATE TABLE IF NOT EXISTS meta (
    key TEXT PRIMARY KEY NOT NULL,
    value TEXT NOT NULL
) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS items (
    media_type TEXT NOT NULL,
    tmdb_id INTEGER NOT NULL,
    title TEXT NOT NULL,
    year INTEGER,
    poster_url TEXT,
    seasons TEXT,
    added_at INTEGER NOT NULL,
    status TEXT NOT NULL,
    refusal_reason TEXT,
    watched_at INTEGER,
    season_progress TEXT,
    PRIMARY KEY (media_type, tmdb_id)
) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS pending (
    seq INTEGER PRIMARY KEY AUTOINCREMENT,
    media_type TEXT NOT NULL,
    tmdb_id INTEGER NOT NULL,
    action TEXT NOT NULL CHECK (action IN ('put', 'delete')),
    title TEXT,
    year INTEGER,
    poster_url TEXT,
    seasons TEXT,
    queued_at INTEGER NOT NULL,
    watched INTEGER NOT NULL DEFAULT 0,
    seen_seasons TEXT,
    UNIQUE (media_type, tmdb_id)
);";

/// Colonnes ajoutées après la création des tables (« Vu », v0.24.0 ; détail
/// par saison et saisons vues, v0.36.0) : une copie plus ancienne les reçoit à l'ouverture.
const ADDED_COLUMNS: [(&str, &str, &str); 4] = [
    ("items", "watched_at", "INTEGER"),
    ("items", "season_progress", "TEXT"),
    ("pending", "watched", "INTEGER NOT NULL DEFAULT 0"),
    ("pending", "seen_seasons", "TEXT"),
];

/// Ajoute à une copie plus ancienne les colonnes qui lui manquent.
fn add_missing_columns(connection: &Connection) -> Option<()> {
    for (table, column, definition) in ADDED_COLUMNS {
        let present: bool = connection
            .query_row(
                "SELECT EXISTS (SELECT 1 FROM pragma_table_info(?1) WHERE name = ?2)",
                params![table, column],
                |row| row.get(0),
            )
            .ok()?;
        if !present {
            connection
                .execute_batch(&format!(
                    "ALTER TABLE {table} ADD COLUMN {column} {definition}"
                ))
                .ok()?;
        }
    }
    Some(())
}

fn seasons_text(seasons: Option<&Vec<u32>>) -> Option<String> {
    seasons.and_then(|list| serde_json::to_string(list).ok())
}

fn seasons_of(raw: Option<String>) -> Option<Vec<u32>> {
    raw.and_then(|text| serde_json::from_str::<Vec<u32>>(&text).ok())
        .filter(|list| !list.is_empty())
}

fn to_i64(value: u64) -> i64 {
    i64::try_from(value).unwrap_or(i64::MAX)
}

impl Store {
    fn open(path: &str) -> Option<Self> {
        let connection = open_connection(path)?;
        connection.execute_batch(SCHEMA).ok()?;
        add_missing_columns(&connection)?;
        Some(Self {
            connection: Mutex::new(connection),
        })
    }

    fn lock(&self) -> Result<std::sync::MutexGuard<'_, Connection>, WatchlistError> {
        self.connection.lock().map_err(|_| WatchlistError::Internal)
    }

    /// Rattache la copie à ce compte ; elle est vidée si elle était à un autre.
    fn bind_user(&self, user_id: &str) -> Result<(), WatchlistError> {
        let mut connection = self.lock()?;
        let owner: Option<String> = connection
            .query_row("SELECT value FROM meta WHERE key = 'user_id'", [], |row| {
                row.get(0)
            })
            .optional()
            .map_err(|_| WatchlistError::Internal)?;
        if owner.as_deref() == Some(user_id) {
            return Ok(());
        }
        let transaction = connection
            .transaction()
            .map_err(|_| WatchlistError::Internal)?;
        transaction
            .execute_batch("DELETE FROM items; DELETE FROM pending;")
            .map_err(|_| WatchlistError::Internal)?;
        transaction
            .execute(
                "INSERT OR REPLACE INTO meta (key, value) VALUES ('user_id', ?1)",
                [user_id],
            )
            .map_err(|_| WatchlistError::Internal)?;
        transaction.commit().map_err(|_| WatchlistError::Internal)
    }

    /// Met le changement en file ; il remplace celui qui attendait pour ce titre.
    /// Des saisons marquées vues et pas encore envoyées suivent un autre
    /// changement de la série, sauf si elle passe en « Vu » en entier.
    fn queue(&self, change: &Change) -> Result<(), WatchlistError> {
        let connection = self.lock()?;
        let (action, draft) = match &change.action {
            Action::Put(draft) => ("put", Some(draft)),
            Action::Delete => ("delete", None),
        };
        connection
            .execute(
                "INSERT OR REPLACE INTO pending
                 (media_type, tmdb_id, action, title, year, poster_url, seasons, queued_at, watched,
                  seen_seasons)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9,
                  CASE WHEN ?3 = 'put' AND ?9 = 0 THEN COALESCE(?10,
                    (SELECT seen_seasons FROM pending WHERE media_type = ?1 AND tmdb_id = ?2)) END)",
                params![
                    change.media_type.wire(),
                    to_i64(change.tmdb_id),
                    action,
                    draft.map(|d| d.title.as_str()),
                    draft.and_then(|d| d.year),
                    draft.and_then(|d| d.poster_url.as_deref()),
                    seasons_text(draft.and_then(|d| d.seasons.as_ref())),
                    unix_now(),
                    draft.is_some_and(|d| d.watched),
                    seasons_text(draft.and_then(|d| d.seen_seasons.as_ref())),
                ],
            )
            .map(|_| ())
            .map_err(|_| WatchlistError::Internal)
    }

    /// Changements en file, les plus anciens d'abord ; une ligne illisible est
    /// ignorée.
    fn queued(&self) -> Vec<Queued> {
        let Ok(connection) = self.lock() else {
            return Vec::new();
        };
        let Ok(mut statement) = connection.prepare(
            "SELECT seq, queued_at, media_type, tmdb_id, action, title, year, poster_url, seasons, watched,
                seen_seasons
             FROM pending ORDER BY seq",
        ) else {
            return Vec::new();
        };
        let rows = statement.query_map([], |row| {
            Ok((
                row.get::<_, i64>(0)?,
                row.get::<_, i64>(1)?,
                row.get::<_, String>(2)?,
                row.get::<_, i64>(3)?,
                row.get::<_, String>(4)?,
                row.get::<_, Option<String>>(5)?,
                row.get::<_, Option<u32>>(6)?,
                row.get::<_, Option<String>>(7)?,
                row.get::<_, Option<String>>(8)?,
                row.get::<_, bool>(9)?,
                row.get::<_, Option<String>>(10)?,
            ))
        });
        let Ok(rows) = rows else {
            return Vec::new();
        };
        rows.filter_map(Result::ok)
            .filter_map(
                |(
                    seq,
                    queued_at,
                    media,
                    id,
                    action,
                    title,
                    year,
                    poster_url,
                    seasons,
                    watched,
                    seen,
                )| {
                    let action = match action.as_str() {
                        "put" => Action::Put(Draft {
                            title: title?,
                            year,
                            poster_url,
                            seasons: seasons_of(seasons),
                            watched,
                            seen_seasons: seasons_of(seen),
                        }),
                        "delete" => Action::Delete,
                        _ => return None,
                    };
                    Some(Queued {
                        seq,
                        queued_at,
                        change: Change {
                            media_type: MediaType::from_wire(&media)?,
                            tmdb_id: u64::try_from(id).ok()?,
                            action,
                        },
                    })
                },
            )
            .collect()
    }

    /// Plus ancien changement en file, hors ceux remis à plus tard (`postponed`).
    fn next_change(&self, postponed: &[i64]) -> Option<Queued> {
        self.queued()
            .into_iter()
            .find(|queued| !postponed.contains(&queued.seq))
    }

    /// Retire ce changement de la file, sauf s'il a été remplacé entre-temps.
    fn drop_change(&self, queued: &Queued) {
        if let Ok(connection) = self.lock() {
            let _ = connection.execute("DELETE FROM pending WHERE seq = ?1", [queued.seq]);
        }
    }

    /// Changement accepté par le serveur : retiré de la file, et appliqué à la
    /// copie de la liste (l'entrée renvoyée par un `PUT`, ou le retrait).
    fn complete(&self, queued: &Queued, item: Option<WatchlistItem>) {
        self.drop_change(queued);
        let Ok(connection) = self.lock() else {
            return;
        };
        let change = &queued.change;
        match (&change.action, item) {
            (Action::Put(_), Some(item)) => insert_item(&connection, &item),
            (Action::Put(_), None) => {}
            (Action::Delete, _) => {
                let _ = connection.execute(
                    "DELETE FROM items WHERE media_type = ?1 AND tmdb_id = ?2",
                    params![change.media_type.wire(), to_i64(change.tmdb_id)],
                );
            }
        }
    }

    /// Remplace la copie de la liste par celle du serveur.
    fn replace_items(&self, items: &[WatchlistItem]) {
        let Ok(mut connection) = self.lock() else {
            return;
        };
        let Ok(transaction) = connection.transaction() else {
            return;
        };
        if transaction.execute("DELETE FROM items", []).is_err() {
            return;
        }
        for item in items {
            insert_item(&transaction, item);
        }
        let _ = transaction.commit();
    }

    /// Liste du serveur, avec les changements en attente par-dessus : les
    /// titres à voir, le dernier ajouté d'abord, puis les « Déjà vus », le
    /// dernier vu d'abord. `new_status` : état montré d'un ajout encore en
    /// attente (pas encore connu du serveur).
    fn view(&self, new_status: Option<RequestStatus>) -> Vec<WatchlistItem> {
        let mut items: HashMap<(MediaType, u64), WatchlistItem> = self
            .server_items()
            .into_iter()
            .map(|item| ((item.media_type, item.tmdb_id), item))
            .collect();
        for queued in self.queued() {
            let key = (queued.change.media_type, queued.change.tmdb_id);
            match queued.change.action {
                Action::Delete => {
                    items.remove(&key);
                }
                Action::Put(draft) => {
                    let item = items.entry(key).or_insert_with(|| WatchlistItem {
                        media_type: key.0,
                        tmdb_id: key.1,
                        title: draft.title.clone(),
                        year: draft.year,
                        poster_url: draft.poster_url.clone(),
                        seasons: None,
                        added_at: queued.queued_at,
                        status: new_status,
                        refusal_reason: None,
                        pending: true,
                        watched_at: None,
                        season_progress: None,
                    });
                    // Le détail connu vaut pour les saisons d'avant le changement.
                    item.season_progress = None;
                    item.seasons = draft.seasons;
                    item.pending = true;
                    // Déjà vu : la date connue reste ; sinon, celle du changement.
                    item.watched_at = draft
                        .watched
                        .then(|| item.watched_at.unwrap_or(queued.queued_at));
                    // Vu : plus de demande. À voir : en mode Plex, la demande est
                    // (re)faite, comme pour tout ajout.
                    item.status = if draft.watched {
                        None
                    } else {
                        item.status.or(new_status)
                    };
                }
            }
        }
        let mut list: Vec<WatchlistItem> = items.into_values().collect();
        list.sort_by(|a, b| {
            a.watched_at
                .is_some()
                .cmp(&b.watched_at.is_some())
                .then(b.watched_at.cmp(&a.watched_at))
                .then(b.added_at.cmp(&a.added_at))
                .then(a.tmdb_id.cmp(&b.tmdb_id))
        });
        list
    }

    fn server_items(&self) -> Vec<WatchlistItem> {
        let Ok(connection) = self.lock() else {
            return Vec::new();
        };
        let Ok(mut statement) = connection.prepare(
            "SELECT media_type, tmdb_id, title, year, poster_url, seasons, added_at, status, refusal_reason,
                watched_at, season_progress
             FROM items",
        ) else {
            return Vec::new();
        };
        let rows = statement.query_map([], |row| {
            Ok((
                row.get::<_, String>(0)?,
                row.get::<_, i64>(1)?,
                row.get::<_, String>(2)?,
                row.get::<_, Option<u32>>(3)?,
                row.get::<_, Option<String>>(4)?,
                row.get::<_, Option<String>>(5)?,
                row.get::<_, i64>(6)?,
                row.get::<_, String>(7)?,
                row.get::<_, Option<String>>(8)?,
                row.get::<_, Option<i64>>(9)?,
                row.get::<_, Option<String>>(10)?,
            ))
        });
        let Ok(rows) = rows else {
            return Vec::new();
        };
        rows.filter_map(Result::ok)
            .filter_map(
                |(
                    media,
                    id,
                    title,
                    year,
                    poster_url,
                    seasons,
                    added_at,
                    status,
                    reason,
                    watched_at,
                    progress,
                )| {
                    Some(WatchlistItem {
                        media_type: MediaType::from_wire(&media)?,
                        tmdb_id: u64::try_from(id).ok()?,
                        title,
                        year,
                        poster_url,
                        seasons: seasons_of(seasons),
                        added_at,
                        status: RequestStatus::from_wire(&status),
                        refusal_reason: reason,
                        pending: false,
                        watched_at,
                        season_progress: progress
                            .and_then(|text| serde_json::from_str(&text).ok())
                            .and_then(SeasonProgress::from_wire),
                    })
                },
            )
            .collect()
    }
}

fn insert_item(connection: &Connection, item: &WatchlistItem) {
    let _ = connection.execute(
        "INSERT OR REPLACE INTO items
         (media_type, tmdb_id, title, year, poster_url, seasons, added_at, status, refusal_reason, watched_at,
          season_progress)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)",
        params![
            item.media_type.wire(),
            to_i64(item.tmdb_id),
            item.title,
            item.year,
            item.poster_url,
            seasons_text(item.seasons.as_ref()),
            item.added_at,
            status_wire(item.status),
            item.refusal_reason,
            item.watched_at,
            item.season_progress.as_ref().and_then(SeasonProgress::to_text),
        ],
    );
}

#[cfg(test)]
mod tests {
    use super::*;

    fn draft(title: &str, seasons: Option<Vec<u32>>) -> Action {
        Action::Put(Draft {
            title: title.into(),
            year: Some(1999),
            poster_url: None,
            seasons,
            watched: false,
            seen_seasons: None,
        })
    }

    fn change(media_type: MediaType, tmdb_id: u64, action: Action) -> Change {
        Change {
            media_type,
            tmdb_id,
            action,
        }
    }

    fn server(tmdb_id: u64, added_at: i64, status: RequestStatus) -> WatchlistItem {
        WatchlistItem {
            media_type: MediaType::Movie,
            tmdb_id,
            title: format!("Film {tmdb_id}"),
            year: None,
            poster_url: None,
            seasons: None,
            added_at,
            status: Some(status),
            refusal_reason: None,
            pending: false,
            watched_at: None,
            season_progress: None,
        }
    }

    fn store() -> Store {
        let store = Store::open(":memory:").unwrap();
        store.bind_user("u1").unwrap();
        store
    }

    #[test]
    fn season_progress_is_read_kept_and_dropped_with_a_local_change() {
        let store = Store::open(":memory:").unwrap();
        let items = decode_list(
            r#"{"items":[
            {"media_type":"tv","tmdb_id":1,"title":"Une","poster_path":null,"year":null,
             "seasons":[1,2],"added_at":30,"status":"in_progress","refusal_reason":null,
             "season_progress":{"on_plex":[],"downloading":[1],"waiting":[],"airing":[2],"announced":[]}},
            {"media_type":"tv","tmdb_id":2,"title":"Deux","poster_path":null,"year":null,
             "seasons":[1,2],"added_at":20,"status":"in_progress","refusal_reason":null,
             "season_progress":{"on_plex":[1],"announced":[2]}},
            {"media_type":"tv","tmdb_id":3,"title":"Trois","poster_path":null,"year":null,
             "seasons":[1],"added_at":10,"status":"in_progress","refusal_reason":null,
             "season_progress":"illisible"}
        ]}"#
            .as_bytes(),
        )
        .unwrap();
        store.replace_items(&items);
        let view = store.view(None);
        let first = view[0].season_progress.as_ref().unwrap();
        assert_eq!((&first.downloading, &first.airing), (&vec![1], &vec![2]));
        let second = view[1].season_progress.as_ref().unwrap();
        assert_eq!((&second.on_plex, &second.announced), (&vec![1], &vec![2]));
        // Détail illisible : l'entrée reste, sans détail.
        assert_eq!(view[2].season_progress, None);

        store
            .queue(&Change {
                media_type: MediaType::Tv,
                tmdb_id: 1,
                action: draft("Une", Some(vec![1])),
            })
            .unwrap();
        assert_eq!(store.view(None)[0].season_progress, None);
    }

    #[test]
    fn seasons_are_sorted_deduplicated_and_ignored_for_movies() {
        assert_eq!(
            normalize_seasons(MediaType::Tv, Some(vec![3, 1, 3])).unwrap(),
            Some(vec![1, 3])
        );
        assert_eq!(normalize_seasons(MediaType::Tv, None).unwrap(), None);
        assert_eq!(
            normalize_seasons(MediaType::Movie, Some(vec![1])).unwrap(),
            None
        );
        assert!(normalize_seasons(MediaType::Tv, Some(vec![])).is_err());
        assert!(normalize_seasons(MediaType::Tv, Some(vec![100])).is_err());
    }

    #[test]
    fn unknown_statuses_read_as_requested() {
        for status in [
            RequestStatus::Requested,
            RequestStatus::InProgress,
            RequestStatus::Available,
            RequestStatus::Refused,
        ] {
            assert_eq!(RequestStatus::from_wire(status.wire()), Some(status));
        }
        assert_eq!(
            RequestStatus::from_wire("archived"),
            Some(RequestStatus::Requested)
        );
    }

    #[test]
    fn a_personal_entry_has_no_request() {
        assert_eq!(RequestStatus::from_wire("saved"), None);
        assert_eq!(status_wire(None), "saved");
        let body = br#"{"items":[
            {"media_type":"movie","tmdb_id":603,"title":"Matrix","poster_path":null,"year":1999,
             "seasons":null,"added_at":10,"status":"saved","refusal_reason":null}
        ]}"#;
        let items = decode_list(body).unwrap();
        assert_eq!(items[0].status, None);
        // La copie locale garde l'absence de demande.
        let store = store();
        store.replace_items(&items);
        assert_eq!(store.view(None)[0].status, None);
    }

    #[test]
    fn a_queued_add_shows_the_status_of_the_account_mode() {
        let store = store();
        store
            .queue(&change(MediaType::Movie, 7, draft("Film 7", None)))
            .unwrap();
        assert_eq!(store.view(None)[0].status, None);
        assert_eq!(
            store.view(Some(RequestStatus::Requested))[0].status,
            Some(RequestStatus::Requested)
        );
    }

    #[test]
    fn a_list_reads_the_watched_date_and_defaults_to_unwatched() {
        let body = br#"{"items":[
            {"media_type":"movie","tmdb_id":603,"title":"Matrix","poster_path":null,"year":1999,
             "seasons":null,"added_at":10,"status":"saved","refusal_reason":null,"watched_at":50},
            {"media_type":"movie","tmdb_id":604,"title":"Reloaded","poster_path":null,"year":2003,
             "seasons":null,"added_at":20,"status":"saved","refusal_reason":null}
        ]}"#;
        let items = decode_list(body).unwrap();
        assert_eq!(items[0].watched_at, Some(50));
        assert_eq!(items[1].watched_at, None);
        // La copie locale garde la date, et met les « Déjà vus » après les titres à voir.
        let store = store();
        store.replace_items(&items);
        let view = store.view(None);
        assert_eq!(
            view.iter()
                .map(|i| (i.tmdb_id, i.watched_at))
                .collect::<Vec<_>>(),
            vec![(604, None), (603, Some(50))]
        );
    }

    #[test]
    fn a_pending_watched_change_keeps_the_known_date() {
        let store = store();
        let mut seen = server(1, 100, RequestStatus::Requested);
        seen.status = None;
        seen.watched_at = Some(150);
        store.replace_items(&[seen, server(2, 200, RequestStatus::Requested)]);
        let watched = |tmdb_id: u64, watched: bool| {
            change(
                MediaType::Movie,
                tmdb_id,
                Action::Put(Draft {
                    title: format!("Film {tmdb_id}"),
                    year: None,
                    poster_url: None,
                    seasons: None,
                    watched,
                    seen_seasons: None,
                }),
            )
        };
        store.queue(&watched(1, true)).unwrap();
        store.queue(&watched(2, true)).unwrap();
        let view = store.view(None);
        // Le 2, vu à l'instant, passe devant le 1, vu plus tôt (date gardée).
        assert_eq!(
            view.iter()
                .map(|i| (i.tmdb_id, i.watched_at.is_some()))
                .collect::<Vec<_>>(),
            vec![(2, true), (1, true)]
        );
        assert_eq!(view[1].watched_at, Some(150));
        store.queue(&watched(1, false)).unwrap();
        assert_eq!(store.view(None)[0].tmdb_id, 1);
        assert_eq!(store.view(None)[0].watched_at, None);
    }

    #[test]
    fn an_older_copy_gets_the_new_columns() {
        let path = std::env::temp_dir().join(format!(
            "heywatchlist-watchlist-ancienne-{}-{}.sqlite",
            std::process::id(),
            unix_now()
        ));
        let path = path.to_str().unwrap().to_owned();
        {
            // Tables telles que la v0.23 les créait, avec un changement en file.
            let connection = Connection::open(&path).unwrap();
            connection
                .execute_batch(
                    "CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) WITHOUT ROWID;
                     INSERT INTO meta VALUES ('user_id', 'u1');
                     CREATE TABLE items (media_type TEXT NOT NULL, tmdb_id INTEGER NOT NULL,
                       title TEXT NOT NULL, year INTEGER, poster_url TEXT, seasons TEXT,
                       added_at INTEGER NOT NULL, status TEXT NOT NULL, refusal_reason TEXT,
                       PRIMARY KEY (media_type, tmdb_id)) WITHOUT ROWID;
                     CREATE TABLE pending (seq INTEGER PRIMARY KEY AUTOINCREMENT,
                       media_type TEXT NOT NULL, tmdb_id INTEGER NOT NULL,
                       action TEXT NOT NULL CHECK (action IN ('put', 'delete')), title TEXT,
                       year INTEGER, poster_url TEXT, seasons TEXT, queued_at INTEGER NOT NULL,
                       UNIQUE (media_type, tmdb_id));
                     INSERT INTO items VALUES ('movie', 1, 'Film 1', NULL, NULL, NULL, 100, 'saved', NULL);
                     INSERT INTO pending (media_type, tmdb_id, action, title, queued_at)
                       VALUES ('movie', 2, 'put', 'Film 2', 200);",
                )
                .unwrap();
        }
        let store = Store::open(&path).unwrap();
        store.bind_user("u1").unwrap();
        let view = store.view(None);
        assert_eq!(
            view.iter()
                .map(|i| (i.tmdb_id, i.watched_at))
                .collect::<Vec<_>>(),
            vec![(2, None), (1, None)]
        );
        store
            .queue(&change(MediaType::Movie, 3, draft("Film 3", None)))
            .unwrap();
        assert_eq!(store.view(None).len(), 3);
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn a_list_skips_unreadable_entries() {
        let body = br#"{"items":[
            {"media_type":"movie","tmdb_id":603,"title":"Matrix","poster_path":"/m.jpg","year":1999,
             "seasons":null,"added_at":10,"status":"in_progress","refusal_reason":null},
            {"media_type":"book","tmdb_id":1,"title":"Livre","poster_path":null,"year":null,
             "seasons":null,"added_at":10,"status":"requested","refusal_reason":null},
            {"media_type":"tv","tmdb_id":2,"title":"  ","poster_path":null,"year":null,
             "seasons":null,"added_at":10,"status":"requested","refusal_reason":null},
            {"media_type":"tv","tmdb_id":"3"},
            {"media_type":"tv","tmdb_id":4,"title":"Serie","poster_path":"../x","year":null,
             "seasons":[],"added_at":5,"status":"refused","refusal_reason":"  "}
        ]}"#;
        let items = decode_list(body).unwrap();
        assert_eq!(items.len(), 2);
        assert_eq!(
            items[0].poster_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w342/m.jpg")
        );
        assert_eq!(items[0].status, Some(RequestStatus::InProgress));
        assert_eq!(items[1].poster_url, None);
        assert_eq!(items[1].seasons, None);
        assert_eq!(items[1].refusal_reason, None);
        assert!(decode_list(b"[]").is_none());
        assert!(decode_list(b"pas du json").is_none());
    }

    #[test]
    fn the_view_lays_pending_changes_over_the_server_list() {
        let store = store();
        store.replace_items(&[
            server(1, 100, RequestStatus::Available),
            server(2, 200, RequestStatus::Requested),
        ]);
        store
            .queue(&change(MediaType::Movie, 2, Action::Delete))
            .unwrap();
        store
            .queue(&change(MediaType::Tv, 3, draft("Série", Some(vec![1]))))
            .unwrap();
        let view = store.view(Some(RequestStatus::Requested));
        assert_eq!(view.len(), 2);
        // L'ajout en attente est daté de maintenant : en tête.
        assert_eq!((view[0].tmdb_id, view[0].pending), (3, true));
        assert_eq!(view[0].status, Some(RequestStatus::Requested));
        assert_eq!(view[0].seasons, Some(vec![1]));
        assert_eq!((view[1].tmdb_id, view[1].pending), (1, false));
    }

    #[test]
    fn a_pending_change_keeps_the_known_request_status() {
        let store = store();
        store.replace_items(&[server(1, 100, RequestStatus::InProgress)]);
        store
            .queue(&change(MediaType::Movie, 1, draft("Film 1", None)))
            .unwrap();
        let view = store.view(Some(RequestStatus::Requested));
        assert_eq!(view[0].status, Some(RequestStatus::InProgress));
        assert_eq!(view[0].added_at, 100);
        assert!(view[0].pending);
    }

    #[test]
    fn the_last_change_of_a_title_replaces_the_previous_one() {
        let store = store();
        store
            .queue(&change(MediaType::Movie, 1, draft("Film", None)))
            .unwrap();
        store
            .queue(&change(MediaType::Movie, 2, draft("Autre", None)))
            .unwrap();
        store
            .queue(&change(MediaType::Movie, 1, Action::Delete))
            .unwrap();
        let queued = store.queued();
        assert_eq!(queued.len(), 2);
        // Le remplaçant prend sa place en fin de file.
        assert_eq!(queued[0].change.tmdb_id, 2);
        assert_eq!(queued[1].change.action, Action::Delete);
        assert!(
            store
                .view(Some(RequestStatus::Requested))
                .iter()
                .all(|item| item.tmdb_id != 1)
        );
    }

    #[test]
    fn a_change_replaced_meanwhile_stays_queued() {
        let store = store();
        store
            .queue(&change(MediaType::Movie, 1, draft("Film", None)))
            .unwrap();
        let sent = store.next_change(&[]).unwrap();
        store
            .queue(&change(MediaType::Movie, 1, Action::Delete))
            .unwrap();
        store.complete(&sent, Some(server(1, 50, RequestStatus::Requested)));
        let queued = store.queued();
        assert_eq!(queued.len(), 1);
        assert_eq!(queued[0].change.action, Action::Delete);
        assert!(store.view(Some(RequestStatus::Requested)).is_empty());
    }

    #[test]
    fn another_account_starts_from_an_empty_copy() {
        let store = store();
        store.replace_items(&[server(1, 100, RequestStatus::Requested)]);
        store
            .queue(&change(MediaType::Movie, 2, draft("Film", None)))
            .unwrap();
        store.bind_user("u1").unwrap();
        assert_eq!(store.view(Some(RequestStatus::Requested)).len(), 2);
        store.bind_user("u2").unwrap();
        assert!(store.view(Some(RequestStatus::Requested)).is_empty());
        assert!(store.queued().is_empty());
    }

    #[test]
    fn the_copy_survives_a_restart() {
        let path = std::env::temp_dir().join(format!(
            "heywatchlist-watchlist-{}-{}.sqlite",
            std::process::id(),
            unix_now()
        ));
        let path = path.to_str().unwrap().to_owned();
        {
            let store = Store::open(&path).unwrap();
            store.bind_user("u1").unwrap();
            store
                .queue(&change(MediaType::Tv, 7, draft("Série", Some(vec![2]))))
                .unwrap();
        }
        let store = Store::open(&path).unwrap();
        store.bind_user("u1").unwrap();
        assert_eq!(
            store.view(Some(RequestStatus::Requested))[0].seasons,
            Some(vec![2])
        );
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn an_unusable_path_gives_no_store() {
        assert!(Store::open("").is_none());
        assert!(Store::open("/inexistant/dossier/watchlist.sqlite").is_none());
    }
}
