import SwiftUI

/// Genre choisi dans les pastilles de Découvrir.
struct GenreRoute: Hashable {
    let genre: TitleGenre
}

/// Onglet Découvrir : carrousel, pastilles de genres, puis une rangée par
/// liste du catalogue. Chaque rangée se charge, ou échoue, seule.
struct DiscoverView: View {
    let model: DiscoverModel
    let catalog: any CatalogClient

    @Namespace private var zoom
    @Environment(WatchlistModel.self) private var watchlist: WatchlistModel?

    var body: some View {
        NavigationStack {
            ZStack {
                HeyBackground()
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 28) {
                        if model.isStale {
                            StaleBanner()
                        }
                        hero
                        genreSection
                        if model.forYouPending, !model.personalRows.contains(.forYou) {
                            ShelfRow(
                                title: PersonalRow.forYou.title(chosenByAssistant: false),
                                context: "personal.forYou",
                                state: .loading,
                                zoom: zoom,
                                retry: {},
                                titleKnown: false
                            )
                        }
                        // Rien à proposer faute de watchlist : la place des rangées personnelles explique comment en avoir.
                        if emptyWatchlist, !model.forYouPending, !model.personalRows.contains(.forYou) {
                            StartCard()
                                .padding(.horizontal, 20)
                        }
                        // Une rangée lue mais vide disparaît (comme Android) au lieu d'un titre sans rien dessous.
                        ForEach(model.personalRows.filter { !unseenPersonal($0).isEmpty }, id: \.self) { row in
                            ShelfRow(
                                title: row.title(chosenByAssistant: model.chosenByAssistant),
                                context: "personal.\(row)",
                                state: .loaded(TitleList(items: unseenPersonal(row), totalPages: 1, stale: false)),
                                zoom: zoom,
                                retry: {}
                            )
                        }
                        ForEach(DiscoverShelf.allCases.filter { !isEmpty(unseen(model.state(of: $0))) }, id: \.self) { shelf in
                            ShelfRow(
                                title: shelf.title,
                                context: "shelf.\(shelf)",
                                state: unseen(model.state(of: shelf)),
                                zoom: zoom,
                                retry: { Task { await model.retry(shelf) } },
                                caption: { $0.caption(in: shelf) }
                            )
                        }
                    }
                    .padding(.vertical, 12)
                }
                .scrollIndicators(.hidden)
                .revealsTabBarOnScrollUp()
            }
            .navigationTitle("tab.discover")
            .refreshable { await model.refresh() }
            .task { await model.start() }
            .titleDestination(client: catalog, zoom: zoom)
            .navigationDestination(for: GenreRoute.self) { route in
                GenreView(route: route, client: catalog, zoom: zoom)
            }
        }
    }

    /// Watchlist lue et vide.
    private var emptyWatchlist: Bool {
        guard let watchlist else { return false }
        return watchlist.loaded && watchlist.entries.isEmpty
    }

    private func isEmpty(_ state: Loadable<TitleList>) -> Bool {
        if case .loaded(let list) = state { return list.items.isEmpty }
        return false
    }

    /// Les titres déjà vus ne sont pas proposés ici ; la recherche les garde.
    private var seen: Set<TitleRef> { watchlist?.seenRefs ?? [] }

    private func unseen(_ state: Loadable<TitleList>) -> Loadable<TitleList> {
        guard case .loaded(let list) = state else { return state }
        return .loaded(list.without(seen))
    }

    private func unseenPersonal(_ row: PersonalRow) -> [Title] {
        (model.personal[row] ?? []).unseen(in: watchlist)
    }

    @ViewBuilder
    private var hero: some View {
        switch model.state(of: .trending) {
        case .loading:
            HeroSkeleton()
        case .loaded:
            let heroes = model.heroTitles(hiding: seen)
            if !heroes.isEmpty {
                HeroCarousel(titles: heroes, zoom: zoom)
                    .accessibilityElement(children: .contain)
                    .accessibilityLabel(Text("discover.hero"))
            }
        case .failed:
            // L'échec s'affiche une fois, dans la rangée « Tendances ».
            EmptyView()
        }
    }

    private var genreSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("discover.genres")
                .font(.title2.bold())
                .padding(.horizontal, 20)
                .accessibilityAddTraits(.isHeader)
            switch model.genres {
            case .loading:
                SkeletonBlock(cornerRadius: 22)
                    .frame(height: 44)
                    .padding(.horizontal, 20)
            case .loaded(let genres):
                GenrePills(genres: genres)
            case .failed(let failure):
                FailureCard(failure: failure) { Task { await model.retryGenres() } }
                    .padding(.horizontal, 20)
            }
        }
    }
}

/// Watchlist vide : comment recevoir des suggestions.
private struct StartCard: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("discover.start.title")
                .font(.headline)
            Text("discover.start.body")
                .foregroundStyle(.secondary)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 22))
        .accessibilityElement(children: .combine)
    }
}

/// Une rangée : son titre, puis ses affiches, son squelette ou son échec.
private struct ShelfRow: View {
    let title: LocalizedStringResource
    /// Distingue les vignettes d'un même titre présent dans deux rangées.
    let context: String
    let state: Loadable<TitleList>
    let zoom: Namespace.ID
    let retry: () -> Void
    var caption: (Title) -> String = \.caption
    /// Faux : nom pas encore connu (« Pour toi » ou « Choisi pour toi »), masqué.
    var titleKnown = true

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title)
                .font(.title2.bold())
                .redacted(reason: titleKnown ? [] : .placeholder)
                .padding(.horizontal, 20)
                .accessibilityAddTraits(.isHeader)
            switch state {
            case .loading:
                PosterRowSkeleton()
            case .loaded(let list):
                PosterRow(titles: list.items, context: context, zoom: zoom, caption: caption)
            case .failed(let failure):
                FailureCard(failure: failure, retry: retry)
                    .padding(.horizontal, 20)
            }
        }
    }
}

/// Pastilles de genres de films. Un fond uni, pas de verre : elles défilent.
private struct GenrePills: View {
    let genres: [TitleGenre]

    var body: some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 10) {
                ForEach(genres) { genre in
                    NavigationLink(value: GenreRoute(genre: genre)) {
                        Text(verbatim: genre.name)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.primary)
                            .padding(.horizontal, 20)
                            .frame(minHeight: 44)
                            .background(HeyTheme.fill, in: Capsule())
                            .overlay { Capsule().strokeBorder(HeyTheme.stroke, lineWidth: 1) }
                            .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 20)
        }
        .scrollIndicators(.hidden)
    }
}
