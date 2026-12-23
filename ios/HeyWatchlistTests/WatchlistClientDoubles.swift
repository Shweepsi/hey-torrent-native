import Foundation

@testable import HeyWatchlist

extension WatchlistEntry {
    static func sample(
        _ id: Int,
        kind: TitleKind = .movie,
        state: RequestState? = .requested,
        seasons: [Int]? = nil,
        pending: Bool = false,
        refusalReason: String? = nil,
        watchedAt: Date? = nil,
        seasonStates: SeasonStates? = nil
    ) -> WatchlistEntry {
        WatchlistEntry(
            ref: TitleRef(kind: kind, id: id),
            name: "Titre \(id)",
            year: 2020,
            posterURL: nil,
            seasons: seasons,
            addedAt: Date(timeIntervalSince1970: 1_800_000_000),
            state: state,
            refusalReason: refusalReason,
            pending: pending,
            watchedAt: watchedAt,
            seasonStates: seasonStates
        )
    }
}

/// Doublure de la watchlist, comme le cœur : une liste en mémoire dont `add`,
/// `remove` et `setWatched` écrivent sans réseau (entrée en attente) et que
/// `refresh` « envoie » (plus en attente). `failure` fait échouer l'opération
/// suivante ; `offline` : le serveur ne répond pas, les changements attendent ;
/// `rejectOnSync` : le serveur refuse les changements en attente à la prochaine
/// synchronisation.
actor FakeWatchlistClient: WatchlistClient {
    private(set) var stored: [WatchlistEntry] = []
    private(set) var calls: [String] = []
    private var offline = false
    private var rejectOnSync = false
    private var failure: WatchlistFailure?

    func set(stored: [WatchlistEntry]) { self.stored = stored }
    func set(offline: Bool) { self.offline = offline }
    func set(rejectOnSync: Bool) { self.rejectOnSync = rejectOnSync }
    func fail(next failure: WatchlistFailure) { self.failure = failure }

    private func failIfAsked() throws {
        if let failure {
            self.failure = nil
            throw failure
        }
    }

    private func sync(rejected: Bool = false) -> WatchlistSync {
        WatchlistSync(entries: stored, offline: offline, rejected: rejected)
    }

    func entries() async throws -> [WatchlistEntry] {
        calls.append("entries")
        return stored
    }

    func refresh() async throws -> WatchlistSync {
        calls.append("refresh")
        try failIfAsked()
        if rejectOnSync {
            rejectOnSync = false
            stored.removeAll { $0.pending }
            return sync(rejected: true)
        }
        if !offline {
            for index in stored.indices { stored[index].pending = false }
        }
        return sync()
    }

    func add(_ title: Title, seasons: [Int]?) async throws -> WatchlistSync {
        calls.append("add \(title.ref.id) \(seasons.map { "\($0)" } ?? "entière")")
        try failIfAsked()
        stored.removeAll { $0.ref == title.ref }
        stored.insert(.sample(title.ref.id, kind: title.kind, seasons: seasons, pending: true), at: 0)
        return sync()
    }

    func remove(_ ref: TitleRef) async throws -> WatchlistSync {
        calls.append("remove \(ref.id)")
        try failIfAsked()
        stored.removeAll { $0.ref == ref }
        return sync()
    }

    func setWatched(_ title: Title, watched: Bool) async throws -> WatchlistSync {
        calls.append("watched \(title.ref.id) \(watched)")
        try failIfAsked()
        var entry = stored.first { $0.ref == title.ref } ?? .sample(title.ref.id, kind: title.kind)
        stored.removeAll { $0.ref == title.ref }
        entry.watchedAt = watched ? Date(timeIntervalSince1970: 1_800_000_100) : nil
        entry.pending = true
        stored.append(entry)
        return sync()
    }

    func markSeasonsSeen(_ ref: TitleRef) async throws -> WatchlistSync {
        calls.append("seen \(ref.id)")
        try failIfAsked()
        for index in stored.indices where stored[index].ref == ref {
            stored[index].seasonStates?.seen = stored[index].seasonStates?.onPlex ?? []
        }
        return sync()
    }
}
