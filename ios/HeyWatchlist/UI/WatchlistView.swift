import SwiftUI

/// Onglet Watchlist : mes titres et l'état de chaque demande, la plus récente
/// d'abord. Une ligne ouvre la fiche, où l'on change les saisons ou retire le
/// titre. Chaque titre à voir se marque « Vu » d’un geste (une demande qui
/// attend, après confirmation), et les « Déjà vus » suivent, dans leur section.
struct WatchlistView: View {
    let catalog: any CatalogClient

    @Environment(WatchlistModel.self) private var watchlist
    @Namespace private var zoom
    /// Demande qui attend, à confirmer avant de la marquer « Vu » (cela la retire).
    @State private var pendingWatch: WatchlistEntry?

    var body: some View {
        NavigationStack {
            ZStack {
                HeyBackground()
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 12) {
                        if watchlist.offline {
                            StaleBanner(text: "watchlist.offline")
                        }
                        content
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                }
                .scrollIndicators(.hidden)
                .revealsTabBarOnScrollUp()
            }
            .navigationTitle("tab.watchlist")
            .refreshable { await watchlist.refresh() }
            .titleDestination(client: catalog, zoom: zoom)
            .confirmationDialog(
                "watchlist.watchPending.confirm.title",
                isPresented: Binding(get: { pendingWatch != nil }, set: { if !$0 { pendingWatch = nil } }),
                titleVisibility: .visible,
                presenting: pendingWatch
            ) { entry in
                Button("watchlist.markWatched") {
                    Task { await watchlist.setWatched(entry.title, watched: true) }
                }
            } message: { _ in
                Text("watchlist.watchPending.confirm.message")
            }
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
            VStack(spacing: 12) {
                Image(systemName: "bookmark")
                    .font(.system(size: 30, weight: .semibold))
                    .foregroundStyle(HeyTheme.primary)
                    .accessibilityHidden(true)
                Text(watchlist.plexMode ? "watchlist.empty" : "watchlist.empty.personal")
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .padding(20)
            .frame(maxWidth: .infinity)
            .glassEffect(.regular, in: .rect(cornerRadius: 28))
        } else {
            // Le cœur range les titres à voir d'abord, puis les « Déjà vus ».
            let watched = watchlist.entries.filter(\.watched)
            ForEach(watchlist.entries.filter { !$0.watched }) { entry in
                row(entry, markable: true)
            }
            if !watched.isEmpty {
                Text("watchlist.section.watched")
                    .font(.title2.bold())
                    .padding(.top, 12)
                    .accessibilityAddTraits(.isHeader)
                ForEach(watched) { entry in
                    row(entry, markable: false)
                }
            }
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
                    // Sinon, une demande qui attend serait retirée : on demande d'abord.
                    if entry.hasSeasonsToSee {
                        Task { await watchlist.markSeasonsSeen(entry.ref) }
                    } else if entry.requestPending {
                        pendingWatch = entry
                    } else {
                        Task { await watchlist.setWatched(entry.title, watched: true) }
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
            PosterView(url: entry.posterURL, mark: entry.watched ? .seen : nil, compactMark: true, concentric: true)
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
