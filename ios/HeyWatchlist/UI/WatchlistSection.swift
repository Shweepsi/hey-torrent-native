import SwiftUI

/// Ajout à la watchlist sur la fiche : un bouton tant que le titre n'y est pas,
/// puis l'état de la demande. Une série se demande entière ou par saisons. Un
/// film déjà sur Plex affiche « Disponible sur Plex » à la place du bouton.
///
/// `seasons` : saisons de la fiche, `nil` tant qu'elle se charge (le choix des
/// saisons attend). `hasPlexLink` : la fiche montre « Ouvrir dans Plex » (à
/// côté de la bande-annonce), qui remplace alors « Disponible sur Plex ».
/// Compte libre : « Marquer comme vu » sous l'ajout ; un titre vu passe dans
/// les « Déjà vus » de la watchlist, et se remet à voir.
struct WatchlistSection: View {
    let title: Title
    let seasons: [SeasonEntry]?
    var hasPlexLink = false

    @Environment(WatchlistModel.self) private var watchlist
    @State private var picking = false

    private var entry: WatchlistEntry? { watchlist.entry(for: title.ref) }
    private var busy: Bool { watchlist.busy.contains(title.ref) }
    private var isSeries: Bool { title.kind == .series }
    private var choices: [SeasonEntry] { seasons ?? [] }
    /// Un film déjà sur Plex ne se demande pas. Une série, si : elle y est dès
    /// son premier épisode.
    private var alreadyOnPlex: Bool { title.onPlex && !isSeries }

    var body: some View {
        VStack(spacing: 12) {
            requestArea
            if !watchlist.plexMode { watchedButton }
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
    }

    @ViewBuilder
    private var requestArea: some View {
        Group {
            if let entry {
                inWatchlist(entry)
            } else if alreadyOnPlex {
                if !hasPlexLink { onPlexNotice }
            } else {
                Button {
                    // Une série sans saison connue se demande entière.
                    if isSeries && !choices.isEmpty {
                        picking = true
                    } else {
                        Task { await watchlist.add(title, seasons: nil) }
                    }
                } label: {
                    Label("watchlist.add", systemImage: "plus")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .disabled(busy || (isSeries && seasons == nil))
            }
        }
    }

    /// Compte libre : « Marquer comme vu », ou « Remettre à voir » pour un titre déjà vu.
    private var watchedButton: some View {
        let watched = entry?.watched == true
        return Button {
            Task { await watchlist.setWatched(title, watched: !watched) }
        } label: {
            Label(
                watched ? LocalizedStringKey("watchlist.unmarkWatched") : "watchlist.markWatched",
                systemImage: watched ? "bookmark" : "checkmark"
            )
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.glass)
        .controlSize(.large)
        .disabled(busy)
    }

    private var onPlexNotice: some View {
        Label {
            Text("detail.onPlex").font(.headline)
        } icon: {
            Image(systemName: "checkmark.circle.fill").font(.title2).foregroundStyle(HeyTheme.success)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(HeyTheme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }

    private func inWatchlist(_ entry: WatchlistEntry) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "checkmark.circle.fill")
                    .font(.title2)
                    .foregroundStyle(entry.watched ? HeyTheme.success : HeyTheme.primary)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(entry.watched ? LocalizedStringKey("watchlist.watched") : "watchlist.inList").font(.headline)
                    StatePill(entry: entry)
                    if let seasons = entry.seasonsText {
                        seasons.font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .accessibilityElement(children: .combine)
                Spacer(minLength: 0)
            }
            if isSeries && !choices.isEmpty && !entry.watched {
                Button {
                    picking = true
                } label: {
                    Text("watchlist.editSeasons").frame(maxWidth: .infinity)
                }
                .buttonStyle(.glass)
                .disabled(busy)
            }
            Button(role: .destructive) {
                Task { await watchlist.remove(title.ref) }
            } label: {
                Text("watchlist.remove").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .disabled(busy)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        // Fond uni : la fiche défile, pas de verre en mouvement (docs/DESIGN.md).
        .background(HeyTheme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

/// Choix entre la série entière et des saisons précises. `initial` : saisons
/// déjà demandées (`nil` : série entière, ou première demande).
private struct SeasonPickerSheet: View {
    let seasons: [SeasonEntry]
    let onSubmit: ([Int]?) -> Void

    @Environment(WatchlistModel.self) private var watchlist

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
            .navigationTitle(watchlist.plexMode ? "watchlist.chooseSeasons" : "watchlist.chooseSeasons.personal")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("watchlist.cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(watchlist.plexMode ? "watchlist.request" : "watchlist.add.short") { onSubmit(whole ? nil : chosen.sorted()) }
                        .disabled(!whole && chosen.isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
