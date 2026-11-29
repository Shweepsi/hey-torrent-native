import SwiftUI
import UIKit
import XCTest

@testable import HeyWatchlist

/// Captures des fiches App Store, sur un iPhone 6,9 pouces, avec de vrais
/// titres ; vraies affiches quand la CI les a téléchargées dans `StoreImages`,
/// sinon affiches inventées (`tools/store-images`). Rien de
/// Plex : ni badge ni bouton « Sur Plex », ni rangée Plex, ni état
/// « Disponible », ni Réglages. Sans barre d'état : seule la fenêtre de l'app
/// est dessinée.
///
/// Lancées seulement par la CI iOS à la main (case « captures des stores »),
/// qui fournit `STORE_CAPTURES_DIR` ; sinon ignorées.
@MainActor
final class StoreScreenshotTests: XCTestCase {
    private var directory = URL(fileURLWithPath: "/")

    override func setUp() async throws {
        guard let path = ProcessInfo.processInfo.environment["STORE_CAPTURES_DIR"], !path.isEmpty else {
            throw XCTSkip("Captures des stores : STORE_CAPTURES_DIR absent.")
        }
        directory = URL(fileURLWithPath: path)
        URLProtocol.registerClass(StoreImageProtocol.self)
    }

    override func tearDown() async throws {
        URLProtocol.unregisterClass(StoreImageProtocol.self)
    }

    func test1Discover() async throws {
        let tabs = await tabs(.discover)
        try await capture("store-1-decouvrir") { tabs }
    }

    func test2Detail() async throws {
        let catalog = await StoreData.catalog()
        try await capture("store-2-fiche") { DetailScene(catalog: catalog) }
    }

    func test3Watchlist() async throws {
        let tabs = await tabs(.watchlist)
        try await capture("store-3-watchlist") { tabs }
    }

    func test4Search() async throws {
        let tabs = await tabs(.search, query: "le")
        try await capture("store-4-recherche") { tabs }
    }

    // MARK: Mise en scène

    private func tabs(_ tab: AppTab, query: String? = nil) async -> StoreTabs {
        let catalog = await StoreData.catalog()
        var search: SearchModel?
        if let query {
            let model = SearchModel(client: catalog, debounce: .zero)
            model.query = query
            search = model
        }
        return StoreTabs(
            account: AccountModel(client: StoreAccountClient()),
            catalog: catalog,
            watchlist: await StoreData.watchlist(),
            tab: tab,
            search: search
        )
    }

    /// Affiche `content` dans une fenêtre plein écran, laisse charger, puis capture.
    private func capture<Content: View>(_ name: String, @ViewBuilder _ content: () -> Content) async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.overrideUserInterfaceStyle = .dark
        window.rootViewController = UIHostingController(rootView: ZStack {
            HeyBackground()
            content()
        }.preferredColorScheme(.dark))
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        // Données, images et fondus.
        try await Task.sleep(for: .seconds(4))

        let image = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
        try XCTUnwrap(image.pngData()).write(to: directory.appending(path: "\(name).png"))
    }
}

/// Onglets d'un compte invité connecté, sans Plex.
private struct StoreTabs: View {
    let account: AccountModel
    let catalog: FakeCatalogClient
    let watchlist: FakeWatchlistClient
    let tab: AppTab
    let search: SearchModel?

    var body: some View {
        Group {
            if case .signedIn(let state) = account.state {
                MainTabView(
                    model: account, state: state, catalog: catalog,
                    watchlist: watchlist, initialTab: tab, search: search
                )
            } else {
                Color.clear
            }
        }
        .task { await account.start() }
    }
}

/// Fiche d'une série pas encore demandée, comme ouverte depuis Découvrir.
private struct DetailScene: View {
    let catalog: FakeCatalogClient

    @Namespace private var zoom
    @State private var watchlist = WatchlistModel(client: FakeWatchlistClient())

    var body: some View {
        NavigationStack {
            TitleDetailView(route: TitleRoute(StoreData.title(3), in: "store"), client: catalog, zoom: zoom)
        }
        .environment(watchlist)
    }
}

