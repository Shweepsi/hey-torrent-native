import Foundation
import Observation

/// Recherche instantanée : chaque frappe repart après un court délai
/// (debounce), la requête précédente est annulée, et une réponse arrivée trop
/// tard pour la frappe en cours n'est jamais affichée. Les résultats du terme
/// précédent restent à l'écran (`pager.phase` vaut alors `.loading`, l'interface
/// les estompe) jusqu'à la première page du nouveau terme : la liste ne se vide
/// pas à chaque lettre. Sans résultat à garder, l'interface montre un squelette.
@MainActor
@Observable
final class SearchModel {
    /// Résultats paginés ; `phase` vaut `.idle` tant que la requête est vide.
    let pager = TitlePager()
    /// Les résultats affichés viennent de l'IA (et non de la recherche par titre).
    private(set) var asked = false

    /// Genres de films, proposés tant que le champ est vide.
    private(set) var genres: Loadable<[TitleGenre]> = .loading

    private var text = ""
    private let client: any CatalogClient
    private let debounce: Duration
    /// Terme (sans espaces autour) que la liste montre ou charge.
    @ObservationIgnored private var term = ""
    @ObservationIgnored private var started = false
    /// Attente du délai puis chargement de la première page (utile aux tests).
    @ObservationIgnored private(set) var pending: Task<Void, Never>?

    /// `debounce` : délai de silence avant d'interroger le catalogue.
    init(client: any CatalogClient, debounce: Duration = .milliseconds(350)) {
        self.client = client
        self.debounce = debounce
    }

    /// Première ouverture de l'onglet : lit les genres. La copie gardée sur
    /// l'appareil s'affiche d'abord et reste, comme dans Découvrir.
    func start() async {
        guard !started else { return }
        started = true
        await finishingEvenIfCancelled {
            if let kept = await self.client.keptGenres(of: .movie) { self.genres = .loaded(kept) }
            await self.loadGenres()
        }
    }

    func retryGenres() async {
        genres = .loading
        await finishingEvenIfCancelled { await self.loadGenres() }
    }

    private func loadGenres() async {
        do {
            let read = try await client.genres(of: .movie)
            if genres.value == nil { genres = .loaded(read) }
        } catch {
            if genres.value == nil { genres = .failed(CatalogFailure(error)) }
        }
    }

    /// Texte du champ de recherche.
    var query: String {
        get { text }
        set {
            guard newValue != text else { return }
            text = newValue
            restart()
        }
    }

    private func restart() {
        let newTerm = text.trimmingCharacters(in: .whitespacesAndNewlines)
        // Un espace en plus ou en moins ne relance rien.
        guard newTerm != term else { return }
        term = newTerm
        asked = false
        pending?.cancel()
        pending = nil
        // Terme vidé : la liste se vide. Sinon elle garde ses titres jusqu'à la nouvelle page.
        pager.reset(loading: !newTerm.isEmpty, keepingItems: !newTerm.isEmpty)
        guard !newTerm.isEmpty else { return }
        let client = client
        let wait = debounce
        pending = Task {
            try? await Task.sleep(for: wait)
            guard !Task.isCancelled else { return }
            await self.pager.begin(keepingItems: true) { page in try await client.search(newTerm, page: page) }
        }
    }

    /// Une des envies proposées : elle remplit le champ et part aussitôt chez Claude.
    func ask(_ idea: String) {
        text = idea
        askAssistant()
    }

    /// Recherche avec l'IA : la phrase saisie part chez Claude, qui propose des
    /// titres (une seule page). Rien à demander tant que le champ est vide.
    func askAssistant() {
        let phrase = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !phrase.isEmpty else { return }
        term = phrase
        asked = true
        pending?.cancel()
        pager.reset(loading: true)
        let client = client
        pending = Task {
            await self.pager.begin { _ in try await client.ask(phrase) }
        }
    }
}
