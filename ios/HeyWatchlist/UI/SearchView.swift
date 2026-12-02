import SwiftUI

/// Onglet Rechercher (bulle séparée de la barre d'onglets, iOS 26) : les
/// résultats se mettent à jour pendant la frappe. Le bouton de la barre envoie
/// la phrase saisie à l'IA, qui propose des titres.
struct SearchView: View {
    @Bindable var model: SearchModel
    let catalog: any CatalogClient

    @Namespace private var zoom
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        NavigationStack {
            ZStack {
                HeyBackground()
                content
            }
            .navigationTitle("tab.search")
            .searchable(text: $model.query, prompt: Text("search.prompt"))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        model.askAssistant()
                    } label: {
                        aiLabel
                    }
                    .accessibilityLabel("search.ask")
                    .disabled(model.query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .titleDestination(client: catalog, zoom: zoom)
        }
    }

    /// Le libellé « IA » du bouton. Il s'éclaircit et se rallume seulement pendant
    /// que l'IA cherche, et pas sous « Réduire les animations ».
    @ViewBuilder
    private var aiLabel: some View {
        let mark = Text("ai.mark")
            .font(.custom("PlusJakartaSans-ExtraBold", size: 16, relativeTo: .body))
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
            ContentUnavailableView(
                "search.idle.title",
                systemImage: "magnifyingglass",
                description: Text("search.idle.description")
            )
        case .failed(let failure):
            ScrollView {
                FailureCard(failure: failure) { Task { await model.pager.retry() } }
                    .padding(16)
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
                        Text("search.ask.empty \(model.query.trimmingCharacters(in: .whitespacesAndNewlines))")
                    } else {
                        Text("search.empty.description \(model.query.trimmingCharacters(in: .whitespacesAndNewlines))")
                    }
                }
            }
        }
    }

    private var results: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                if model.asked {
                    Text("search.ask.caption")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 16)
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