// MARK: Données inventées

private enum StoreData {
    struct Entry {
        let name: String
        let kind: TitleKind
        let year: Int
        let rating: Double
        let overview: String
    }

    /// Mêmes titres que les captures Android (StoreData.kt), dans l'ordre de
    /// `tools/store-images/tmdb.txt` : la CI y met leurs vraies affiches.
    static let entries: [Entry] = [
        Entry(name: "Dune : Deuxième partie", kind: .movie, year: 2024, rating: 8.1, overview: "Paul Atréides s'allie aux Fremen pour venger sa famille, au risque de déclencher la guerre qu'il redoute."),
        Entry(name: "Le Comte de Monte-Cristo", kind: .movie, year: 2024, rating: 8.3, overview: "Emprisonné à tort le jour de ses noces, Edmond Dantès revient des années plus tard sous un autre nom pour se venger."),
        Entry(name: "The Last of Us", kind: .series, year: 2023, rating: 8.6, overview: "Vingt ans après l'effondrement du monde, Joel doit escorter Ellie, une adolescente qui pourrait tout changer, à travers des États-Unis dévastés."),
        Entry(name: "Oppenheimer", kind: .movie, year: 2023, rating: 8.1, overview: "Le physicien J. Robert Oppenheimer dirige la course à la bombe atomique, puis doit vivre avec ce qu'il a créé."),
        Entry(name: "Anatomie d'une chute", kind: .movie, year: 2023, rating: 7.7, overview: "Accusée de la mort de son mari, une romancière voit son couple disséqué au tribunal, sous les yeux de leur fils."),
        Entry(name: "Severance", kind: .series, year: 2022, rating: 8.4, overview: "Des employés acceptent que leurs souvenirs de travail soient séparés de leur vie privée. Jusqu'à ce qu'ils veuillent savoir pourquoi."),
        Entry(name: "Vice-Versa 2", kind: .movie, year: 2024, rating: 7.6, overview: "Riley devient ado et de nouvelles émotions débarquent au quartier général, bien décidées à prendre les commandes."),
        Entry(name: "The Bear", kind: .series, year: 2022, rating: 8.2, overview: "Un jeune chef étoilé reprend la sandwicherie familiale de Chicago et tente de la sauver, un service après l'autre."),
        Entry(name: "Gladiator II", kind: .movie, year: 2024, rating: 6.8, overview: "Des années après la mort de Maximus, Lucius est réduit en esclavage et doit combattre dans l'arène pour l'avenir de Rome."),
        Entry(name: "Arcane", kind: .series, year: 2021, rating: 8.8, overview: "Deux sœurs que tout oppose se retrouvent de part et d'autre du conflit entre la cité de Piltover et les bas-fonds de Zaun."),
    ]

    static func image(_ name: String) -> URL? { URL(string: "https://store.invalid/\(name).jpg") }

    static func title(_ id: Int) -> Title {
        let index = (id - 1) % entries.count
        let entry = entries[index]
        return Title(
            ref: TitleRef(kind: entry.kind, id: id),
            name: entry.name,
            year: entry.year,
            overview: entry.overview,
            posterURL: image("poster-\(index + 1)"),
            backdropURL: image("backdrop-\(index + 1)"),
            rating: entry.rating,
            voteCount: 4_000 + id * 731
        )
    }

    static func list(from first: Int, count: Int = 8) -> TitleList {
        TitleList(items: (first..<first + count).map(title), totalPages: 1, stale: false)
    }

    static let seasons = [
        SeasonEntry(number: 1, name: "Saison 1", episodeCount: 9, airDate: "2023-01-15", posterURL: image("poster-s1")),
        SeasonEntry(number: 2, name: "Saison 2", episodeCount: 7, airDate: "2025-04-13", posterURL: image("poster-s2")),
    ]

