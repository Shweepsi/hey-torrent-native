import SwiftUI

/// Demande d'accord pour « Suggestions de l’IA », ouverte d'elle-même tant que la
/// personne n'a pas répondu. « Activer » ou « Non merci » sont gardés par le serveur ; fermer
/// la feuille remet la question à plus tard. Réglages permet de changer d'avis.
struct AiConsentSheet: View {
    /// Compte relié à Plex : l'historique Plex part aussi chez l'IA.
    let plexLinked: Bool
    let busy: Bool
    let onAnswer: (Bool) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("settings.ai.title")
                .font(.title2.bold())
            Text(plexLinked ? "consent.ai.body" : "consent.ai.body.watchlist")
                .foregroundStyle(.secondary)
            Button {
                onAnswer(true)
            } label: {
                Text("settings.ai.enable").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            Button {
                onAnswer(false)
            } label: {
                Text("consent.decline").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
        }
        .padding(24)
        .disabled(busy)
    }
}
