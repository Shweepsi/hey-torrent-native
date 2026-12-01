import AuthenticationServices
import SwiftUI

/// Accueil, sur le modèle d'Android (`WelcomeScreen.kt`) : le nom et
/// l'accroche, les trois atouts de l'app, ce qu'elle est (elle se connecte au
/// serveur personnel d'un proche) et connexion Apple ou Google. Un nouveau compte attend ensuite
/// d'être accepté (`WaitingView`). Un lien discret ouvre le compte de
/// démonstration des relecteurs d'Apple et de Google, avec le code des notes
/// de revue.
struct WelcomeView: View {
    let model: AccountModel
    let state: AccountModel.SignedOut

    @Environment(\.webAuthenticationSession) private var webAuthenticationSession
    @Environment(\.colorScheme) private var colorScheme
    @State private var enteringDemoCode = false

    var body: some View {
        GeometryReader { proxy in
            ScrollView {
                GlassEffectContainer(spacing: 12) {
                    VStack(alignment: .leading, spacing: 16) {
                        VStack(alignment: .leading, spacing: 8) {
                            Wordmark()
                            Text("welcome.tagline")
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(.secondary)
                        }
                        VStack(alignment: .leading, spacing: 16) {
                            FeatureRow(systemImage: "safari", text: "welcome.feature.discover")
                            FeatureRow(systemImage: "plus", text: "welcome.feature.request")
                            FeatureRow(systemImage: "sparkles", text: "welcome.feature.notify")
                            Text("welcome.accessNote")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                            signInButtons
                            if let failure = state.failure {
                                Text(failure.message)
                                    .foregroundStyle(HeyTheme.error)
                            }
                            Button("welcome.demo.link") { enteringDemoCode = true }
                                .font(.footnote)
                                .frame(maxWidth: .infinity)
                                .disabled(state.busy)
                        }
                        .padding(24)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .glassEffect(.regular, in: .rect(cornerRadius: 28))
                    }
                }
                .padding(24)
                // Posé en bas, à portée du pouce : le mur d'affiches reste visible au-dessus.
                .frame(maxWidth: .infinity, minHeight: proxy.size.height, alignment: .bottom)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background { PosterWall(posters: model.welcomePosters) }
        .task { await model.loadWelcomePosters() }
        .sheet(isPresented: $enteringDemoCode) {
            DemoCodeSheet(model: model, state: state)
                .presentationDetents([.medium])
        }
    }

    @ViewBuilder
    private var signInButtons: some View {
        SignInWithAppleButton(.continue) { request in
            request.requestedScopes = [.fullName, .email]
            request.nonce = model.appleNonce?.sha256
        } onCompletion: { result in
            Task { await handleApple(result) }
        }
        .signInWithAppleButtonStyle(colorScheme == .dark ? .white : .black)
        .frame(height: 50)
        .disabled(state.busy || model.appleNonce == nil)

        Button {
            Task { await signInWithGoogle() }
        } label: {
            Text(state.busy ? LocalizedStringKey("welcome.signingIn") : "welcome.google")
                .frame(maxWidth: .infinity, minHeight: 34)
        }
        .buttonStyle(.glass)
        .disabled(state.busy)
    }

    private func handleApple(_ result: Result<ASAuthorization, any Error>) async {
        switch result {
        case .success(let authorization):
            let credential = authorization.credential as? ASAuthorizationAppleIDCredential
            let token = credential?.identityToken.flatMap { String(data: $0, encoding: .utf8) }
            await model.completeApple(idToken: token, givenName: credential?.fullName?.givenName)
        case .failure(let error):
            await model.appleFailed(cancelled: (error as? ASAuthorizationError)?.code == .canceled)
        }
    }

    private func signInWithGoogle() async {
        let session = webAuthenticationSession
        await model.signInWithGoogle { url, scheme in
            do {
                // Session éphémère : rien n'est gardé dans Safari.
                return try await session.authenticate(
                    using: url,
                    callback: .customScheme(scheme),
                    preferredBrowserSession: .ephemeral,
                    additionalHeaderFields: [:]
                )
            } catch let error as ASWebAuthenticationSessionError where error.code == .canceledLogin {
                throw AccountFailure.cancelled
            } catch {
                throw AccountFailure.providerUnavailable
            }
        }
    }
}

/// Saisie du code de démonstration ; l'erreur éventuelle s'affiche dans la
/// feuille, qui se ferme d'elle-même une fois connecté (l'accueil disparaît).
private struct DemoCodeSheet: View {
    let model: AccountModel
    let state: AccountModel.SignedOut

    @State private var code = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("welcome.demo.title")
                .font(.title2.bold())
                .accessibilityAddTraits(.isHeader)
            Text("welcome.demo.body")
                .foregroundStyle(.secondary)
            TextField("welcome.demo.field", text: $code)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .submitLabel(.go)
                .onSubmit(submit)
                .padding(14)
                .glassEffect(.regular, in: .rect(cornerRadius: 16))
            if let failure = state.failure {
                Text(failure.message)
                    .foregroundStyle(HeyTheme.error)
            }
            Button(action: submit) {
                Text(state.busy ? LocalizedStringKey("welcome.signingIn") : "welcome.demo.submit")
                    .frame(maxWidth: .infinity, minHeight: 34)
            }
            .buttonStyle(.glassProminent)
            .disabled(state.busy || code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .padding(24)
    }

    private func submit() {
        guard !state.busy, !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        Task { await model.signIn(demoCode: code) }
    }
}

/// Un atout de l'app : icône dans une pastille teintée, et une phrase.
private struct FeatureRow: View {
    let systemImage: String
    let text: LocalizedStringKey

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: systemImage)
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(HeyTheme.primary)
                .frame(width: 40, height: 40)
                .background(HeyTheme.primary.opacity(0.16), in: Circle())
                .accessibilityHidden(true)
            Text(text)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// Titre de l'accueil : l'icône de l'app puis son nom, « Hey » dans le bleu de
/// l'icône et la suite dans la couleur du texte (comme sur Android). Police
/// Plus Jakarta Sans ExtraBold (licence OFL, `Resources/Fonts`).
private struct Wordmark: View {
    private static let prefix = "Hey"

    var body: some View {
        HStack(spacing: 12) {
            Image("BrandMark")
                .resizable()
                .frame(width: 44, height: 44)
                .clipShape(.rect(cornerRadius: 12))
                .accessibilityHidden(true)
            Text(name)
                .font(.custom("PlusJakartaSans-ExtraBold", size: 34, relativeTo: .largeTitle))
                .tracking(-0.7)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }

    private var name: AttributedString {
        var text = AttributedString(localized: "app.name")
        if let range = text.range(of: Self.prefix), range.lowerBound == text.startIndex {
            text[range].foregroundColor = HeyTheme.primary
        }
        return text
    }
}