    /// Fiche d'un titre ; sans distribution : aucune photo de personne réelle.
    static func sheet(_ ref: TitleRef) -> TitleSheet {
        let series = ref.kind == .series
        return TitleSheet(
            title: title(ref.id),
            tagline: nil,
            genres: [TitleGenre(id: 18, name: "Drame"), TitleGenre(id: 10765, name: "Science-Fiction & Fantastique"), TitleGenre(id: 10759, name: "Action & Aventure")],
            runtimeMinutes: 55,
            seasonsCount: series ? seasons.count : nil,
            episodesCount: series ? 16 : nil,
            seasons: series ? seasons : [],
            cast: [],
            directors: ["Craig Mazin", "Neil Druckmann"],
            trailerURL: URL(string: "https://www.youtube.com/watch?v=exemple"),
            similar: list(from: 4, count: 6).items,
            stale: false
        )
    }

    /// Sans « Disponible », qui veut dire arrivé sur Plex.
    static let watchlistEntries: [WatchlistEntry] = [
        (6, RequestState.inProgress),
        (2, .requested),
        (9, .refused),
        (10, .requested),
    ].enumerated().map { pair in
        let (i, (id, state)) = pair
        let title = title(id)
        return WatchlistEntry(
            ref: title.ref, name: title.name, year: title.year, posterURL: title.posterURL,
            seasons: title.kind == .series ? [1, 2] : nil,
            addedAt: Date(timeIntervalSince1970: 1_790_000_000 - Double(i) * 86_400),
            state: state, refusalReason: state == .refused ? "Pas encore sorti en vidéo" : nil, pending: i == 3
        )
    }

    static func catalog() async -> FakeCatalogClient {
        let client = FakeCatalogClient()
        await client.set(shelf: { shelf, _ in
            list(from: (DiscoverShelf.allCases.firstIndex(of: shelf) ?? 0) * 3 + 1)
        })
        await client.set(genres: .success(
            ["Action", "Animation", "Comédie", "Drame", "Science-fiction", "Thriller"]
                .enumerated().map { TitleGenre(id: $0.offset + 1, name: $0.element) }
        ))
        // « Pour toi » vient de la watchlist ; rien de Plex.
        await client.set(personal: { row in
            row == .forYou ? list(from: 6) : TitleList(items: [], totalPages: 1, stale: false)
        })
        await client.set(search: { _, _ in list(from: 4, count: 12) })
        await client.set(sheet: { ref in sheet(ref) })
        return client
    }

    static func watchlist() async -> FakeWatchlistClient {
        let client = FakeWatchlistClient()
        await client.set(stored: watchlistEntries)
        return client
    }
}

/// Compte invité actif, sans Plex.
private actor StoreAccountClient: AccountClient {
    private let profile = Profile(firstName: "Léa", isAdmin: false, hasApple: true)

    func coreVersion() async -> String { "" }
    func currentUser() async throws -> Profile? { profile }
    func refreshProfile() async throws -> Profile { profile }
    func newAppleNonce() async throws -> AppleNonce { throw AccountFailure.network }
    func beginGoogle() async throws -> GoogleAttempt { throw AccountFailure.network }
    func completeGoogle(_ attempt: GoogleAttempt, callback: URL) async throws -> IdentityCredential {
        throw AccountFailure.network
    }
    func signIn(_ credential: IdentityCredential) async throws -> Profile { profile }
    func signOut() async {}
    func deleteAccount(appleAuthorizationCode: String?) async throws {}
    func setAiConsent(_ granted: Bool) async throws -> Profile { profile }
}

/// Sert les images `https://store.invalid/<nom>.jpg` depuis `StoreImages`, sans réseau.
private final class StoreImageProtocol: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { request.url?.host == "store.invalid" }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url,
              let file = Bundle(for: StoreImageProtocol.self)
                  .url(forResource: url.deletingPathExtension().lastPathComponent, withExtension: "jpg"),
              let data = try? Data(contentsOf: file),
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "image/jpeg"])
        else {
            client?.urlProtocol(self, didFailWithError: URLError(.fileDoesNotExist))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
