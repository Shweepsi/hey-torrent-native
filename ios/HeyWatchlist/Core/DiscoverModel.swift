import Foundation
import Observation

/// État de l'écran Découvrir : une rangée par liste du catalogue, plus les
/// genres. Chaque rangée se charge seule : l'échec de l'une ne bloque pas les
/// autres. Les rangées personnelles (« Pour toi », « Arrivé récemment sur
/// Plex ») sont un plus : vides ou en échec, elles ne s'affichent pas. Le modèle vit aussi longtemps que les onglets, donc les données
/// survivent au changement d'onglet.
///
/// À l'ouverture, ce que l'appareil a gardé de la dernière fois s'affiche tout
/// de suite ; la lecture du serveur le remplace ensuite, sans squelette.
@MainActor
@Observable
final class DiscoverModel {
    /// Nombre de titres du carrousel.
    static let heroCount = 6

    private(set) var shelves: [DiscoverShelf: Loadable<TitleList>] = Dictionary(
        uniqueKeysWithValues: DiscoverShelf.allCases.map { ($0, Loadable<TitleList>.loading) }
    )
    /// Titres des rangées personnelles déjà lues.
    private(set) var personal: [PersonalRow: [Title]] = [:]
    /// La rangée « Pour toi » vient de l'assistant : elle change de titre.
    private(set) var chosenByAssistant = false
    /// Première lecture de « Pour toi » (jamais gardée sur l'appareil) en
    /// cours : sa place est réservée, sinon elle s'insérerait après coup
    /// au-dessus des rangées déjà affichées depuis l'appareil, qui sauteraient.
    private(set) var forYouPending = true
    private(set) var genres: Loadable<[TitleGenre]> = .loading

    private let client: any CatalogClient
    @ObservationIgnored private var started = false

    init(client: any CatalogClient) {
        self.client = client
    }

    func state(of shelf: DiscoverShelf) -> Loadable<TitleList> {
        shelves[shelf] ?? .loading
    }

    /// Rangées personnelles à afficher : celles qui ont des titres.
    var personalRows: [PersonalRow] {
        PersonalRow.allCases.filter { personal[$0]?.isEmpty == false }
    }

    /// Les premiers titres des tendances qui ont un fond d'écran.
    var heroTitles: [Title] {
        guard let list = state(of: .trending).value else { return [] }
        return Array(list.items.filter { $0.backdropURL != nil }.prefix(Self.heroCount))
    }

    /// Une rangée au moins vient du cache faute de réseau.
    var isStale: Bool {
        shelves.values.contains { $0.value?.stale == true }
    }

    /// Premier chargement. Les passages suivants (retour sur l'onglet) ne
    /// rechargent rien : on tire pour rafraîchir.
    func start() async {
        guard !started else { return }
        started = true
        await loadAll()
    }

    /// Tirer pour rafraîchir : ce qui est déjà affiché reste si le réseau manque.
    func refresh() async {
        started = true
        await loadAll()
    }

    func retry(_ shelf: DiscoverShelf) async {
        shelves[shelf] = .loading
        await finishingEvenIfCancelled { await self.load(shelf) }
    }

    func retryGenres() async {
        genres = .loading
        await finishingEvenIfCancelled { await self.loadGenres() }
    }

    private func loadAll() async {
        await finishingEvenIfCancelled {
            await withTaskGroup(of: Void.self) { group in
                for row in PersonalRow.allCases {
                    group.addTask { await self.load(row) }
                }
                for shelf in DiscoverShelf.allCases {
                    group.addTask { await self.load(shelf) }
                }
                group.addTask { await self.loadGenres() }
            }
        }
    }

    private func load(_ row: PersonalRow) async {
        if personal[row] == nil,
           let kept = await client.keptPersonal(row), personal[row] == nil {
            // Titres et nom de la rangée d'un coup, à la place réservée : rien ne saute.
            personal[row] = kept.items
            if row == .forYou { chosenByAssistant = kept.byAssistant }
        }
        // Un échec garde ce qui est affiché ; une rangée jamais lue reste absente.
        let list = try? await client.personal(row)
        if let list {
            personal[row] = list.items
            if row == .forYou { chosenByAssistant = list.byAssistant }
        }
        if row == .forYou { forYouPending = false }
    }

    private func load(_ shelf: DiscoverShelf) async {
        if shelves[shelf]?.value == nil,
           let kept = await client.keptShelf(shelf), shelves[shelf]?.value == nil {
            shelves[shelf] = .loaded(kept)
        }
        do {
            shelves[shelf] = .loaded(try await client.shelf(shelf, page: 1))
        } catch {
            // Un rafraîchissement raté garde ce qui est déjà affiché.
            if shelves[shelf]?.value == nil {
                shelves[shelf] = .failed(CatalogFailure(error))
            }
        }
    }

    private func loadGenres() async {
        if genres.value == nil,
           let kept = await client.keptGenres(of: .movie), genres.value == nil {
            genres = .loaded(kept)
        }
        do {
            genres = .loaded(try await client.genres(of: .movie))
        } catch {
            if genres.value == nil {
                genres = .failed(CatalogFailure(error))
            }
        }
    }
}
