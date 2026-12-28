import SwiftUI

/// Notifications dans Réglages, sur une ligne : ce qu'elles annoncent (arrivée
/// sur Plex, ou streaming et nouvelles saisons pour un compte libre) et si
/// l'iPhone les autorise. Touchée, elle pose la question du système si elle ne
/// l'a pas encore été, sinon elle ouvre les Réglages de l'iPhone. L'état est
/// relu à chaque retour dans l'app, donc en revenant de ces Réglages.
struct NotificationsRow: View {
    let plexMode: Bool

    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @State private var status: PushStatus?

    var body: some View {
        Button(action: act) {
            HStack(spacing: 10) {
                SettingsRowLabel(
                    title: "settings.push.title",
                    subtitle: plexMode ? "settings.push.body" : "settings.push.body.personal"
                ) {
                    Image(systemName: "bell.fill").font(.subheadline)
                }
                Spacer(minLength: 0)
                stateLabel
            }
            .contentShape(Rectangle())
        }
        // Une ligne de réglage, pas un lien : texte aux couleurs normales.
        .tint(.primary)
        .task(id: scenePhase) { status = await PushCenter.shared.status() }
    }

    private func act() {
        switch status {
        case .notAsked?:
            Task {
                await PushCenter.shared.start()
                status = await PushCenter.shared.status()
            }
        case .allowed?, .denied?:
            if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
        case nil:
            break
        }
    }

    @ViewBuilder
    private var stateLabel: some View {
        switch status {
        case .allowed?: stateText("settings.push.state.on", color: HeyTheme.success)
        case .denied?: stateText("settings.push.state.off", color: .secondary)
        case .notAsked?: stateText("settings.push.enable", color: HeyTheme.primary)
        case nil: EmptyView()
        }
    }

    private func stateText(_ key: LocalizedStringKey, color: Color) -> some View {
        Text(key)
            .font(.subheadline)
            .foregroundStyle(color)
            .fixedSize()
    }
}
