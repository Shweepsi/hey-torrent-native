import Foundation
import Testing

@testable import HeyWatchlist

@MainActor
struct DiscoverModelTests {
    @Test func everyRowStartsAsASkeleton() {
        let model = DiscoverModel(client: FakeCatalogClient())
        for shelf in DiscoverShelf.allCases {
            #expect(model.state(of: shelf) == .loading)
        }
        #expect(model.heroTitles().isEmpty)
    }

    @Test func startLoadsEveryShelf() async {
        let client = FakeCatalogClient()
        let model = DiscoverModel(client: client)
        await model.start()
        for shelf in DiscoverShelf.allCases {
            #expect(model.state(of: shelf).value != nil)
        }
        #expect(await client.shelfCalls.count == DiscoverShelf.allCases.count)
    }

    @Test func personalRowsShowOnlyWhenTheyHaveTitles() async {
        let client = FakeCatalogClient()
        await client.set(personal: { row in row == .forYou ? .sample([7, 8]) : .sample([]) })
        let model = DiscoverModel(client: client)
        #expect(model.personalRows.isEmpty)
        // Place réservée à « Pour vous » jusqu'à sa première lecture.
        #expect(model.forYouPending)
        await model.start()
        #expect(!model.forYouPending)
        #expect(model.personalRows == [.forYou])
        #expect(model.personal[.forYou]?.map(\.ref.id) == [7, 8])
        #expect(Set(await client.personalCalls) == Set(PersonalRow.allCases))
    }

    @Test func aFailingPersonalRowStaysHiddenAndKeepsWhatWasShown() async {
        let client = FakeCatalogClient()
        await client.set(personal: { _ in throw CatalogFailure.unavailable })
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(model.personalRows.isEmpty)
        #expect(model.state(of: .trending).value != nil)

        await client.set(personal: { _ in .sample([3]) })
        await model.refresh()
        await client.set(personal: { _ in throw CatalogFailure.network })
        await model.refresh()
        #expect(model.personalRows == PersonalRow.allCases)
    }

    @Test func comingBackToTheTabDoesNotReload() async {
        let client = FakeCatalogClient()
        let model = DiscoverModel(client: client)
        await model.start()
        await model.start()
        #expect(await client.shelfCalls.count == DiscoverShelf.allCases.count)
    }

    @Test func aFailingRowDoesNotBlockTheOthers() async {
        let client = FakeCatalogClient()
        await client.set(shelf: { shelf, _ in
            if shelf == .upcoming { throw CatalogFailure.unavailable }
            return TitleList.sample([1])
        })
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(model.state(of: .upcoming) == .failed(.unavailable))
        #expect(model.state(of: .trending).value?.ids == [1])
        #expect(model.state(of: .onTheAirSeries).value?.ids == [1])
    }

    @Test func retryReloadsOnlyTheFailedRow() async {
        let client = FakeCatalogClient()
        await client.set(shelf: { _, _ in throw CatalogFailure.network })
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(model.state(of: .nowPlaying) == .failed(.network))

        await client.set(shelf: { _, _ in TitleList.sample([4]) })
        await model.retry(.nowPlaying)
        #expect(model.state(of: .nowPlaying).value?.ids == [4])
        #expect(model.state(of: .upcoming) == .failed(.network))
    }

    @Test func pullToRefreshKeepsWhatIsShownWhenTheNetworkFails() async {
        let client = FakeCatalogClient()
        let model = DiscoverModel(client: client)
        await model.start()
        let before = model.state(of: .trending)

        await client.set(shelf: { _, _ in throw CatalogFailure.network })
        await model.refresh()
        #expect(model.state(of: .trending) == before)
    }

    @Test func pullToRefreshReplacesTheContent() async {
        let client = FakeCatalogClient()
        let model = DiscoverModel(client: client)
        await model.start()

        await client.set(shelf: { _, _ in TitleList.sample([99]) })
        await model.refresh()
        #expect(model.state(of: .trending).value?.ids == [99])
    }

    @Test func theCarouselKeepsTheFirstSixTrendingTitlesWithABackdrop() async {
        let client = FakeCatalogClient()
        await client.set(shelf: { _, _ in
            TitleList(
                items: (1...10).map { Title.sample($0, backdrop: $0 != 2) },
                totalPages: 1, stale: false
            )
        })
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(model.heroTitles().map(\.ref.id) == [1, 3, 4, 5, 6, 7])
        // Les titres déjà vus laissent la place aux suivants.
        let seen: Set<TitleRef> = [Title.sample(1).ref, Title.sample(4).ref]
        #expect(model.heroTitles(hiding: seen).map(\.ref.id) == [3, 5, 6, 7, 8, 9])
    }

