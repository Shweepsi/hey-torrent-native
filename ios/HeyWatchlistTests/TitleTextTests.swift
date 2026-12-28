import Foundation
import Testing

@testable import HeyWatchlist

struct TitleTextTests {
    @Test func aCaptionNamesTheKindAndTheYear() {
        #expect(Title.sample(1).caption == "Film · 2020")
        #expect(Title.sample(1, kind: .series).caption == "Série · 2020")
    }

    /// Une demande qui attend ne se marque pas « Vu » : cela la retirerait sans prévenir.
    @Test func onlyAPendingRequestCannotBeMarkedWatched() {
        #expect(WatchlistEntry.sample(1, state: .requested).requestPending)
        #expect(WatchlistEntry.sample(1, state: .inProgress).requestPending)
        #expect(!WatchlistEntry.sample(1, state: .available).requestPending)
        #expect(!WatchlistEntry.sample(1, state: .refused).requestPending)
        #expect(!WatchlistEntry.sample(1, state: nil).requestPending)
    }

    /// Ce qui se regarde d'abord, puis la suite : deux pastilles au plus.
    @Test func aPartlyAvailableSeriesSaysWhatCanBeWatched() {
        func symbols(_ state: RequestState, _ states: SeasonStates?) -> [String] {
            WatchlistEntry.sample(1, kind: .series, state: state, seasonStates: states).pills.map(\.symbol)
        }
        #expect(symbols(.inProgress, nil) == ["arrow.down"])
        #expect(symbols(.inProgress, SeasonStates(downloading: [1], airing: [2])) == ["arrow.down"])
        #expect(symbols(.inProgress, SeasonStates(onPlex: [1], airing: [2])) == ["play.fill", "clock"])
        #expect(symbols(.requested, SeasonStates(onPlex: [1, 2], waiting: [3])) == ["play.fill", "clock"])
        #expect(symbols(.inProgress, SeasonStates(onPlex: [1], downloading: [2], announced: [3])) == ["play.fill", "arrow.down"])
        #expect(symbols(.requested, SeasonStates(airing: [2])) == ["clock"])
        // Ce qui est vu s'efface devant ce qui reste à voir ; tout est vu : elle le dit.
        #expect(symbols(.requested, SeasonStates(onPlex: [1, 2], seen: [1], waiting: [3])) == ["play.fill", "clock"])
        #expect(symbols(.requested, SeasonStates(onPlex: [1, 2], seen: [1, 2], waiting: [3])) == ["eye.fill", "clock"])
        #expect(symbols(.available, SeasonStates(onPlex: [1, 2, 3], seen: [1, 2])) == ["play.fill"])
    }

    /// « Vu » ne vaut que pour les saisons sur Plex tant que la suite est attendue.
    @Test func onlySeasonsLeftToSeeKeepTheRequest() {
        func toSee(_ state: RequestState, _ states: SeasonStates) -> Bool {
            WatchlistEntry.sample(1, kind: .series, state: state, seasonStates: states).hasSeasonsToSee
        }
        #expect(toSee(.requested, SeasonStates(onPlex: [1, 2], waiting: [3])))
        #expect(!toSee(.requested, SeasonStates(onPlex: [1, 2], seen: [1, 2], waiting: [3])))
        #expect(!toSee(.available, SeasonStates(onPlex: [1, 2, 3], seen: [1, 2])))
        #expect(!toSee(.requested, SeasonStates(announced: [3])))
    }

    /// « Prêts à regarder » : sur Plex au moins en partie, ou sans demande.
    @Test func onlyWhatCanBeWatchedNowIsReady() {
        #expect(WatchlistEntry.sample(1, state: nil).readyToWatch)
        #expect(WatchlistEntry.sample(1, state: .available).readyToWatch)
        #expect(!WatchlistEntry.sample(1, state: .requested).readyToWatch)
        #expect(!WatchlistEntry.sample(1, state: .inProgress).readyToWatch)
        #expect(!WatchlistEntry.sample(1, state: .refused).readyToWatch)
        let partly = SeasonStates(onPlex: [1], waiting: [2])
        #expect(WatchlistEntry.sample(1, kind: .series, state: .requested, seasonStates: partly).readyToWatch)
    }

    @Test func genresReadLikeASentence() {
        let genres = [TitleGenre(id: 1, name: "Drame"), TitleGenre(id: 2, name: "Science-Fiction & Fantastique")]
        #expect(genres.line == "Drame, science-fiction & fantastique")
        #expect([TitleGenre]().line.isEmpty)
    }

    @Test func aTitleNobodyVotedForHasNoRating() {
        let unrated = Title(
            ref: TitleRef(kind: .movie, id: 1), name: "Nouveau", year: nil, overview: "",
            posterURL: nil, backdropURL: nil, rating: 0, voteCount: 0
        )
        #expect(unrated.ratingText == nil)
        #expect(unrated.caption == "Film")
        #expect(Title.sample(1).ratingText == "7,5")
    }

    @Test func shelfCaptionsFollowAndroid() {
        var upcoming = Title.sample(1)
        upcoming.releaseDate = "2026-03-12"
        #expect(upcoming.caption(in: .upcoming) == "12 mars 2026")
        #expect(Title.sample(1).caption(in: .upcoming) == "2020")
        #expect(Title.sample(1).caption(in: .trending) == "Film · 2020")
        #expect(Title.sample(1).caption(in: .nowPlaying) == "2020")
    }

    @Test func aMovieSheetShowsItsRuntime() {
        #expect(TitleSheet.sample(TitleRef(kind: .movie, id: 5)).metaLine == "Film · 2020 · 1 h 52")
    }

    @Test func aSeriesSheetShowsItsSeasons() {
        let sheet = TitleSheet.sample(TitleRef(kind: .series, id: 5), seasons: [.sample(1), .sample(2)])
        #expect(sheet.metaLine == "Série · 2020 · 2 saisons")
    }

    @Test func episodesAndSeasonsDescribeThemselves() {
        #expect(SeasonEntry.sample(1).metaLine == "2 épisodes · 12 avril 2019")
        #expect(SeasonEpisodes.sample(1).episodes.map(\.metaLine) == ["12 avril 2019 · 45 min", ""])
    }

    /// Une clé absente du catalogue de textes s'afficherait telle quelle.
    @Test func everyShelfHasAFrenchTitle() {
        let titles = DiscoverShelf.allCases.map { String(localized: $0.title) }
        #expect(Set(titles).count == DiscoverShelf.allCases.count)
        #expect(titles.allSatisfy { !$0.hasPrefix("discover.shelf.") })
    }
}
