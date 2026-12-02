import SwiftUI

/// Notifications dans Réglages : ce qu'elles annoncent (« Disponible sur Plex »
/// en mode Plex, streaming et nouvelles saisons pour un compte libre), état de
/// la permission, et le chemin vers les réglages du téléphone quand elles sont
/// coupées.
struct NotificationsCard: View {
    let plexMode: Bool

    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @State private var allowed: Bool?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("settings.push.title")
                .font(.title2.bold())
            Text(bodyKey)
                .foregroundStyle(.secondary)
            if allowed == false {
                Button {
                    if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                } label: {
                    Text("settings.push.openSettings").frame(maxWidth: .infinity, minHeight: 34)
                }
                .buttonStyle(.glass)
            }
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
        .task(id: scenePhase) { allowed = await PushCenter.shared.isAllowed() }
    }

    private var bodyKey: LocalizedStringKey {
        if allowed == false { return "settings.push.denied" }
        return plexMode ? "settings.push.body" : "settings.push.body.personal"
    }
}