    /// « Tendances » suit le carrousel : elle ne répète pas ses titres.
    @Test func trendingLeavesOutTheTitlesOfTheCarousel() async {
        let client = FakeCatalogClient()
        await client.set(shelf: { _, _ in
            TitleList(items: (1...10).map { Title.sample($0, backdrop: $0 != 2) }, totalPages: 1, stale: false)
        })
        let model = DiscoverModel(client: client)
        #expect(model.row(.trending) == .loading)
        await model.start()
        #expect(model.row(.trending).value?.ids == [2, 8, 9, 10])
        #expect(model.row(.nowPlaying).value?.ids == Array(1...10))
        let seen: Set<TitleRef> = [Title.sample(1).ref]
        #expect(model.row(.trending, hiding: seen).value?.ids == [2, 9, 10])
        #expect(model.row(.nowPlaying, hiding: seen).value?.ids == Array(2...10))
    }

    @Test func aListWithoutTheSeenTitlesKeepsItsOtherFields() {
        var list = TitleList.sample([1, 2, 3], totalPages: 4, stale: true)
        list.page = 2
        list.byAssistant = true
        let kept = list.without([Title.sample(2).ref])
        #expect(kept.ids == [1, 3])
        #expect(kept.totalPages == 4 && kept.stale && kept.page == 2 && kept.byAssistant)
        #expect(list.without([]) == list)
    }

    @Test func theBannerAppearsWhenARowComesFromTheCache() async {
        let client = FakeCatalogClient()
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(!model.isStale)

        await client.set(shelf: { shelf, _ in TitleList.sample([1], stale: shelf == .upcoming) })
        await model.refresh()
        #expect(model.isStale)
    }

    @Test func whatTheDeviceKeptShowsAtOnceAndStaysOnScreen() async {
        let client = FakeCatalogClient()
        let gate = Gate()
        await client.set(kept: .sample([1, 2]), for: .trending)
        await client.set(kept: .sample([3]), for: .recentlyOnPlex)
        await client.set(shelf: { _, _ in
            await gate.wait()
            return .sample([9])
        })
        await client.set(personal: { _ in
            await gate.wait()
            return .sample([4])
        })
        let model = DiscoverModel(client: client)
        let loading = Task { await model.start() }

        // Le serveur n'a pas encore répondu : la copie gardée est déjà là.
        while model.state(of: .trending).value == nil || model.personal[.recentlyOnPlex] == nil {
            await Task.yield()
        }
        #expect(model.state(of: .trending).value?.ids == [1, 2])
        #expect(!model.isStale)
        #expect(model.personal[.recentlyOnPlex]?.map(\.ref.id) == [3])
        // Une rangée sans copie gardée attend sa lecture.
        #expect(model.state(of: .nowPlaying) == .loading)

        // La lecture est faite (elle met à jour la copie de l'appareil) sans rien changer à l'écran.
        await gate.open()
        await loading.value
        #expect(model.state(of: .trending).value?.ids == [1, 2])
        #expect(model.personal[.recentlyOnPlex]?.map(\.ref.id) == [3])
        #expect(await client.shelfCalls.count == DiscoverShelf.allCases.count)
        // Sans copie gardée, la lecture s'affiche.
        #expect(model.state(of: .nowPlaying).value?.ids == [9])

        // Tirer pour rafraîchir affiche la lecture.
        await model.refresh()
        #expect(model.state(of: .trending).value?.ids == [9])
        #expect(model.personal[.recentlyOnPlex]?.map(\.ref.id) == [4])
    }

    @Test func whatTheDeviceKeptStaysWhenTheReadFails() async {
        let client = FakeCatalogClient()
        await client.set(kept: .sample([1]), for: .trending)
        await client.set(shelf: { _, _ in throw CatalogFailure.server })
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(model.state(of: .trending).value?.ids == [1])
        // Sans copie gardée, l'échec s'affiche comme avant.
        #expect(model.state(of: .upcoming) == .failed(.server))
    }

    @Test func theKeptForYouRowShowsAtOnceAndStaysOnScreen() async {
        let client = FakeCatalogClient()
        let gate = Gate()
        var kept = TitleList.sample([5, 6])
        kept.byAssistant = true
        await client.set(kept: kept, for: .forYou)
        await client.set(personal: { _ in
            await gate.wait()
            var read = TitleList.sample([7])
            read.byAssistant = true
            return read
        })
        let model = DiscoverModel(client: client)
        let loading = Task { await model.start() }

        // Les titres gardés d'un coup, avant la réponse du serveur.
        while model.personal[.forYou] == nil {
            await Task.yield()
        }
        #expect(model.personal[.forYou]?.map(\.ref.id) == [5, 6])

        await gate.open()
        await loading.value
        #expect(await client.personalCalls.contains(.forYou))
        #expect(model.personal[.forYou]?.map(\.ref.id) == [5, 6])
        #expect(!model.forYouPending)

        // Tirer pour rafraîchir affiche la lecture.
        await model.refresh()
        #expect(model.personal[.forYou]?.map(\.ref.id) == [7])
    }

    @Test func theKeptForYouRowStaysWhenTheReadFails() async {
        let client = FakeCatalogClient()
        var kept = TitleList.sample([5])
        kept.byAssistant = true
        await client.set(kept: kept, for: .forYou)
        await client.set(personal: { _ in throw CatalogFailure.server })
        let model = DiscoverModel(client: client)
        await model.start()
        #expect(model.personal[.forYou]?.map(\.ref.id) == [5])
        #expect(!model.forYouPending)
    }
}
