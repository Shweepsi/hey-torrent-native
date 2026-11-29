import SwiftUI
import UIKit
import XCTest

@testable import HeyWatchlist

/// Captures des fiches App Store, sur un iPhone 6,9 pouces, avec des titres et
/// des affiches inventés (`tools/store-images`, dossier `StoreImages`). Rien de
/// Plex : ni badge ni bouton « Sur Plex », ni rangée Plex, ni Réglages.
///
/// Lancées seulement par la CI iOS à la main (case « captures des stores »),
/// qui fournit `STORE_CAPTURES_DIR` ; sinon ignorées. Pour chaque écran, le test
/// pose `<nom>.ready` dans ce dossier ; la CI prend alors la capture du
/// simulateur (`simctl io screenshot`) et retire le repère. Sans réponse, le
/// test dessine la fenêtre lui-même.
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

    func test3Seasons() async throws {
        let catalog = await StoreData.catalog()
        try await capture("store-3-saisons") {
            DetailScene(catalog: catalog).sheet(isPresented: .constant(true)) {
                SeasonPickerSheet(seasons: StoreData.seasons, initial: [1, 2]) { _ in }
            }
        }
    }

    func test4Watchlist() async throws {
        let tabs = await tabs(.watchlist)
        try await capture("store-4-watchlist") { tabs }
    }

    func test5Search() async throws {
        let tabs = await tabs(.search, query: "les")
        try await capture("store-5-recherche") { tabs }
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

        let ready = directory.appending(path: "\(name).ready")
        try Data().write(to: ready)
        var waits = 0
        while FileManager.default.fileExists(atPath: ready.path), waits < 180 {
            try await Task.sleep(for: .milliseconds(500))
            waits += 1
        }
        guard FileManager.default.fileExists(atPath: ready.path) else { return }
        // Personne n'a pris la capture : la fenêtre dessinée par l'app.
        try? FileManager.default.removeItem(at: ready)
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
    /// Mêmes titres que les captures Android (SampleData.kt).
    static let names: [(String, TitleKind)] = [
        ("Les Veilleurs du phare", .movie),
        ("Neige sur Valparaíso", .movie),
        ("La Ligne bleue", .series),
        ("Orages d'été", .movie),
        ("Le Dernier Quai", .movie),
        ("Station Méridienne", .series),
        ("Comme un battement d'ailes", .movie),
        ("Les Cartographes", .series),
        ("Minuit à Tanger", .movie),
        ("Le Jardin des machines", .movie),
    ]

    /// Synopsis inventés, dans l'ordre de `names`.
    static let overviews = [
        "Deux gardiens de phare isolés par la tempête découvrent qu'un navire fantôme appelle à l'aide chaque nuit.",
        "Un hiver inattendu recouvre Valparaíso de neige ; une famille dispersée se retrouve coincée sous le même toit.",
        "À la frontière, une douanière découvre que son frère dirige le réseau qu'elle traque depuis trois ans.",
        "Un été caniculaire dans la Beauce : un orage révèle un secret que tout un village voulait oublier.",
        "Le dernier train de la nuit, deux inconnus et une valise qui n'appartient à personne.",
        "À bord d'une station en orbite, l'équipage perd le contact avec la Terre. Puis quelqu'un frappe à la porte.",
        "Une pianiste qui perd la mémoire réapprend sa vie grâce aux lettres qu'elle s'est écrites.",
        "Trois cartographes partent dresser la carte d'une île qui n'apparaît sur aucun relevé.",
        "Une nuit à Tanger, un musicien croise la femme qu'il cherche depuis vingt ans.",
        "Dans un jardin abandonné, une enfant répare des automates qui semblent se souvenir de tout.",
    ]

    static func image(_ name: String) -> URL? { URL(string: "https://store.invalid/\(name).jpg") }

    static func title(_ id: Int) -> Title {
        let index = (id - 1) % names.count
        let (name, kind) = names[index]
        return Title(
            ref: TitleRef(kind: kind, id: id),
            name: name,
            year: 2018 + id % 8,
            overview: overviews[index],
            posterURL: image("poster-\(index + 1)"),
            backdropURL: image("backdrop-\(index + 1)"),
            rating: 6.2 + Double(id % 7) * 0.4,
            voteCount: 1200 + id * 37
        )
    }

    static func list(from first: Int, count: Int = 8) -> TitleList {
        TitleList(items: (first..<first + count).map(title), totalPages: 1, stale: false)
    }

    static let seasons = (1...3).map { n in
        SeasonEntry(number: n, name: "Saison \(n)", episodeCount: 8, airDate: "202\(n + 1)-03-01", posterURL: image("poster-s\(n)"))
    }

    static func sheet(_ ref: TitleRef) -> TitleSheet {
        TitleSheet(
            title: title(ref.id),
            tagline: "Chaque frontière a son prix.",
            genres: [TitleGenre(id: 18, name: "Drame"), TitleGenre(id: 80, name: "Crime"), TitleGenre(id: 9648, name: "Mystère")],
            runtimeMinutes: 52,
            seasonsCount: ref.kind == .series ? seasons.count : nil,
            episodesCount: ref.kind == .series ? 24 : nil,
            seasons: ref.kind == .series ? seasons : [],
            cast: [("Camille Roux", "Inès"), ("Malik Benali", "Yanis"), ("Jeanne Morel", "Lucie"), ("Hugo Lambert", "Paul")]
                .enumerated()
                .map { CastPerson(name: $0.element.0, character: $0.element.1, profileURL: image("profile-\($0.offset)")) },
            directors: ["Sarah Lenoir"],
            trailerURL: URL(string: "https://www.youtube.com/watch?v=exemple"),
            similar: list(from: 5, count: 6).items,
            stale: false
        )
    }

    static let entries: [WatchlistEntry] = [
        (RequestState.available, nil as String?),
        (.inProgress, nil),
        (.requested, nil),
        (.refused, "Pas encore sorti en France"),
        (.requested, nil),
    ].enumerated().map { pair in
        let (i, item) = pair
        let title = title(i + 2)
        return WatchlistEntry(
            ref: title.ref, name: title.name, year: title.year, posterURL: title.posterURL,
            seasons: title.kind == .series ? [1, 2] : nil,
            addedAt: Date(timeIntervalSince1970: 1_790_000_000 - Double(i) * 86_400),
            state: item.0, refusalReason: item.1, pending: i == 4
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
        await client.set(stored: entries)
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
