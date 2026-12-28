import SwiftUI
import UIKit
import XCTest

@testable import HeyWatchlist

/// Captures des fiches App Store, sur un iPhone 6,9 pouces, avec de vrais
/// titres ; vraies affiches quand la CI les a téléchargées dans `StoreImages`,
/// sinon affiches inventées (`tools/store-images`). Rien de
/// Plex : ni badge ni bouton « Sur Plex », ni rangée Plex, ni Réglages ;
/// l'IA en avant (« Pour vous », recherche avec l'IA) ;
/// watchlist vide, donc aucun état de demande. Sans barre d'état : seule la fenêtre de l'app
/// est dessinée.
///
/// Les captures « revue-* » servent seulement à montrer l'app au propriétaire
/// (états, Plex) : jamais sur les stores.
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

    func test3Search() async throws {
        let tabs = await tabs(.search, ask: StoreData.askPhrase)
        try await capture("store-3-recherche") { tabs }
    }

    // MARK: Captures de revue (pas pour les stores)

    // Fiche entière, pour voir les bascules et « Où regarder » d'un coup d'œil.
    // Ces captures montrent des états et Plex : à ne pas publier sur les stores.

    func testRevue1FicheLibre() async throws {
        let catalog = await StoreData.catalog(watch: StoreData.offers)
        try await capture("revue-1-fiche-libre", tall: true) { DetailScene(catalog: catalog, id: 1) }
    }

    func testRevue2FicheAVoir() async throws {
        let catalog = await StoreData.catalog(watch: StoreData.offers)
        try await capture("revue-2-fiche-a-voir") { DetailScene(catalog: catalog, id: 1, entry: StoreData.entry(1)) }
    }

    func testRevue3FicheVue() async throws {
        let catalog = await StoreData.catalog(watch: StoreData.offers)
        try await capture("revue-3-fiche-vue") {
            DetailScene(catalog: catalog, id: 1, entry: StoreData.entry(1, watchedAt: Date(timeIntervalSince1970: 1_796_000_000)))
        }
    }

    func testRevue4FichePlex() async throws {
        let catalog = await StoreData.catalog(onPlex: true)
        await catalog.set(plexLink: URL(string: "https://app.plex.tv/desktop"), for: TitleRef(kind: .movie, id: 4))
        try await capture("revue-4-fiche-plex-sur-plex", tall: true) { DetailScene(catalog: catalog, id: 4, onPlex: true, plexMode: true) }
    }

    func testRevue5FicheDemandee() async throws {
        let catalog = await StoreData.catalog()
        try await capture("revue-5-fiche-plex-demandee") {
            DetailScene(catalog: catalog, id: 3, entry: StoreData.entry(3, state: .requested), plexMode: true)
        }
    }

    func testRevue7FichePartielle() async throws {
        let catalog = await StoreData.catalog()
        let states = SeasonStates(onPlex: [1], airing: [2])
        try await capture("revue-7-fiche-serie-en-partie") {
            DetailScene(catalog: catalog, id: 3, entry: StoreData.entry(3, state: .inProgress, seasonStates: states), plexMode: true)
        }
    }

    func testRevue6RechercheIA() async throws {
        let catalog = await StoreData.catalog()
        let search = SearchModel(client: catalog, debounce: .zero)
        search.query = StoreData.askPhrase
        let tabs = StoreTabs(
            account: AccountModel(client: StoreAccountClient()),
            catalog: catalog,
            watchlist: FakeWatchlistClient(),
            tab: .search,
            search: search
        )
        try await capture("revue-6-recherche-bouton-ia") { tabs }
    }

    func testRevue8RechercheVide() async throws {
        let tabs = await tabs(.search)
        try await capture("revue-8-recherche-vide") { tabs }
    }

    func testRevue9WatchlistAVoir() async throws {
        let catalog = await StoreData.catalog()
        try await capture("revue-9-watchlist-a-voir") { WatchlistScene(catalog: catalog, tab: .toWatch) }
    }

    func testRevue10WatchlistVus() async throws {
        let catalog = await StoreData.catalog()
        try await capture("revue-10-watchlist-vus") { WatchlistScene(catalog: catalog, tab: .watched) }
    }

    func testRevue11Reglages() async throws {
        let tabs = await tabs(.settings)
        try await capture("revue-11-reglages") { tabs }
    }

    /// Les trois états de la ligne « Notifications ».
    func testRevue12Notifications() async throws {
        print("DIAG avant", Date(), await PushCenter.shared.status(), Date())
        try await capture("revue-12-notifications") {
            Form {
                ForEach([PushStatus.allowed, .denied, .notAsked], id: \.self) { status in
                    NotificationsRow(plexMode: true, status: .constant(status))
                }
                StatusProbe()
            }
        }
    }

    // MARK: Mise en scène

    /// `ask` : phrase envoyée à la recherche avec l'IA.
    private func tabs(_ tab: AppTab, ask: String? = nil) async -> StoreTabs {
        let catalog = await StoreData.catalog()
        var search: SearchModel?
        if let ask {
            let model = SearchModel(client: catalog, debounce: .zero)
            model.query = ask
            model.askAssistant()
            search = model
        }
        return StoreTabs(
            account: AccountModel(client: StoreAccountClient()),
            catalog: catalog,
            watchlist: FakeWatchlistClient(),
            tab: tab,
            search: search
        )
    }

    /// Affiche `content` dans une fenêtre plein écran, laisse charger, puis capture.
    /// `tall` : fenêtre deux fois plus haute que l'écran, pour toute une fiche.
    private func capture<Content: View>(_ name: String, tall: Bool = false, @ViewBuilder _ content: () -> Content) async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        if tall {
            let screen = scene.screen.bounds
            window.frame = CGRect(x: 0, y: 0, width: screen.width, height: screen.height * 2)
        }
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

