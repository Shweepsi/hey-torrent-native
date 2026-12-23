import SwiftUI

/// Zone d'actions de la fiche : deux bascules côte à côte, « Vu » à gauche et
/// « Watchlist » à droite, qui s'allument et s'éteignent au même endroit
/// (comme `WatchlistPanel` d'Android). L'état de la demande se lit dans la
/// pastille sous le titre ; la bande-annonce et Plex sont dans « Où regarder ».
///
/// Trois états, une bascule allumée au plus : rien, à voir (« Watchlist »)
/// ou vu (« Vu »). « Watchlist » ajoute (en mode Plex : demande ; une série
/// ouvre le choix des saisons), remet à voir un titre vu, et, allumée, propose
/// de retirer après confirmation. « Vu » range le titre dans les « Déjà vus »
/// (une demande qui attend, après confirmation, car elle est retirée ; si des
/// saisons sont déjà sur Plex, elles seules passent en vu, sans question) ;
/// allumé, il retire la marque, sans question. Un appui pendant un envoi est
/// ignoré : les bascules ne grisent pas, elles ne clignotent donc pas.
/// `seasons` : saisons de la fiche, `nil` tant qu'elle se charge (le choix des
/// saisons attend).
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
    /// À voir : dans la watchlist et pas encore vu.
    private var inList: Bool { entry != nil && !watched }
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
            if inList, isSeries, !choices.isEmpty {
                Button("watchlist.editSeasons") {
                    if !busy { picking = true }
                }
                .buttonStyle(.borderless)
                .font(.subheadline.weight(.medium))
            }
        }
        // Retour haptique d'iOS : succès à l'ajout, léger au retrait.
        .sensoryFeedback(trigger: inList) { was, now in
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
            if busy {
                return
            } else if watched {
                // Le titre n'était plus « à voir » : il quitte la watchlist.
                Task { await watchlist.remove(title.ref) }
            } else if entry?.hasSeasonsToSee == true {
                // Des saisons à voir, la suite attendue : elle reste demandée.
                Task { await watchlist.markSeasonsSeen(title.ref) }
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
        if inList {
            Button {
                if !busy { confirmingRemove = true }
            } label: {
                Label("watchlist.toggle.watchlist", systemImage: "bookmark.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .tint(HeyTheme.primary)
            .foregroundStyle(HeyTheme.primary)
            .controlSize(.large)
            .accessibilityAddTraits(.isSelected)
            .accessibilityHint(Text("watchlist.toggle.watchlist.hintOn"))
        } else {
            Button {
                if busy {
                    return
                } else if watched, entry?.lacksSeason(of: choices) == true {
                    // Vu, mais d'autres saisons existent : on choisit la suite.
                    picking = true
                } else if watched {
                    // Vu, puis à revoir : remis à voir (en mode Plex, la demande revient).
                    Task { await watchlist.setWatched(title, watched: false) }
                } else if isSeries && !choices.isEmpty {
                    // Une série sans saison connue se demande entière.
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
            .disabled(!watched && isSeries && seasons == nil)
            .accessibilityHint(Text("watchlist.toggle.watchlist.hintOff"))
        }
    }
}

/// Choix des saisons : un interrupteur par saison, et « Tout cocher » / « Tout
/// décocher » en tête. Seules les saisons cochées comptent : une nouvelle
/// saison ne s'ajoute jamais seule. `initial` : saisons déjà choisies (`nil` :
/// première demande, ou ancienne « série entière » pas encore figée, tout coché).
private struct SeasonPickerSheet: View {
    let seasons: [SeasonEntry]
    let onSubmit: ([Int]) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Set<Int>

    init(seasons: [SeasonEntry], initial: [Int]?, onSubmit: @escaping ([Int]) -> Void) {
        self.seasons = seasons
        self.onSubmit = onSubmit
        _chosen = State(initialValue: Set(initial ?? seasons.map(\.number)))
    }

    private var allChosen: Bool {
        !seasons.isEmpty && seasons.allSatisfy { chosen.contains($0.number) }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button(allChosen ? "watchlist.selectNone" : "watchlist.selectAll") {
                        chosen = allChosen ? [] : Set(seasons.map(\.number))
                    }
                }
                Section("detail.seasons.title") {
                    ForEach(seasons) { season in
                        Toggle(isOn: Binding(
                            get: { chosen.contains(season.number) },
                            set: { on in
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
                    Button("watchlist.add.short") { onSubmit(chosen.sorted()) }
                        .disabled(chosen.isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
