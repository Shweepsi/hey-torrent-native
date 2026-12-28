import SwiftUI

/// Genre choisi dans la recherche.
struct GenreRoute: Hashable {
    let genre: TitleGenre
}

/// Onglet Rechercher (bulle séparée de la barre d'onglets, iOS 26). Champ vide :
/// quelques envies à demander à l'IA et les genres. Ensuite, les résultats se
/// mettent à jour pendant la frappe. Le bouton « Demander à l'IA », en haut des
/// résultats, envoie la phrase saisie à l'IA, qui propose des titres. Il n'est
/// pas dans la barre de navigation : iOS la masque pendant la recherche.
struct SearchView: View {
    @Bindable var model: SearchModel
    let catalog: any CatalogClient

    @Namespace private var zoom
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @FocusState private var typing: Bool

    var body: some View {
        NavigationStack {
            ZStack {
                HeyBackground()
                content
            }
            .navigationTitle("tab.search")
            .searchable(text: $model.query, prompt: Text("search.prompt"))
            .searchFocused($typing)
            .safeAreaInset(edge: .top, spacing: 0) {
                if canAsk {
                    askButton
                }
            }
            .task { await model.start() }
            .titleDestination(client: catalog, zoom: zoom)
            .navigationDestination(for: GenreRoute.self) { route in
                GenreView(route: route, client: catalog, zoom: zoom)
            }
        }
    }

    private var phrase: String {
        model.query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Le bouton de l'IA s'efface une fois qu'elle a répondu à cette phrase.
    private var canAsk: Bool {
        !phrase.isEmpty && (!model.asked || model.pager.phase == .loading)
    }

    /// Envoie la phrase à l'IA. Reste visible pendant que l'IA cherche (le
    /// libellé s'anime), désactivé tant que la réponse n'est pas là.
    private var askButton: some View {
        Button {
            model.askAssistant()
        } label: {
            HStack(spacing: 8) {
                aiLabel
                Text("search.ask")
            }
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.glass)
        .controlSize(.large)
        .disabled(model.asked && model.pager.phase == .loading)
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
    }

    /// Le libellé « IA » du bouton. Il s'éclaircit et se rallume seulement pendant
    /// que l'IA cherche, et pas sous « Réduire les animations ».
    @ViewBuilder
    private var aiLabel: some View {
        let mark = AiMark()
        if model.asked && model.pager.phase == .loading && !reduceMotion {
            mark.phaseAnimator([1.0, 0.55]) { view, opacity in
                view.opacity(opacity)
            } animation: { _ in
                .easeInOut(duration: 1)
            }
        } else {
            mark
        }
    }

    @ViewBuilder
    private var content: some View {
        let pager = model.pager
        switch pager.phase {
        case .idle:
            suggestions
        case .failed(let failure):
            ScrollView {
                FailureCard(failure: failure) { Task { await model.pager.retry() } }
                    .padding(20)
            }
        case .loading, .loaded:
            if !pager.items.isEmpty {
                // Pendant la frappe, les résultats du terme précédent restent,
                // estompés, jusqu'à la première page du nouveau terme.
                results.opacity(pager.phase == .loading ? 0.4 : 1)
            } else if pager.phase == .loading {
                ScrollView {
                    TitleRowsSkeleton().padding(.vertical, 12)
                }
                .scrollIndicators(.hidden)
            } else {
                ContentUnavailableView {
                    Label("search.empty.title", systemImage: "magnifyingglass")
                } description: {
                    if model.asked {
                        Text("search.ask.empty \(phrase)")
                    } else {
                        Text("search.empty.description \(phrase)")
                    }
                }
            }
        }
    }

    /// Champ vide : trois envies pour l'IA, puis les genres.
    private var suggestions: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                VStack(alignment: .leading, spacing: 12) {
                    heading("search.ideas")
                    IdeaRows { idea in
                        typing = false
                        model.ask(idea)
                    }
                }
                VStack(alignment: .leading, spacing: 12) {
                    heading("search.genres")
                    genres
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
        }
        .scrollIndicators(.hidden)
        .revealsTabBarOnScrollUp()
        .scrollDismissesKeyboard(.interactively)
    }