private struct StatusProbe: View {
    @State private var status: PushStatus?
    @Environment(\.scenePhase) private var scenePhase
    var body: some View {
        Text(verbatim: "\(String(describing: status)) \(String(describing: scenePhase))")
            .task(id: scenePhase) {
                print("DIAG task", scenePhase)
                status = await PushCenter.shared.status()
                print("DIAG lu", String(describing: status))
            }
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

/// Fiche d'un titre, comme ouverte depuis Découvrir : par défaut la série 3,
/// pas encore ajoutée. `entry` : sa ligne de watchlist.
private struct DetailScene: View {
    let catalog: FakeCatalogClient
    var id = 3
    var entry: WatchlistEntry?
    var onPlex = false
    var plexMode = false

    @Namespace private var zoom
    @State private var watchlist: WatchlistModel?

    var body: some View {
        if let watchlist {
            NavigationStack {
                TitleDetailView(route: TitleRoute(StoreData.title(id, onPlex: onPlex), in: "store"), client: catalog, zoom: zoom)
            }
            .environment(watchlist)
        } else {
            Color.clear.task {
                let client = FakeWatchlistClient()
                await client.set(stored: entry.map { [$0] } ?? [])
                let model = WatchlistModel(client: client, plexMode: plexMode)
                await model.open()
                watchlist = model
            }
        }
    }
}

/// Onglet Watchlist d'un compte en mode Plex : des titres prêts, en attente et vus.
private struct WatchlistScene: View {
    let catalog: FakeCatalogClient
    let tab: WatchlistTab

    @State private var watchlist: WatchlistModel?

    var body: some View {
        if let watchlist {
            WatchlistView(catalog: catalog, initialTab: tab).environment(watchlist)
        } else {
            Color.clear.task {
                let client = FakeWatchlistClient()
                await client.set(stored: StoreData.watchlist)
                let model = WatchlistModel(client: client, plexMode: true)
                await model.open()
                watchlist = model
            }
        }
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

    static func title(_ id: Int, onPlex: Bool = false) -> Title {
        let index = (id - 1) % entries.count
        let entry = entries[index]
        var title = Title(
            ref: TitleRef(kind: entry.kind, id: id),
            name: entry.name,
            year: entry.year,
            overview: entry.overview,
            posterURL: image("poster-\(index + 1)"),
            backdropURL: image("backdrop-\(index + 1)"),
            rating: entry.rating,
            voteCount: 4_000 + id * 731
        )
        title.onPlex = onPlex
        return title
    }

    /// Ligne de watchlist du titre `id` (captures de revue).
    static func entry(_ id: Int, state: RequestState? = nil, watchedAt: Date? = nil, seasonStates: SeasonStates? = nil) -> WatchlistEntry {
        let shown = title(id)
        return WatchlistEntry(
            ref: shown.ref, name: shown.name, year: shown.year, posterURL: shown.posterURL,
            seasons: nil, addedAt: Date(timeIntervalSince1970: 1_795_000_000),
            state: state, refusalReason: nil, pending: false, watchedAt: watchedAt, seasonStates: seasonStates
        )
    }

    /// Watchlist en mode Plex (captures de revue).
    static let watchlist: [WatchlistEntry] = [
        entry(1, state: .available),
        entry(3, state: .inProgress, seasonStates: SeasonStates(onPlex: [1], airing: [2])),
        entry(4, state: .requested),
        entry(6, state: .inProgress),
    ] + [2, 5, 7, 8, 9, 10].map { id in
        entry(id, watchedAt: Date(timeIntervalSince1970: 1_796_000_000 - Double(id) * 400_000))
    }

    /// Plateformes inventées (captures de revue).
    static let offers = WatchOffers(
        subscription: [WatchPlatform(id: 1, name: "Ciné Plus", logoURL: nil), WatchPlatform(id: 2, name: "Streamo", logoURL: nil)],
        rentOrBuy: [WatchPlatform(id: 10, name: "Vidéo à la carte", logoURL: nil)]
    )

    /// Recherche avec l'IA : la phrase et les titres proposés.
    static let askPhrase = "Un film ou une série qui fait réfléchir"
    static let askResults = [6, 4, 5, 3, 10, 1]

    static func list(from first: Int, count: Int = 8) -> TitleList {
        TitleList(items: (first..<first + count).map { title($0) }, totalPages: 1, stale: false)
    }

    static let seasons = [
        SeasonEntry(number: 1, name: "Saison 1", episodeCount: 9, airDate: "2023-01-15", posterURL: image("poster-s1")),
        SeasonEntry(number: 2, name: "Saison 2", episodeCount: 7, airDate: "2025-04-13", posterURL: image("poster-s2")),
    ]

    /// Fiche d'un titre ; sans distribution : aucune photo de personne réelle.
    static func sheet(_ ref: TitleRef, watch: WatchOffers? = nil, onPlex: Bool = false) -> TitleSheet {
        let series = ref.kind == .series
        var sheet = TitleSheet(
            title: title(ref.id, onPlex: onPlex),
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
        sheet.watch = watch
        return sheet
    }

    static func catalog(watch: WatchOffers? = nil, onPlex: Bool = false) async -> FakeCatalogClient {
        let client = FakeCatalogClient()
        await client.set(shelf: { shelf, _ in
            list(from: (DiscoverShelf.allCases.firstIndex(of: shelf) ?? 0) * 3 + 1)
        })
        await client.set(genres: .success(
            ["Action", "Animation", "Comédie", "Drame", "Science-fiction", "Thriller"]
                .enumerated().map { TitleGenre(id: $0.offset + 1, name: $0.element) }
        ))
        // « Pour vous » choisi par l'IA ; rien de Plex.
        await client.set(personal: { row in
            guard row == .forYou else { return TitleList(items: [], totalPages: 1, stale: false) }
            var picks = list(from: 6)
            picks.byAssistant = true
            return picks
        })
        await client.set(ask: { _ in
            TitleList(items: askResults.map { title($0) }, totalPages: 1, stale: false)
        })
        await client.set(search: { _, _ in list(from: 4, count: 12) })
        await client.set(sheet: { ref in sheet(ref, watch: watch, onPlex: onPlex) })
        return client
    }
}

/// Compte libre (sans Plex), qui a déjà répondu à l'accord IA : aucune feuille
/// ne s'ouvre par-dessus les captures.
private actor StoreAccountClient: AccountClient {
    private let profile = Profile(
        firstName: "Léa", isAdmin: false, hasApple: true,
        plexMode: false, aiConsent: true, aiConsentAnswered: true
    )

    func coreVersion() async -> String { "" }
    func currentUser() async throws -> Profile? { profile }
    func refreshProfile() async throws -> Profile { profile }
    func newAppleNonce() async throws -> AppleNonce { throw AccountFailure.network }
    func beginGoogle() async throws -> GoogleAttempt { throw AccountFailure.network }
    func completeGoogle(_ attempt: GoogleAttempt, callback: URL) async throws -> IdentityCredential {
        throw AccountFailure.network
    }
    func signIn(_ credential: IdentityCredential) async throws -> Profile { profile }
    func signIn(demoCode: String) async throws -> Profile { profile }
    func signOut() async {}
    func deleteAccount(appleAuthorizationCode: String?) async throws {}
    func setAiConsent(_ granted: Bool) async throws -> Profile { profile }
    func serviceInfo() async -> ServiceStatus { ServiceStatus() }
    func welcomePosters() async throws -> [URL] { [] }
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
