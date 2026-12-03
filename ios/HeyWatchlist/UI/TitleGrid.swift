import SwiftUI

/// Grille d'affiches à défilement infini (recherche, genre) : la page suivante
/// part quand l'une des dernières affiches apparaît. À poser dans un `ScrollView`.
struct TitleGrid: View {
    let pager: TitlePager
    let context: String
    let zoom: Namespace.ID

    @Environment(WatchlistModel.self) private var watchlist: WatchlistModel?

    var body: some View {
        // Les titres déjà vus ne sont pas proposés ; la page suivante vient quand même.
        let shown = pager.items.unseen(in: watchlist)
        VStack(spacing: 20) {
            LazyVGrid(columns: TitleGrid.columns, alignment: .leading, spacing: 20) {
                ForEach(shown) { title in
                    PosterCard(title: title, context: context, zoom: zoom)
                        .onAppear { pager.loadMoreIfNeeded(after: title, in: shown) }
                }
            }
            if shown.isEmpty {
                Color.clear.frame(height: 1).onAppear { pager.loadMore() }
            }
            if pager.isLoadingMore {
                ProgressView()
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .accessibilityLabel(Text("common.loading"))
            } else if let failure = pager.moreFailure {
                FailureCard(failure: failure) { pager.retryMore() }
            }
        }
        .padding(.horizontal, 20)
    }

    static var columns: [GridItem] {
        [GridItem(.adaptive(minimum: 104, maximum: 170), spacing: 14, alignment: .top)]
    }
}

/// Grille de squelettes, le temps de la première page.
struct TitleGridSkeleton: View {
    var body: some View {
        LazyVGrid(columns: TitleGrid.columns, alignment: .leading, spacing: 20) {
            ForEach(0..<9, id: \.self) { _ in
                PosterSkeleton()
            }
        }
        .padding(.horizontal, 20)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("common.loading"))
    }
}

/// Liste de résultats à défilement infini (recherche), comme Android : petite
/// affiche, nom, « Film · 2024 », note et début du synopsis. À poser dans un
/// `ScrollView`.
struct TitleRows: View {
    let pager: TitlePager
    let context: String
    let zoom: Namespace.ID

    var body: some View {
        LazyVStack(alignment: .leading, spacing: 12) {
            ForEach(pager.items) { title in
                TitleRow(title: title, context: context, zoom: zoom)
                    .onAppear { pager.loadMoreIfNeeded(after: title) }
            }
            if pager.isLoadingMore {
                ProgressView()
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .accessibilityLabel(Text("common.loading"))
            } else if let failure = pager.moreFailure {
                FailureCard(failure: failure) { pager.retryMore() }
            }
        }
        .padding(.horizontal, 20)
    }

    static let posterWidth: CGFloat = 72
}

private struct TitleRow: View {
    let title: Title
    let context: String
    let zoom: Namespace.ID

    @Environment(WatchlistModel.self) private var watchlist: WatchlistModel?

    var body: some View {
        let route = TitleRoute(title, in: context)
        let mark = title.posterMark(in: watchlist)
        NavigationLink(value: route) {
            HStack(alignment: .top, spacing: 12) {
                PosterView(url: title.posterURL, mark: mark, compactMark: true)
                    .frame(width: TitleRows.posterWidth)
                    .matchedTransitionSource(id: route.source, in: zoom)
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: title.name)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(2)
                    Text(verbatim: title.caption)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    RatingLabel(title: title)
                    if !title.overview.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Text(verbatim: title.overview)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(3)
                    }
                }
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.vertical, 4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(
            mark == .seen ? Text("badge.seen")
                : title.onPlex ? Text("badge.onPlex")
                : mark.map { Text($0.spokenLabel) } ?? Text(verbatim: "")
        )
    }
}

/// Squelettes de la liste de résultats, le temps de la première page.
struct TitleRowsSkeleton: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            ForEach(0..<6, id: \.self) { _ in
                HStack(alignment: .top, spacing: 12) {
                    SkeletonBlock(cornerRadius: 16)
                        .frame(width: TitleRows.posterWidth, height: TitleRows.posterWidth * 1.5)
                    VStack(alignment: .leading, spacing: 8) {
                        SkeletonBlock(cornerRadius: 6).frame(maxWidth: 180).frame(height: 16)
                        SkeletonBlock(cornerRadius: 6).frame(width: 90, height: 12)
                        SkeletonBlock(cornerRadius: 6).frame(height: 12)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
        }
        .padding(.horizontal, 20)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("common.loading"))
    }
}
