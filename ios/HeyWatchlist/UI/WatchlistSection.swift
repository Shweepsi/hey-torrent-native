import SwiftUI

/// Zone d'actions de la fiche : deux bascules côte à côte, « Vu » à gauche et
/// « Watchlist » à droite, qui s'allument et s'éteignent au même endroit
/// (comme `WatchlistPanel` d'Android). L'état de la demande se lit dans la
/// pastille sous le titre ; la bande-annonce et Plex sont sur l'image.
///
/// « Watchlist » ajoute (en mode Plex : demande ; une série ouvre le choix des
/// saisons) ; allumée, elle propose de retirer, après confirmation. « Vu »
/// range le titre dans les « Déjà vus » ; allumé, il le remet à voir, sans
/// question. Une demande qui attend demande confirmation avant « Vu », qui la
/// retire. `seasons` : saisons de la fiche, `nil` tant qu'elle se charge (le
/// choix des saisons attend).
struct WatchlistSection: View {
    let title: Title
    let seasons: [SeasonEntry]?

    @Environment(WatchlistModel.self) private var watchlist
    @State private var picking = false
    @State private var confirmingRemove = false
    @State private var confirmingWatched = false

    private var entry: WatchlistEntry? { watchlist.entry(for: title.ref) }
    private var busy: Bool { watchlist.busy.contains(title.ref) }
    private var isSeries: Bool { title.kind == .series }
    private var choices: [SeasonEntry] { seasons ?? [] }
    private var watched: Bool { entry?.watched == true }
    /// Une demande est attachée (mode Plex) : son retrait se dit autrement.
    private var hasRequest: Bool { entry?.state != nil }
    private var removeTitle: LocalizedStringKey {
        hasRequest ? "watchlist.removeRequest.confirm.title" : "watchlist.remove.confirm.title"
    }
    private var removeAction: LocalizedStringKey {
        hasRequest ? "watchlist.removeRequest.confirm.action" : "watchlist.remove.confirm.action"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                watchedToggle
                watchlistToggle
            }
            if let entry, isSeries, !choices.isEmpty, !entry.watched {
                Button("watchlist.editSeasons") { picking = true }
                    .buttonStyle(.borderless)
                    .font(.subheadline.weight(.medium))
                    .disabled(busy)
            }
        }
        // Retour haptique d'iOS : succès à l'ajout, léger au retrait.
        .sensoryFeedback(trigger: entry != nil) { was, now in
            was == now ? nil : (now ? .success : .impact(weight: .light))
        }
        .sheet(isPresented: $picking) {
            SeasonPickerSheet(seasons: choices, initial: entry?.seasons) { chosen in
                picking = false
                Task { await watchlist.add(title, seasons: chosen) }
            }
        }
        .confirmationDialog(removeTitle, isPresented: $confirmingRemove, titleVisibility: .visible) {
            Button(removeAction, role: .destructive) {
                Task { await watchlist.remove(title.ref) }
            }
        } message: {
            if hasRequest {
                Text("watchlist.removeRequest.confirm.message")
            } else if watched {
                Text("watchlist.remove.confirm.watchedMessage")
            }
        }
        .confirmationDialog("watchlist.watchPending.confirm.title", isPresented: $confirmingWatched, titleVisibility: .visible) {
            Button("watchlist.markWatched") {
                Task { await watchlist.setWatched(title, watched: true) }
            }
        } message: {
            Text("watchlist.watchPending.confirm.message")
        }
    }

    /// « Vu » : verre neutre, puis vert allumé une fois le titre vu.
    @ViewBuilder
    private var watchedToggle: some View {
        let button = Button {
            if watched {
                Task { await watchlist.setWatched(title, watched: false) }
            } else if entry?.requestPending == true {
                confirmingWatched = true
            } else {
                Task { await watchlist.setWatched(title, watched: true) }
            }
        } label: {
            Label("watchlist.toggle.watched", systemImage: watched ? "eye.fill" : "eye")
                .frame(maxWidth: .infinity)
        }
        .controlSize(.large)
        .disabled(busy)
        .accessibilityAddTraits(watched ? .isSelected : [])
        .accessibilityHint(Text(LocalizedStringKey(watched ? "watchlist.toggle.watched.hintOn" : "watchlist.toggle.watched.hintOff")))
        if watched {
            button.buttonStyle(.glass).tint(HeyTheme.success).foregroundStyle(HeyTheme.success)
        } else {
            button.buttonStyle(.glass)
        }
    }

    /// « Watchlist » : bouton principal tant que le titre n'y est pas, puis allumé (bleu).
    @ViewBuilder
    private var watchlistToggle: some View {
        if entry != nil {
            Button {
                confirmingRemove = true
            } label: {
                Label("watchlist.toggle.watchlist", systemImage: "bookmark.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .tint(HeyTheme.primary)
            .foregroundStyle(HeyTheme.primary)
            .controlSize(.large)
            .disabled(busy)
            .accessibilityAddTraits(.isSelected)
            .accessibilityHint(Text("watchlist.toggle.watchlist.hintOn"))
        } else {
            Button {
                // Une série sans saison connue se demande entière.
                if isSeries && !choices.isEmpty {
                    picking = true
                } else {
                    Task { await watchlist.add(title, seasons: nil) }
                }
            } label: {
                Label("watchlist.toggle.watchlist", systemImage: "plus")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            .disabled(busy || (isSeries && seasons == nil))
            .accessibilityHint(Text("watchlist.toggle.watchlist.hintOff"))
        }
    }
}

/// Choix entre la série entière et des saisons précises. `initial` : saisons
/// déjà demandées (`nil` : série entière, ou première demande).
private struct SeasonPickerSheet: View {
    let seasons: [SeasonEntry]
    let onSubmit: ([Int]?) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var whole: Bool
    @State private var chosen: Set<Int>

    init(seasons: [SeasonEntry], initial: [Int]?, onSubmit: @escaping ([Int]?) -> Void) {
        self.seasons = seasons
        self.onSubmit = onSubmit
        _whole = State(initialValue: initial == nil)
        _chosen = State(initialValue: Set(initial ?? []))
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Toggle("watchlist.wholeSeries", isOn: Binding(
                        get: { whole },
                        set: { on in
                            whole = on
                            if on { chosen = [] }
                        }
                    ))
                }
                Section("detail.seasons.title") {
                    ForEach(seasons) { season in
                        Toggle(isOn: Binding(
                            get: { !whole && chosen.contains(season.number) },
                            set: { on in
                                whole = false
                                if on { chosen.insert(season.number) } else { chosen.remove(season.number) }
                            }
                        )) {
                            Text(verbatim: season.name)
                        }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(HeyBackground())
            // « Demander » pour un compte associé, « Ajouter » pour un compte libre.
            .navigationTitle("watchlist.chooseSeasons")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("watchlist.cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("watchlist.add.short") { onSubmit(whole ? nil : chosen.sorted()) }
                        .disabled(!whole && chosen.isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
