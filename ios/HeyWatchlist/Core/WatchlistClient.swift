import Foundation

// Types de domaine de la watchlist. Ceux du cœur (WatchlistItem,
// RequestStatus, SeasonProgress…) ne sont connus que de `LiveWatchlistClient`.

/// État d'une demande, partagé par toutes les personnes qui l'attendent.
enum RequestState: Equatable, Sendable {
    case requested
    case inProgress
    case available
    case refused
}

/// Où en est chaque saison voulue d'une série, quand elles n'en sont pas toutes au même point.
struct SeasonStates: Equatable, Sendable {
    var onPlex: [Int] = []
    /// Parmi `onPlex` : déjà vues par cette personne.
    var seen: [Int] = []
    /// Envoyées, pas encore sur Plex.
    var downloading: [Int] = []
    /// Sorties en entier, pas encore envoyées.
    var waiting: [Int] = []
    /// Diffusion pas finie.
    var airing: [Int] = []
    /// Aucun épisode diffusé.
    var announced: [Int] = []
}

/// Un titre de la watchlist et l'état de sa demande (aucun pour un compte libre).
/// Le cœur range les titres à voir d'abord, puis les « Déjà vus ».
struct WatchlistEntry: Identifiable, Equatable, Sendable {
    let ref: TitleRef
    let name: String
    let year: Int?
    let posterURL: URL?
    /// Série : saisons demandées ; `nil` : film ou série entière.
    let seasons: [Int]?
    let addedAt: Date
    /// `nil` : pas de demande (watchlist personnelle d'un compte libre).
    let state: RequestState?
    /// Motif d'un refus, écrit par l'administrateur.
    let refusalReason: String?
    /// Changement fait sur ce téléphone, pas encore reçu par le serveur.
    var pending: Bool
    /// Compte libre : marqué « Vu » à cette date ; `nil` : à voir.
    var watchedAt: Date? = nil
    /// Série demandée : détail par saison ; `nil` : l'état suffit.
    var seasonStates: SeasonStates? = nil

    var id: TitleRef { ref }
    /// Dans les « Déjà vus ».
    var watched: Bool { watchedAt != nil }

    /// Le titre tel que la fiche l'attend ; elle complète le reste en se chargeant.
    var title: Title {
        Title(
            ref: ref, name: name, year: year, overview: "", posterURL: posterURL,
            backdropURL: nil, rating: 0, voteCount: 0
        )
    }
}

/// La watchlist après un changement local ou une synchronisation. `offline` :
/// le serveur n'a pas répondu à la dernière synchronisation, les changements
/// attendent dans la file du cœur. `rejected` : le serveur a refusé un
/// changement, abandonné et déjà retiré de `entries` (synchronisation seulement).
struct WatchlistSync: Equatable, Sendable {
    let entries: [WatchlistEntry]
    let offline: Bool
    var rejected = false
}

/// Échec d'une opération sur la watchlist. Le réseau n'en est jamais un : le
/// cœur garde les changements en attente.
enum WatchlistFailure: Error, Equatable, Sendable, CaseIterable {
    case signedOut
    /// Le serveur refuse ce titre ou ces saisons.
    case rejected
    case notConfigured
    case unexpected

    init(_ error: any Error) {
        if let failure = error as? WatchlistFailure {
            self = failure
            return
        }
        switch error as? WatchlistError {
        case .SignedOut?: self = .signedOut
        case .Rejected?: self = .rejected
        case .Internal?, nil: self = .unexpected
        }
    }

    var message: LocalizedStringResource {
        switch self {
        case .signedOut: "catalog.error.signedOut"
        case .rejected: "watchlist.error.rejected"
        case .notConfigured: "catalog.error.notConfigured"
        case .unexpected: "watchlist.error.unexpected"
        }
    }
}

/// Seul point d'entrée de l'interface vers la watchlist gérée par le cœur.
/// Chaque erreur levée est une `WatchlistFailure`.
protocol WatchlistClient: Sendable {
    /// Watchlist connue sur le téléphone, sans réseau.
    func entries() async throws -> [WatchlistEntry]
    /// Envoie les changements en attente et relit la watchlist du serveur : le
    /// seul appel qui touche au réseau.
    func refresh() async throws -> WatchlistSync
    /// Les changements suivants s'écrivent dans la copie locale et
    /// rendent la liste aussitôt, sans réseau ; `refresh` les envoie.
    ///
    /// `seasons` : `nil` pour un film ou une série entière.
    func add(_ title: Title, seasons: [Int]?) async throws -> WatchlistSync
    func remove(_ ref: TitleRef) async throws -> WatchlistSync
    /// Compte libre : marque le titre « Vu » (ajouté s'il n'y était pas), ou le remet à voir.
    func setWatched(_ title: Title, watched: Bool) async throws -> WatchlistSync
    /// Marque vues les saisons de cette série qui sont sur Plex ; la suite reste demandée.
    func markSeasonsSeen(_ ref: TitleRef) async throws -> WatchlistSync
}
