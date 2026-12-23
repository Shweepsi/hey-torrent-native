import Foundation
import Observation

/// Watchlist de l'utilisateur, partagée par l'onglet Watchlist et les fiches :
/// un ajout se voit partout. Un ajout, un retrait ou un « Vu » s'écrit d'abord
/// dans la copie locale du cœur et s'affiche aussitôt ; l'envoi au serveur suit,
/// sans rien bloquer. Le réseau n'est jamais un échec : le cœur met les
/// changements en attente et `offline` passe à vrai ; un refus du serveur
/// retire le titre et affiche un message.
@MainActor
@Observable
final class WatchlistModel {
    private(set) var entries: [WatchlistEntry] = []
    /// La copie locale a été lue au moins une fois.
    private(set) var loaded = false
    /// Un envoi est en cours.
    private(set) var refreshing = false
    private(set) var offline = false
    /// Titres dont un changement part.
    private(set) var busy: Set<TitleRef> = []
    /// Échec à montrer une fois, puis remis à `nil` par la vue.
    var message: WatchlistFailure?
    /// Compte associé (mode Plex), lu dans le profil : la watchlist fait des
    /// demandes. Faux, par défaut : compte libre, les textes parlent d'ajout et
    /// non de demande. Les onglets sont recréés quand le mode change.
    let plexMode: Bool

    private let client: any WatchlistClient
    /// Un changement fait pendant un envoi en demande un autre.
    private var syncAgain = false

    init(client: any WatchlistClient, plexMode: Bool = false) {
        self.client = client
        self.plexMode = plexMode
    }

    func entry(for ref: TitleRef) -> WatchlistEntry? {
        entries.first { $0.ref == ref }
    }

    /// Les titres marqués « Vu » : Découvrir ne les propose pas (la recherche les garde).
    var seenRefs: Set<TitleRef> {
        Set(entries.lazy.filter(\.watched).map(\.ref))
    }

    /// À l'arrivée sur les onglets : la copie locale tout de suite, puis la synchronisation.
    func open() async {
        await finishingEvenIfCancelled {
            if let local = await self.attempt({ try await self.client.entries() }) {
                self.entries = local
            }
            self.loaded = true
            await self.synchronize()
        }
    }

    /// Tirer pour rafraîchir.
    func refresh() async {
        await finishingEvenIfCancelled { await self.synchronize() }
    }

    /// `seasons` : `nil` pour un film ou une série entière.
    func add(_ title: Title, seasons: [Int]?) async {
        await change(title.ref) { try await self.client.add(title, seasons: seasons) }
    }

    func remove(_ ref: TitleRef) async {
        await change(ref) { try await self.client.remove(ref) }
    }

    /// Compte libre : « Vu » (le titre passe dans les « Déjà vus ») ou de nouveau à voir.
    func setWatched(_ title: Title, watched: Bool) async {
        await change(title.ref) { try await self.client.setWatched(title, watched: watched) }
    }

    /// Les saisons de cette série qui sont sur Plex sont vues ; la suite reste demandée.
    func markSeasonsSeen(_ ref: TitleRef) async {
        await change(ref) { try await self.client.markSeasonsSeen(ref) }
    }

    /// Envoie les changements en attente et relit la liste du serveur, un envoi
    /// à la fois. Un changement fait pendant un envoi en déclenche un autre ; le
    /// résultat du premier, plus ancien que ce que l'écran montre, ne le
    /// recouvre pas. Un changement refusé par le serveur a disparu de la liste :
    /// message.
    private func synchronize() async {
        if refreshing {
            syncAgain = true
            return
        }
        refreshing = true
        repeat {
            syncAgain = false
            if let sync = await attempt({ try await self.client.refresh() }) {
                if !syncAgain { apply(sync) }
                if sync.rejected { message = .rejected }
            }
        } while syncAgain
        refreshing = false
    }

    /// Écrit le changement dans la copie locale du cœur, sans réseau : la liste
    /// à l'écran change tout de suite. L'envoi au serveur part ensuite, sans
    /// bloquer l'interface. `busy` ne couvre que l'écriture locale, qui prend
    /// un instant.
    private func change(_ ref: TitleRef, _ operation: @escaping @MainActor () async throws -> WatchlistSync) async {
        guard !busy.contains(ref) else { return }
        busy.insert(ref)
        await finishingEvenIfCancelled {
            let sync = await self.attempt(operation)
            if let sync { self.apply(sync) }
            self.busy.remove(ref)
            if sync != nil { await self.synchronize() }
        }
    }

    private func apply(_ sync: WatchlistSync) {
        entries = sync.entries
        offline = sync.offline
        loaded = true
    }

    /// Exécute `operation` ; un échec est rangé dans `message` et rend `nil`.
    private func attempt<T>(_ operation: @MainActor () async throws -> T) async -> T? {
        do {
            return try await operation()
        } catch {
            message = WatchlistFailure(error)
            return nil
        }
    }
}
