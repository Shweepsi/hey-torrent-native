import SwiftUI

/// Les deux listes de l'onglet, au choix en tête.
enum WatchlistTab: Hashable {
    case toWatch
    case watched
}

/// Onglet Watchlist : « À voir », ou « Vus » en grille d'affiches. En mode Plex,
/// « À voir » sépare ce qui se regarde déjà (« Prêts à regarder ») de ce qui
/// attend. Une ligne ouvre la fiche, où l'on change les saisons ou retire le
/// titre. Seul un titre qui se regarde se marque « Vu » d'un geste ; pour un
/// titre en attente, cela se fait depuis sa fiche.
struct WatchlistView: View {
    let catalog: any CatalogClient
    @State private var tab: WatchlistTab

    @Environment(WatchlistModel.self) private var watchlist
    @Namespace private var zoom

    /// `initialTab` : réglé par les captures de revue (StoreScreenshotTests).
    init(catalog: any CatalogClient, initialTab: WatchlistTab = .toWatch) {
        self.catalog = catalog
        _tab = State(initialValue: initialTab)
    }

    var body: some View {
        NavigationStack {
            ZStack {
                HeyBackground()
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if watchlist.offline {
                            StaleBanner(text: "watchlist.offline")
                        }
                        content
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                }
                .scrollIndicators(.hidden)
                .revealsTabBarOnScrollUp()
            }
            .navigationTitle("tab.watchlist")
            .refreshable { await watchlist.refresh() }
            .titleDestination(client: catalog, zoom: zoom)
        }
    }

    @ViewBuilder
    private var content: some View {
        if !watchlist.loaded {
            // Lignes squelettes aux mesures des vraies : rien ne saute à l'arrivée des titres.
            VStack(spacing: 12) {
                ForEach(0..<3, id: \.self) { _ in WatchlistRowSkeleton() }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("common.loading"))
        } else if watchlist.entries.isEmpty {
            EmptyWatchlist(text: watchlist.plexMode ? "watchlist.empty" : "watchlist.empty.personal")
        } else {
            Picker("tab.watchlist", selection: $tab) {
                Text("watchlist.tab.toWatch").tag(WatchlistTab.toWatch)
                Text("watchlist.tab.watched").tag(WatchlistTab.watched)
            }
            .pickerStyle(.segmented)
            .padding(.bottom, 4)
            switch tab {
            case .toWatch: toWatch
            case .watched: watched
            }
        }
    }

    @ViewBuilder
    private var toWatch: some View {
        let entries = watchlist.entries.filter { !$0.watched }
        if entries.isEmpty {
            EmptyWatchlist(text: "watchlist.empty.toWatch")
        } else if watchlist.plexMode {
            section("watchlist.section.ready", entries.filter(\.readyToWatch), markable: true)
            section("watchlist.section.waiting", entries.filter { !$0.readyToWatch }, markable: false)
        } else {
            rows(entries, markable: true)
        }
    }

    @ViewBuilder
    private var watched: some View {
        let entries = watchlist.entries.filter(\.watched)
        if entries.isEmpty {
            EmptyWatchlist(text: "watchlist.empty.watched")
        } else {
            LazyVGrid(columns: TitleGrid.columns, alignment: .leading, spacing: 20) {
                ForEach(entries) { entry in
                    // Tout est vu ici : la date suffit, sans pastille.
                    PosterCard(
                        title: entry.title, context: "watched", zoom: zoom,
                        caption: entry.watchedAt.map(Formatting.day), badged: false
                    )
                }
            }
        }
    }

    /// Une partie de « À voir », sous son titre ; rien si elle est vide.
    @ViewBuilder
    private func section(_ header: LocalizedStringKey, _ entries: [WatchlistEntry], markable: Bool) -> some View {
        if !entries.isEmpty {
            Text(header)
                .font(.title2.bold())
                .padding(.top, 8)
                .accessibilityAddTraits(.isHeader)
            rows(entries, markable: markable)
        }
    }

    private func rows(_ entries: [WatchlistEntry], markable: Bool) -> some View {
        LazyVStack(spacing: 12) {
            ForEach(entries) { row($0, markable: markable) }
        }
    }

    /// `markable` : bouton « Vu » sur la ligne, à la place du chevron.
    private func row(_ entry: WatchlistEntry, markable: Bool) -> some View {
        let route = TitleRoute(entry.title, in: "watchlist")
        return NavigationLink(value: route) {
            WatchlistRow(entry: entry, markable: markable)
                .matchedTransitionSource(id: route.source, in: zoom)
        }
        .buttonStyle(.plain)
        .overlay(alignment: .trailing) {
            if markable {
                Button {
                    // Des saisons à voir, la suite attendue : elle reste demandée.
                    Task {
                        if entry.hasSeasonsToSee {
                            await watchlist.markSeasonsSeen(entry.ref)
                        } else {
                            await watchlist.setWatched(entry.title, watched: true)
                        }
                    }
                } label: {
                    // Le verre ajoute environ 6 pt de chaque côté (34 pt mesurés pour une ligne
                    // de 22) : 32 + 12 = 44 × 44, la cible minimale d'Apple.
                    Image(systemName: "eye")
                        .font(.body.weight(.semibold))
                        .frame(width: 32, height: 32)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .disabled(watchlist.busy.contains(entry.ref))
                .padding(.trailing, 10)
                .accessibilityLabel(Text("watchlist.markWatched.title \(entry.name)"))
            }
        }
    }
}

/// Rien à montrer dans cette liste : une phrase, sous le marque-page.
private struct EmptyWatchlist: View {
    let text: LocalizedStringKey

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: "bookmark")
                .font(.system(size: 30, weight: .semibold))
                .foregroundStyle(HeyTheme.primary)
                .accessibilityHidden(true)
            Text(text)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(20)
        .frame(maxWidth: .infinity)
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
    }
}

/// Ligne en attente de contenu, aux mesures de `WatchlistRow` (même carte, même vignette).
private struct WatchlistRowSkeleton: View {
    var body: some View {
        HStack(spacing: 14) {
            // Coin de la vignette : celui de la carte (20) moins la marge (10).
            SkeletonBlock(cornerRadius: 10)
                .frame(width: 64, height: 96)
            VStack(alignment: .leading, spacing: 10) {
                SkeletonBlock(cornerRadius: 5).frame(height: 14).padding(.trailing, 60)
                SkeletonBlock(cornerRadius: 5).frame(width: 96, height: 12)
                SkeletonBlock(cornerRadius: 11).frame(width: 88, height: 22)
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(HeyTheme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

/// Une ligne : vignette, titre, type et année, saisons, état de la demande.
/// `markable` : la place du bouton « Vu », posé par-dessus, remplace le chevron.
private struct WatchlistRow: View {
    let entry: WatchlistEntry
    let markable: Bool

    var body: some View {
        HStack(spacing: 14) {
            PosterView(url: entry.posterURL, concentric: true)
                .frame(width: 64)
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: entry.name)
                    .font(.headline)
                    .lineLimit(2)
                Text(verbatim: entry.title.caption)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                if let seasons = entry.seasonsText {
                    seasons.font(.footnote).foregroundStyle(.secondary)
                }
                StatePill(entry: entry)
                    .padding(.top, 2)
            }
            Spacer(minLength: 8)
            if markable {
                Color.clear.frame(width: 52, height: 44)
            } else {
                Image(systemName: "chevron.right")
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(HeyTheme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        // L'affiche suit ce coin : rayon de la carte moins la marge.
        .containerShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        .accessibilityElement(children: .combine)
    }
}
