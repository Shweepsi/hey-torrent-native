import Foundation
import Testing

@testable import HeyWatchlist

@MainActor
struct WatchlistModelTests {
    @Test func openingShowsTheLocalCopyThenSynchronises() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [.sample(603, state: .inProgress)])
        let model = WatchlistModel(client: client)
        #expect(!model.loaded)

        await model.open()
        #expect(await client.calls == ["entries", "refresh"])
        #expect(model.loaded)
        #expect(!model.refreshing)
        #expect(model.entry(for: TitleRef(kind: .movie, id: 603))?.state == .inProgress)
        #expect(model.entry(for: TitleRef(kind: .series, id: 603)) == nil)
    }

    @Test func addingASeriesSendsTheChosenSeasons() async {
        let client = FakeWatchlistClient()
        let model = WatchlistModel(client: client)
        let series = Title.sample(95396, kind: .series)
        await model.add(series, seasons: [1, 2])
        #expect(await client.calls == ["add 95396 [1, 2]", "refresh"])
        #expect(model.entry(for: series.ref)?.seasons == [1, 2])
        #expect(model.busy.isEmpty)
    }

    @Test func offlineChangesAreShownAsPending() async {
        let client = FakeWatchlistClient()
        await client.set(offline: true)
        let model = WatchlistModel(client: client)
        let movie = Title.sample(603)
        await model.add(movie, seasons: nil)
        // L'envoi n'a pas joint le serveur : le titre reste là, en attente, sans message d'erreur.
        #expect(model.offline)
        #expect(model.entry(for: movie.ref)?.pending == true)
        #expect(model.message == nil)
    }

    @Test func aChangeIsShownBeforeItIsSent() async {
        let client = FakeWatchlistClient()
        let model = WatchlistModel(client: client)
        let movie = Title.sample(603)
        await model.add(movie, seasons: nil)
        // Écrit en local d'abord (en attente), puis envoyé : plus rien n'attend à la fin.
        #expect(await client.calls == ["add 603 entière", "refresh"])
        #expect(model.entry(for: movie.ref)?.pending == false)
        #expect(!model.refreshing)
        #expect(model.busy.isEmpty)
    }

    @Test func aChangeRefusedByTheServerDisappearsWithAMessage() async {
        let client = FakeWatchlistClient()
        await client.set(rejectOnSync: true)
        let model = WatchlistModel(client: client)
        let movie = Title.sample(999)
        await model.add(movie, seasons: nil)
        #expect(await client.calls == ["add 999 entière", "refresh"])
        #expect(model.message == .rejected)
        #expect(model.entry(for: movie.ref) == nil)
    }

    @Test func aLocalFailureKeepsTheListAsItWas() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [.sample(603)])
        await client.fail(next: .unexpected)
        let model = WatchlistModel(client: client)
        await model.remove(TitleRef(kind: .movie, id: 603))
        // Rien n'est écrit : pas d'envoi, un message.
        #expect(await client.calls == ["remove 603"])
        #expect(model.message == .unexpected)
        #expect(model.busy.isEmpty)
    }

    @Test func removingATitleTakesItOutOfTheList() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [.sample(603)])
        let model = WatchlistModel(client: client)
        await model.open()
        await model.remove(TitleRef(kind: .movie, id: 603))
        #expect(model.entries.isEmpty)
    }

    @Test func aWatchedTitleMovesToTheWatchedEntriesAndBack() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [.sample(603)])
        let model = WatchlistModel(client: client)
        let movie = Title.sample(603)
        await model.setWatched(movie, watched: true)
        #expect(await client.calls == ["watched 603 true", "refresh"])
        #expect(model.entry(for: movie.ref)?.watched == true)
        await model.setWatched(movie, watched: false)
        #expect(model.entry(for: movie.ref)?.watched == false)
        #expect(model.busy.isEmpty)
    }

    @Test func titlesOfAFreeWatchlistCarryTheirMark() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [
            .sample(603, state: nil),
            .sample(604, state: nil, watchedAt: Date(timeIntervalSince1970: 1_800_000_100)),
        ])
        let model = WatchlistModel(client: client)
        await model.open()
        #expect(Title.sample(603).posterMark(in: model) == .saved)
        #expect(Title.sample(604).posterMark(in: model) == .seen)
        #expect(Title.sample(605).posterMark(in: model) == nil)
        #expect(Title.sample(603).posterMark(in: nil) == nil)
    }

    @Test func aPlexAccountOnlyMarksTheTitlesItHasSeen() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [
            .sample(603),
            .sample(604, state: nil, watchedAt: Date(timeIntervalSince1970: 1_800_000_100)),
        ])
        let model = WatchlistModel(client: client, plexMode: true)
        await model.open()
        // Une demande n'a pas de marque (« Sur Plex » et « En attente » parlent), un titre vu si.
        #expect(Title.sample(603).posterMark(in: model) == nil)
        #expect(Title.sample(604).posterMark(in: model) == .seen)
    }

    @Test func aFailedRefreshKeepsWhatIsShown() async {
        let client = FakeWatchlistClient()
        await client.set(stored: [.sample(603)])
        await client.fail(next: .unexpected)
        let model = WatchlistModel(client: client)
        await model.open()
        #expect(model.entries.count == 1)
        #expect(model.message == .unexpected)
        #expect(!model.refreshing)
    }
}

struct WatchlistFailureTests {
    @Test func coreErrorsMapToTheirFailure() {
        #expect(WatchlistFailure(WatchlistError.SignedOut) == .signedOut)
        #expect(WatchlistFailure(WatchlistError.Rejected) == .rejected)
        #expect(WatchlistFailure(WatchlistError.Internal) == .unexpected)
        #expect(WatchlistFailure(WatchlistFailure.notConfigured) == .notConfigured)
    }

    @Test func everyFailureHasItsOwnFrenchMessage() {
        let messages = WatchlistFailure.allCases.map { String(localized: $0.message) }
        #expect(Set(messages).count == WatchlistFailure.allCases.count)
        #expect(messages.allSatisfy { !$0.hasPrefix("watchlist.") && !$0.hasPrefix("catalog.") })
    }
}
