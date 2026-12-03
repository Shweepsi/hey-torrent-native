import AuthenticationServices
import SwiftUI

/// Réglages : prénom, adresse et compte Plex du compte, déconnexion, suppression du compte, version, contact, mentions.
struct SettingsView: View {
    let model: AccountModel
    let state: AccountModel.SignedIn
    @State private var confirmingDeletion = false

    var body: some View {
        NavigationStack {
            ZStack {
                HeyBackground()
                ScrollView {
                    GlassEffectContainer(spacing: 12) {
                        VStack(alignment: .leading, spacing: 16) {
                            accountCard
                            // Même ordre qu'Android : « Suggestions de l’IA » avant les notifications.
                            assistantCard
                            NotificationsCard(plexMode: state.profile.plexMode)
                            if let failure = state.failure {
                                Text(failure.message)
                                    .foregroundStyle(HeyTheme.error)
                            }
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
                            if !state.coreVersion.isEmpty {
                                Text("settings.version \(state.coreVersion)")
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            }
                            if let privacyURL {
                                Link(destination: privacyURL) {
                                    Text("settings.privacy").frame(maxWidth: .infinity)
                                }
                                .buttonStyle(.glass)
                                .controlSize(.large)
                            }
                            if let email = model.service.contactEmail {
                                ContactButton(email: email, subject: String(localized: "contact.subject")) {
                                    Text("settings.contact").frame(maxWidth: .infinity)
                                }
                                .buttonStyle(.glass)
                                .controlSize(.large)
                            }
                            Text("settings.tmdbNotice")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .padding(24)
                }
                .revealsTabBarOnScrollUp()
            }
            .navigationTitle("tab.settings")
            .refreshable { await model.refresh() }
            .sheet(isPresented: $confirmingDeletion) {
                DeleteAccountSheet(model: model, state: state, isPresented: $confirmingDeletion)
                    .presentationDetents([.medium])
            }
        }
    }

    /// Politique de confidentialité, adresse construite par le cœur ; absente
    /// si l'adresse du serveur n'est pas réglée.
    private var privacyURL: URL? {
        let base = Bundle.main.object(forInfoDictionaryKey: "HeyWatchlistAPIURL") as? String ?? ""
        return HeyWatchlist.privacyPolicyUrl(baseUrl: base).flatMap(URL.init(string:))
    }

    /// Accord pour les choix de l'assistant, proposé aux comptes reliés à Plex.
    /// « Suggestions de l’IA » sur une rangée : le nom, une phrase et l'interrupteur.
    private var assistantCard: some View {
        Toggle(isOn: Binding(
            get: { state.profile.aiConsent },
            set: { granted in Task { await model.setAiConsent(granted) } }
        )) {
            VStack(alignment: .leading, spacing: 2) {
                Text("settings.ai.title")
                    .font(.headline)
                Text("settings.ai.body")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
        .disabled(state.busy)
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 22))
    }

    private var accountCard: some View {
        HStack(spacing: 16) {
            ProfileBadge(name: state.profile.firstName)
            accountText
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
    }

    private var accountText: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let name = state.profile.firstName {
                Text("settings.hello \(name)")
                    .font(.title3.bold())
            } else {
                Text("settings.helloAnonymous")
                    .font(.title3.bold())
            }
            if let email = state.profile.email {
                Text(verbatim: email)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            if let plexName = state.profile.plexAccountName {
                Text("settings.plexAccount \(plexName)")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Pastille ronde à l'initiale du prénom (ou une silhouette), en dégradé, comme
/// Android. Décorative.
private struct ProfileBadge: View {
    let name: String?

    var body: some View {
        ZStack {
            Circle().fill(LinearGradient(
                colors: [HeyTheme.primary, HeyTheme.accent],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ))
            Circle().strokeBorder(Color.white.opacity(0.35), lineWidth: 1)
            if let initial = name?.trimmingCharacters(in: .whitespacesAndNewlines).first {
                Text(verbatim: String(initial).uppercased())
                    .font(.title2.bold())
            } else {
                Image(systemName: "person.fill").font(.title2)
            }
        }
        .foregroundStyle(.white)
        .frame(width: 56, height: 56)
        .accessibilityHidden(true)
    }
}

/// Confirmation de la suppression. Pour un compte Apple, la confirmation passe
/// par une nouvelle autorisation Apple, qui permet au serveur de la révoquer.
struct DeleteAccountSheet: View {
    let model: AccountModel
    let state: AccountModel.SignedIn
    @Binding var isPresented: Bool
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("delete.title")
                .font(.title2.bold())
            Text("delete.body")
                .foregroundStyle(.secondary)
            if state.profile.hasApple {
                Text("delete.appleHint")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                SignInWithAppleButton(.continue) { request in
                    request.requestedScopes = []
                } onCompletion: { result in
                    switch result {
                    case .success(let authorization):
                        let credential = authorization.credential as? ASAuthorizationAppleIDCredential
                        let code = credential?.authorizationCode.flatMap { String(data: $0, encoding: .utf8) }
                        isPresented = false
                        Task { await model.deleteAccount(appleAuthorizationCode: code) }
                    case .failure(let error):
                        isPresented = false
                        model.deletionAuthorizationFailed(cancelled: (error as? ASAuthorizationError)?.code == .canceled)
                    }
                }
                .signInWithAppleButtonStyle(colorScheme == .dark ? .white : .black)
                .frame(height: HeyTheme.appleButtonHeight)
            } else {
                Button(role: .destructive) {
                    isPresented = false
                    Task { await model.deleteAccount(appleAuthorizationCode: nil) }
                } label: {
                    Text("delete.confirm").frame(maxWidth: .infinity, minHeight: HeyTheme.besideAppleLabelHeight)
                }
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .tint(.red)
            }
            Button {
                isPresented = false
            } label: {
                Text("delete.cancel").frame(maxWidth: .infinity, minHeight: HeyTheme.besideAppleLabelHeight)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
        }
        .padding(24)
        .disabled(state.busy)
    }
}
