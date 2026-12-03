import SwiftUI

/// Onglets de la barre : le dernier (recherche) s'affiche à part, dans sa bulle.
enum AppTab: Hashable {
    case discover
    case watchlist
    case settings
    case search
}

/// Découvrir, Watchlist, Réglages et la recherche (barre Liquid Glass du système).
struct MainTabView: View {
    let model: AccountModel
    let state: AccountModel.SignedIn
    let catalog: any CatalogClient

    @State private var selection = AppTab.discover
    /// Gardés ici, au-dessus des onglets : leurs données survivent aux changements d'onglet.
    @State private var discover: DiscoverModel
    @State private var search: SearchModel
    /// Partagée par l'onglet Watchlist et les fiches de tous les onglets.
    @State private var watchlist: WatchlistModel
    /// Demande d'accord fermée sans réponse : reposée au prochain lancement.
    @State private var consentLater = false
    /// Vrai quand on remonte : la barre reste déployée jusqu'au prochain défilement vers le bas.
    @State private var tabBarExpanded = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Compte libre avec un titre dans sa watchlist, accord IA répondu (ou remis à plus tard).
    private var freePushReady: Bool {
        !state.profile.plexMode && !watchlist.entries.isEmpty && (state.profile.aiConsentAnswered || consentLater)
    }

    /// `initialTab` et `search` : réglés par les captures des stores (StoreScreenshotTests).
    init(
        model: AccountModel,
        state: AccountModel.SignedIn,
        catalog: any CatalogClient,
        watchlist: any WatchlistClient,
        initialTab: AppTab = .discover,
        search: SearchModel? = nil
    ) {
        self.model = model
        self.state = state
        self.catalog = catalog
        _selection = State(initialValue: initialTab)
        _discover = State(initialValue: DiscoverModel(client: catalog))
        _search = State(initialValue: search ?? SearchModel(client: catalog))
        _watchlist = State(initialValue: WatchlistModel(client: watchlist, plexMode: state.profile.plexMode))
    }

    var body: some View {
        TabView(selection: $selection) {
            Tab("tab.discover", systemImage: "sparkles", value: AppTab.discover) {
                DiscoverView(model: discover, catalog: catalog)
            }
            Tab("tab.watchlist", systemImage: "bookmark", value: AppTab.watchlist) {
                WatchlistView(catalog: catalog)
            }
            Tab("tab.settings", systemImage: "gearshape", value: AppTab.settings) {
                SettingsView(model: model, state: state)
            }
            Tab("tab.search", systemImage: "magnifyingglass", value: AppTab.search, role: .search) {
                SearchView(model: search, catalog: catalog)
            }
        }
        // La barre se réduit quand on fait défiler vers le bas et revient dès
        // qu'on remonte un peu (`revealsTabBarOnScrollUp`), pas seulement en haut.
        .tabBarMinimizeBehavior(tabBarExpanded ? .never : .onScrollDown)
        .environment(\.tabBarReveal, TabBarReveal { expanded in
            if tabBarExpanded != expanded { tabBarExpanded = expanded }
        })
        .onChange(of: selection) { tabBarExpanded = false }
        .environment(watchlist)
        // À chaque arrivée sur les onglets : copie locale, puis synchronisation.
        .task { await watchlist.open() }
        // Retour dans l'app : le profil est relu (compte relié à Plex entre-temps par l'administrateur).
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await model.refresh() } }
        }
        // Accord pour « Suggestions de l’IA » : demandé de lui-même, jusqu'à une réponse. Un compte
        // libre ne le voit qu'après son premier ajout : avant, l'IA n'aurait rien sur quoi s'appuyer.
        .sheet(isPresented: Binding(
            get: { !state.profile.aiConsentAnswered && !consentLater && (state.profile.plexLinked || !watchlist.entries.isEmpty) },
            set: { shown in if !shown { consentLater = true } }
        )) {
            AiConsentSheet(plexLinked: state.profile.plexLinked, busy: state.busy) { granted in
                Task { await model.setAiConsent(granted) }
            }
            .presentationDetents([.medium])
        }
        // Compte libre : les notifications (arrivée en streaming, nouvelle saison) ne servent
        // qu'une fois un titre dans la watchlist ; la permission se demande alors, après l'accord IA.
        .task(id: freePushReady) {
            if freePushReady { await PushCenter.shared.start() }
        }
        // Échec de la watchlist : un message bref qui disparaît seul, comme sur
        // Android, plutôt qu'une alerte à fermer. La session expirée ramène déjà
        // à l'accueil : rien en plus.
        .overlay(alignment: .top) {
            if let failure = watchlist.message, failure != .signedOut {
                WatchlistToast(failure: failure) { watchlist.message = nil }
                    .id(failure)
            }
        }
        // « Réduire les animations » : le message apparaît et s'efface sans glisser.
        .animation(reduceMotion ? nil : .snappy, value: watchlist.message)
        .sensoryFeedback(.error, trigger: watchlist.message) { _, failure in
            failure != nil && failure != .signedOut
        }
    }
}

/// Message bref en haut de l'écran, lu par VoiceOver, effacé après quelques secondes.
private struct WatchlistToast: View {
    let failure: WatchlistFailure
    let dismiss: () -> Void

    var body: some View {
        Label {
            Text(failure.message)
        } icon: {
            Image(systemName: "exclamationmark.circle").foregroundStyle(HeyTheme.error)
        }
        .font(.subheadline.weight(.semibold))
        .padding(.horizontal, 18)
        .padding(.vertical, 12)
        .glassEffect(.regular, in: .capsule)
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .transition(.move(edge: .top).combined(with: .opacity))
        .onTapGesture(perform: dismiss)
        .task {
            AccessibilityNotification.Announcement(String(localized: failure.message)).post()
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled { dismiss() }
        }
    }
}
