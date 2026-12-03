import SwiftUI

/// Compte suspendu par l'administrateur : rien d'autre de l'app n'est
/// accessible. L'accès est relu à chaque retour dans l'app ; l'adresse de
/// contact permet de signaler une erreur.
struct SuspendedView: View {
    let model: AccountModel
    let state: AccountModel.SignedIn
    @State private var confirmingDeletion = false
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        BlockingLayout(posters: model.welcomePosters) {
            StatusOrb()
            Text("app.name")
                .font(.headline)
                .foregroundStyle(.secondary)
                .accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 16) {
                Text("suspended.title")
                    .font(.title3.weight(.semibold))
                Text(contactEmail == nil ? LocalizedStringKey("suspended.body") : "suspended.bodyContact")
                    .foregroundStyle(.secondary)
                if let contactEmail {
                    ContactButton(email: contactEmail, subject: String(localized: "suspended.subject")) {
                        Text("contact.write").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.glassProminent)
                    .controlSize(.large)
                }
                Button {
                    Task { await model.checkAccess() }
                } label: {
                    Text(state.checking ? LocalizedStringKey("suspended.checking") : "suspended.check")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.glass)
                .controlSize(.large)
                .disabled(state.checking || state.busy)
                if let failure = state.failure {
                    Text(failure.message)
                        .foregroundStyle(HeyTheme.error)
                }
            }
            .padding(24)
            .frame(maxWidth: .infinity, alignment: .leading)
            .glassEffect(.regular, in: .rect(cornerRadius: 28))

            Button {
                Task { await model.signOut() }
            } label: {
                Text("settings.signOut").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
            .disabled(state.busy)
            Button(role: .destructive) {
                confirmingDeletion = true
            } label: {
                Text("settings.delete").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
            .disabled(state.busy)
        }
        .task { await model.loadWelcomePosters() }
        .sheet(isPresented: $confirmingDeletion) {
            DeleteAccountSheet(model: model, state: state, isPresented: $confirmingDeletion)
                .presentationDetents([.medium])
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await model.checkAccess() } }
        }
    }

    private var contactEmail: String? { model.service.contactEmail }
}

/// Mise en page des écrans qui bloquent l'app (compte suspendu, mise à jour), comme l'accueil : le mur
/// d'affiches, et le contenu posé en bas, à portée du pouce.
struct BlockingLayout<Content: View>: View {
    let posters: [URL]
    @ViewBuilder let content: Content

    var body: some View {
        GeometryReader { proxy in
            ScrollView {
                GlassEffectContainer(spacing: 12) {
                    VStack(alignment: .leading, spacing: 16) {
                        content
                    }
                }
                .padding(24)
                .frame(maxWidth: .infinity, minHeight: proxy.size.height, alignment: .bottom)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background { PosterWall(posters: posters) }
    }
}

/// Pastille d'état en haut de l'écran (comme Android) : une croix, sans mouvement.
private struct StatusOrb: View {
    var body: some View {
        ZStack {
            Circle()
                .fill(HeyTheme.error.opacity(0.17))
                .scaleEffect(0.93)
            Image(systemName: "xmark")
                .font(.system(size: 28, weight: .semibold))
                .foregroundStyle(HeyTheme.error)
                .frame(width: 64, height: 64)
                .glassEffect(.regular, in: .circle)
        }
        .frame(width: 88, height: 88)
        .accessibilityHidden(true)
    }
}