    private func heading(_ key: LocalizedStringKey) -> some View {
        Text(key)
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder
    private var genres: some View {
        switch model.genres {
        case .loading:
            SkeletonBlock(cornerRadius: 22).frame(height: 98)
        case .loaded(let genres):
            FlowLayout(spacing: 10) {
                ForEach(genres) { GenrePill(genre: $0) }
            }
        case .failed(let failure):
            FailureCard(failure: failure) { Task { await model.retryGenres() } }
        }
    }

    private var results: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                if model.asked {
                    Text("search.ask.caption")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 20)
                }
                TitleRows(pager: model.pager, context: "search", zoom: zoom)
            }
            .padding(.vertical, 12)
        }
        .scrollIndicators(.hidden)
        .revealsTabBarOnScrollUp()
        .scrollDismissesKeyboard(.interactively)
    }
}

/// Libellé « IA », en lettres : il remplace toute icône d'IA. Décoratif.
struct AiMark: View {
    var size: CGFloat = 16

    var body: some View {
        Text("ai.mark")
            .font(.custom("PlusJakartaSans-ExtraBold", size: size, relativeTo: .body))
            .accessibilityHidden(true)
    }
}

/// Envies toutes prêtes : une ligne chacune, touchée, elle part chez l'IA.
private struct IdeaRows: View {
    let onSelect: (String) -> Void

    private let ideas: [LocalizedStringResource] = ["search.idea.movie", "search.idea.tonight", "search.idea.series"]

    var body: some View {
        VStack(spacing: 0) {
            ForEach(ideas, id: \.key) { idea in
                if idea.key != ideas.first?.key {
                    Divider().padding(.leading, 52)
                }
                Button {
                    onSelect(String(localized: idea))
                } label: {
                    HStack(spacing: 14) {
                        AiMark().foregroundStyle(HeyTheme.primary).frame(width: 22)
                        Text(idea)
                        Spacer(minLength: 8)
                        Image(systemName: "chevron.right")
                            .foregroundStyle(.secondary)
                            .accessibilityHidden(true)
                    }
                    .padding(.horizontal, 16)
                    .frame(minHeight: 52)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .background(HeyTheme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

/// Pastille d'un genre de films. Un fond uni, pas de verre : elles défilent.
private struct GenrePill: View {
    let genre: TitleGenre

    var body: some View {
        NavigationLink(value: GenreRoute(genre: genre)) {
            Text(verbatim: genre.name)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.primary)
                .padding(.horizontal, 18)
                .frame(minHeight: 44)
                .background(HeyTheme.fill, in: Capsule())
                .overlay { Capsule().strokeBorder(HeyTheme.stroke, lineWidth: 1) }
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// Range ses vues de gauche à droite et passe à la ligne quand la place manque.
private struct FlowLayout: Layout {
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let placed = frames(of: subviews, width: proposal.width ?? .infinity)
        let widest = placed.map(\.maxX).max() ?? 0
        return CGSize(width: proposal.width ?? widest, height: placed.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (subview, frame) in zip(subviews, frames(of: subviews, width: bounds.width)) {
            subview.place(
                at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                proposal: ProposedViewSize(frame.size)
            )
        }
    }

    private func frames(of subviews: Subviews, width: CGFloat) -> [CGRect] {
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        return subviews.map { subview in
            let ideal = subview.sizeThatFits(.unspecified)
            // Un libellé plus large que l'écran (très grands caractères) passe sur deux lignes.
            let size = ideal.width > width ? subview.sizeThatFits(ProposedViewSize(width: width, height: nil)) : ideal
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            defer {
                x += size.width + spacing
                rowHeight = max(rowHeight, size.height)
            }
            return CGRect(origin: CGPoint(x: x, y: y), size: size)
        }
    }
}
