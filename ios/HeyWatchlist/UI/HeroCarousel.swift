import SwiftUI

/// Carrousel de tête de Découvrir : les premiers titres tendance, avec leur
/// fond d'écran. Le texte repose sur un dégradé sombre dans les deux thèmes,
/// comme Android, jamais directement sur l'image.
struct HeroCarousel: View {
    let titles: [Title]
    let zoom: Namespace.ID

    @State private var current: TitleRef?
    @State private var touching = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 12) {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 12) {
                    ForEach(titles) { title in
                        HeroCard(title: title, zoom: zoom)
                            .containerRelativeFrame(.horizontal) { length, _ in length * 0.9 }
                            .id(title.ref)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $current)
            .onScrollPhaseChange { _, phase in touching = phase == .interacting }
            // Avance seul toutes les 5 s ; s'arrête au toucher (le délai repart au relâchement)
            // et n'avance pas avec « Réduire les animations ».
            .task(id: touching) {
                guard !touching, !reduceMotion, titles.count > 1 else { return }
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(5))
                    if Task.isCancelled { return }
                    let index = titles.firstIndex { $0.ref == (current ?? titles.first?.ref) } ?? 0
                    withAnimation { current = titles[(index + 1) % titles.count].ref }
                }
            }
            .scrollIndicators(.hidden)
            .contentMargins(.horizontal, 20, for: .scrollContent)

            HStack(spacing: 6) {
                ForEach(titles) { title in
                    let active = title.ref == (current ?? titles.first?.ref)
                    // Le point de la page affichée s'allonge, en bleu, comme sur Android.
                    Capsule()
                        .fill(active ? HeyTheme.primary : Color.secondary.opacity(0.5))
                        .frame(width: active ? 20 : 6, height: 6)
                }
            }
            .accessibilityHidden(true)
        }
    }
}

private struct HeroCard: View {
    let title: Title
    let zoom: Namespace.ID

    @Environment(WatchlistModel.self) private var watchlist: WatchlistModel?

    private let shape = RoundedRectangle(cornerRadius: 28, style: .continuous)


    var body: some View {
        let route = TitleRoute(title, in: "hero")
        NavigationLink(value: route) {
            Color.clear
                .aspectRatio(16.0 / 9.0, contentMode: .fit)
                .overlay { RemoteImage(url: title.backdropURL) }
                .overlay { scrim }
                .overlay(alignment: .bottom) { caption }
                // Mêmes pastilles que sur les affiches.
                .overlay(alignment: .topLeading) { badge }
                .clipShape(shape)
                .overlay { shape.strokeBorder(HeyTheme.stroke, lineWidth: 1) }
                .matchedTransitionSource(id: route.source, in: zoom)
                .contentShape(shape)
        }
        .buttonStyle(.plain)
    }

    /// Le dégradé sombre d'Android (transparent, 55 %, 92 %), sur les 70 % du
    /// bas, en clair comme en sombre ; le texte est clair. Sous le texte, le
    /// voile atteint au moins 55 % : le blanc reste lisible sur une image claire
    /// (DESIGN.md, règle 3), à contrôler sur appareil.
    private var caption: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(verbatim: title.name)
                .font(.title2.bold())
                .lineLimit(2)
                .multilineTextAlignment(.leading)
            HStack(spacing: 12) {
                Text(verbatim: title.caption)
                RatingLabel(title: title, font: .subheadline)
            }
            .font(.subheadline)
        }
        .foregroundStyle(HeyTheme.onScrim)
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private var badge: some View {
        // « Vu » d'abord : la personne l'a dit.
        let mark = title.posterMark(in: watchlist)
        if mark == .seen {
            PosterMarkView(mark: .seen).padding(12)
        } else if title.onPlex {
            OnPlexBadge().padding(12)
        } else if title.isWaiting(in: watchlist) {
            PosterBadge(text: "badge.waiting", systemImage: "clock").padding(12)
        } else if let mark {
            PosterMarkView(mark: mark).padding(12)
        }
    }

    private var scrim: some View {
        GeometryReader { proxy in
            VStack(spacing: 0) {
                Spacer(minLength: 0)
                LinearGradient(
                    stops: [
                        .init(color: HeyTheme.scrim.opacity(0), location: 0),
                        .init(color: HeyTheme.scrim.opacity(0.55), location: 0.45),
                        .init(color: HeyTheme.scrim.opacity(0.92), location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: proxy.size.height * 0.7)
            }
        }
    }
}
