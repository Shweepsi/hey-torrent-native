import SwiftUI

/// Racine de l'interface : accueil tant qu'on n'est pas connecté, écran
/// d'attente tant que l'accès n'est pas accepté, sinon les onglets.
struct RootView: View {
    let model: AccountModel
    let catalog: any CatalogClient
    let watchlist: any WatchlistClient

    var body: some View {
        ZStack {
            HeyBackground()
            switch model.state {
            case .starting:
                // Lecture locale très courte : on garde le décor seul.
                Color.clear
            case .signedOut(let state):
                WelcomeView(model: model, state: state)
            case .signedIn(let state) where state.profile.access != .active:
                WaitingView(model: model, state: state)
            case .signedIn(let state):
                // Notifications « disponible » : seulement pour un compte associé (mode Plex).
                MainTabView(model: model, state: state, catalog: catalog, watchlist: watchlist)
                    .task(id: state.profile.plexMode) {
                        if state.profile.plexMode { await PushCenter.shared.start() }
                    }
            }
        }
        .task { await model.start() }
    }
}
