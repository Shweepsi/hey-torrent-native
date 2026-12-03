import SwiftUI

/// Le serveur n'accepte plus cette version de l'app : seul cet écran
/// s'affiche. Il dit où trouver la nouvelle version ; l'App Store met
/// l'app à jour.
struct UpdateRequiredView: View {
    let model: AccountModel

    var body: some View {
        BlockingLayout(posters: model.welcomePosters) {
            Text("app.name")
                .font(.headline)
                .foregroundStyle(.secondary)
                .accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 16) {
                Text("update.title")
                    .font(.title2.weight(.semibold))
                Text("update.body")
                    .foregroundStyle(.secondary)
            }
            .padding(24)
            .frame(maxWidth: .infinity, alignment: .leading)
            .glassEffect(.regular, in: .rect(cornerRadius: 28))
        }
        .task { await model.loadWelcomePosters() }
    }
}
