import Foundation
import Observation

/// État de la fiche d'un titre. L'en-tête (affiche, nom, année) s'affiche tout
/// de suite avec ce que la liste connaît ; le reste arrive avec la fiche.
@MainActor
@Observable
final class DetailModel {
    /// Saison ouverte (séries) et ses épisodes.
    struct SeasonSelection: Identifiable, Equatable, Sendable {
        let entry: SeasonEntry
        var episodes: Loadable<SeasonEpisodes>

        var id: Int { entry.number }
    }

    /// Le titre tel que la liste le connaissait.
    let title: Title
    private(set) var state: Loadable<TitleSheet> = .loading
    /// Saison dont la feuille est ouverte ; `nil` la ferme.
    var season: SeasonSelection?
    /// Lien « Ouvrir dans Plex » d'un titre présent sur Plex, lu avec la fiche.
    private(set) var plexLink: URL?

    private let client: any CatalogClient
    @ObservationIgnored private var started = false

    init(title: Title, client: any CatalogClient) {
        self.title = title
        self.client = client
    }

    var sheet: TitleSheet? { state.value }

    /// Le titre le plus complet connu : celui de la fiche une fois chargée.
    var shownTitle: Title { sheet?.title ?? title }

    /// Premier chargement : un retour sur la fiche (après une fiche similaire
    /// par exemple) ne la recharge pas.
    func start() async {
        guard !started else { return }
        started = true
        await load()
    }

    func retry() async {
        state = .loading
        await load()
    }

    func openSeason(_ entry: SeasonEntry) async {
        season = SeasonSelection(entry: entry, episodes: .loading)
        await loadSeason(entry)
    }

    func retrySeason() async {
        guard let entry = season?.entry else { return }
        season?.episodes = .loading
        await loadSeason(entry)
    }

    /// Lit la fiche et, pour un titre sur Plex, son lien en même temps, puis
    /// publie les deux d'un coup : la fiche ne se remet pas en page à l'arrivée
    /// du lien (l'encart « Disponible sur Plex » cédait alors sa place au bouton).
    private func load() async {
        await finishingEvenIfCancelled {
            let ref = self.title.ref
            let client = self.client
            let readEarly = self.title.onPlex && self.plexLink == nil
            async let early: URL? = readEarly ? client.plexLink(for: ref) : nil
            let result: Loadable<TitleSheet>
            do {
                result = .loaded(try await client.sheet(of: ref))
            } catch {
                result = .failed(CatalogFailure(error))
            }
            var link = await early
            if link == nil, self.plexLink == nil, !self.title.onPlex, result.value?.title.onPlex == true {
                link = await client.plexLink(for: ref)
            }
            if let link { self.plexLink = link }
            self.state = result
        }
    }

    private func loadSeason(_ entry: SeasonEntry) async {
        await finishingEvenIfCancelled {
            let result: Loadable<SeasonEpisodes>
            do {
                result = .loaded(try await self.client.season(of: self.title.ref.id, number: entry.number))
            } catch {
                result = .failed(CatalogFailure(error))
            }
            // La personne a pu fermer la feuille, ou en ouvrir une autre.
            guard self.season?.entry.number == entry.number else { return }
            self.season?.episodes = result
        }
    }
}
