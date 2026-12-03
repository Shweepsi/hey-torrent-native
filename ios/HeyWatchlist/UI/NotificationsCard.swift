import SwiftUI

/// Notifications dans Réglages : ce qu'elles annoncent (« Disponible sur Plex »
/// en mode Plex, streaming et nouvelles saisons pour un compte libre), si
/// l'iPhone les autorise, et le bouton qui les active : la question du système
/// si elle n'a pas encore été posée, sinon les Réglages de l'iPhone. L'état est
/// relu à chaque retour dans l'app, donc en revenant de ces Réglages.
struct NotificationsCard: View {
    let plexMode: Bool

    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @State private var status: PushStatus?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("settings.push.title")
                .font(.title2.bold())
            if let status {
                stateLabel(status)
            }
            Text(bodyKey)
                .foregroundStyle(.secondary)
            switch status {
            case .denied?:
                Button {
                    if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                } label: {
                    Text("settings.push.openSettings").frame(maxWidth: .infinity)
                }
                .buttonStyle(.glass)
                .controlSize(.large)
            case .notAsked?:
                Button {
                    Task {
                        await PushCenter.shared.start()
                        status = await PushCenter.shared.status()
                    }
                } label: {
                    Text("settings.push.enable").frame(maxWidth: .infinity)
                }
                .buttonStyle(.glass)
                .controlSize(.large)
            case .allowed?, nil:
                EmptyView()
            }
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
        .task(id: scenePhase) { status = await PushCenter.shared.status() }
    }

    /// Icône et texte en plus de la teinte : la couleur ne porte jamais seule l'information.
    @ViewBuilder
    private func stateLabel(_ status: PushStatus) -> some View {
        switch status {
        case .allowed:
            Label("settings.push.state.on", systemImage: "checkmark.circle.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(HeyTheme.success)
        case .notAsked:
            Label("settings.push.state.notAsked", systemImage: "bell.slash.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(HeyTheme.warning)
        case .denied:
            Label("settings.push.state.off", systemImage: "exclamationmark.circle.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(HeyTheme.error)
        }
    }

    private var bodyKey: LocalizedStringKey {
        switch status {
        case .denied?: "settings.push.denied"
        case .notAsked?: "settings.push.notAsked"
        case .allowed?, nil: plexMode ? "settings.push.body" : "settings.push.body.personal"
        }
    }
}
