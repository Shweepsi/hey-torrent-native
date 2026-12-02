import SwiftUI

/// Racine de l'interface : mise à jour obligatoire si le serveur n'accepte
/// plus cette version, accueil tant qu'on n'est pas connecté, écran « compte
/// suspendu » si l'accès est retiré, sinon les onglets.
struct RootView: View {
    let model: AccountModel
    let catalog: any CatalogClient
    let watchlist: any WatchlistClient

    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ZStack {
            HeyBackground()
            if model.service.updateRequired {
                UpdateRequiredView(model: model)
            } else {
                switch model.state {
                case .starting:
                    // Lecture locale très courte : on garde le décor seul.
                    Color.clear
                case .signedOut(let state):
                    WelcomeView(model: model, state: state)
                case .signedIn(let state) where state.profile.access != .active:
                    SuspendedView(model: model, state: state)
                case .signedIn(let state):
                    // Un autre compte, ou le même passé en mode Plex ou libre : onglets neufs, rien
                    // de l'ancien (badges, watchlist, choix) ne reste affiché.
                    MainTabView(model: model, state: state, catalog: catalog, watchlist: watchlist)
                        .id("\(state.profile.id)-\(state.profile.plexMode)")
                        // Notifications « disponible » d'un compte associé (mode Plex), dès la
                        // connexion. Un compte libre est inscrit à son premier titre (MainTabView).
                        .task(id: state.profile.plexMode) {
                            if state.profile.plexMode { await PushCenter.shared.start() }
                        }
                }
            }
        }
        .task { await model.start() }
        .task { await model.readService() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await model.readService() } }
        }
    }
}
