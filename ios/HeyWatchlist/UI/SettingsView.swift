import AuthenticationServices
import SwiftUI

/// Réglages : prénom, adresse et compte Plex du compte, puis des groupes de
/// lignes (suggestions et notifications, contact et confidentialité,
/// déconnexion et suppression du compte), enfin la version et les mentions.
struct SettingsView: View {
    let model: AccountModel
    let state: AccountModel.SignedIn
    @State private var confirmingDeletion = false
    @State private var pushStatus: PushStatus?
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        NavigationStack {
            Form {
                Section { accountRow }
                    .listRowBackground(HeyTheme.fill)
                // Même ordre qu'Android : « Suggestions de l’IA » avant les notifications.
                Section {
                    assistantRow
                    NotificationsRow(plexMode: state.profile.plexMode, status: $pushStatus)
                }
                .listRowBackground(HeyTheme.fill)
                if let failure = state.failure {
                    Section {
                        Text(failure.message).foregroundStyle(HeyTheme.error)
                    }
                    .listRowBackground(HeyTheme.fill)
                }
                if privacyURL != nil || model.service.contactEmail != nil {
                    Section {
                        if let email = model.service.contactEmail {
                            ContactButton(email: email, subject: String(localized: "contact.subject")) {
                                Text("settings.contact")
                            }
                        }
                        if let privacyURL {
                            Link("settings.privacy", destination: privacyURL)
                        }
                    }
                    .listRowBackground(HeyTheme.fill)
                }
                Section {
                    Button("settings.signOut") {
                        Task { await model.signOut() }
                    }
                    Button("settings.delete", role: .destructive) {
                        confirmingDeletion = true
                    }
                } footer: {
                    Text(verbatim: notice)
                }
                .disabled(state.busy)
                .listRowBackground(HeyTheme.fill)
            }
            .scrollContentBackground(.hidden)
            .background(HeyBackground())
            .revealsTabBarOnScrollUp()
            .navigationTitle("tab.settings")
            .refreshable { await model.refresh() }
            // Relu à chaque retour dans l'app, donc en revenant des Réglages de l'iPhone.
            .task(id: scenePhase) { pushStatus = await PushCenter.shared.status() }
            .sheet(isPresented: $confirmingDeletion) {
                DeleteAccountSheet(model: model, state: state, isPresented: $confirmingDeletion)
                    .presentationDetents([.medium])
            }
        }
    }

    /// Version du cœur, une fois lue, et mention de TMDB.
    private var notice: String {
        let tmdb = String(localized: "settings.tmdbNotice")
        return state.coreVersion.isEmpty ? tmdb : String(localized: "settings.version \(state.coreVersion)") + " " + tmdb
    }

    /// Politique de confidentialité, adresse construite par le cœur ; absente
    /// si l'adresse du serveur n'est pas réglée.
    private var privacyURL: URL? {
        let base = Bundle.main.object(forInfoDictionaryKey: "HeyWatchlistAPIURL") as? String ?? ""
        return HeyWatchlist.privacyPolicyUrl(baseUrl: base).flatMap(URL.init(string:))
    }

    /// Accord pour « Suggestions de l’IA », proposé à tout compte.
    private var assistantRow: some View {
        Toggle(isOn: Binding(
            get: { state.profile.aiConsent },
            set: { granted in Task { await model.setAiConsent(granted) } }
        )) {
            SettingsRowLabel(title: "settings.ai.title", subtitle: "settings.ai.body") {
                AiMark(size: 13)
            }
        }
        .disabled(state.busy)
    }

    private var accountRow: some View {
        HStack(spacing: 16) {
            ProfileBadge(name: state.profile.firstName)
            accountText
        }
        .padding(.vertical, 6)
    }

    private var accountText: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let name = state.profile.firstName {
                Text("settings.hello \(name)")
                    .font(.title2.bold())
            } else {
                Text("settings.helloAnonymous")
                    .font(.title2.bold())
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

/// Libellé d'une ligne : une pastille carrée comme dans les Réglages de
/// l'iPhone, le nom, puis ce que la ligne apporte.
struct SettingsRowLabel<Icon: View>: View {
    let title: LocalizedStringKey
    let subtitle: LocalizedStringKey
    @ViewBuilder let icon: Icon

    var body: some View {
        HStack(spacing: 14) {
            icon
                .foregroundStyle(HeyTheme.primary)
                .frame(width: 32, height: 32)
                .background(HeyTheme.primary.opacity(0.16), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                Text(subtitle)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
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
                    Text("delete.confirm").frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .tint(.red)
            }
            Button {
                isPresented = false
            } label: {
                Text("delete.cancel").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .controlSize(.large)
        }
        .padding(24)
        .disabled(state.busy)
    }
}
