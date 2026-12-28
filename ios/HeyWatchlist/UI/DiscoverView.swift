import SwiftUI

/// Onglet Découvrir : carrousel, puis une rangée par liste du catalogue. Chaque
/// rangée se charge, ou échoue, seule. Les genres sont dans la recherche.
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
                        if model.forYouPending, !model.personalRows.contains(.forYou) {
                            ShelfRow(
                                title: PersonalRow.forYou.title,
                                context: "personal.forYou",
                                state: .loading,
                                zoom: zoom,
                                retry: {}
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
                                title: row.title,
                                context: "personal.\(row)",
                                state: .loaded(TitleList(items: unseenPersonal(row), totalPages: 1, stale: false)),
                                zoom: zoom,
                                retry: {}
                            )
                        }
                        ForEach(DiscoverShelf.allCases.filter { !isEmpty(model.row($0, hiding: seen)) }, id: \.self) { shelf in
                            ShelfRow(
                                title: shelf.title,
                                context: "shelf.\(shelf)",
                                state: model.row(shelf, hiding: seen),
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
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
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

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title)
                .font(.title2.bold())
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
