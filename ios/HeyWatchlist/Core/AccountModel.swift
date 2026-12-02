import Foundation
import Observation

/// État de l'app vis-à-vis du compte : connexion, compte suspendu, Réglages, et
/// ce que le serveur dit à toutes les versions de l'app (`service`).
@MainActor
@Observable
final class AccountModel {
    enum State: Equatable, Sendable {
        /// Lecture de la session gardée sur l'appareil.
        case starting
        case signedOut(SignedOut)
        case signedIn(SignedIn)
    }

    struct SignedOut: Equatable, Sendable {
        var busy = false
        var failure: AccountFailure?
    }

    /// Connecté ; tant que `profile.access` n'est pas `.active`, l'app montre l'écran « compte suspendu ».
    struct SignedIn: Equatable, Sendable {
        var profile: Profile
        var coreVersion: String
        var busy = false
        /// Compte suspendu : relecture de l'accès en cours.
        var checking = false
        var failure: AccountFailure?
    }

    private(set) var state: State = .starting
    /// Nonce prêt pour le prochain « Se connecter avec Apple » (demande synchrone).
    private(set) var appleNonce: AppleNonce?
    /// Affiches du décor de l'accueil et de l'attente ; vide tant qu'elles ne
    /// sont pas lues (le mur est alors dessiné).
    private(set) var welcomePosters: [URL] = []
    private var postersRequested = false
    /// Mise à jour obligatoire et adresse de contact ; rien d'imposé tant que le serveur n'a pas répondu.
    private(set) var service = ServiceStatus()

    private let client: any AccountClient

    init(client: any AccountClient) {
        self.client = client
    }

    /// Relit la version minimale et le contact (au lancement, et à chaque retour dans l'app).
    func readService() async {
        service = await client.serviceInfo()
    }

    func start() async {
        guard state == .starting else { return }
        do {
            guard let profile = try await client.currentUser() else {
                await prepareSignedOut(SignedOut())
                return
            }
            state = .signedIn(SignedIn(profile: profile, coreVersion: await client.coreVersion()))
            await refresh()
        } catch {
            await prepareSignedOut(SignedOut(failure: AccountFailure(error)))
        }
    }

    /// Met à jour le prénom et l'accès ; sans réseau, on garde ce qu'on sait.
    func refresh() async {
        guard case .signedIn = state else { return }
        do {
            let profile = try await client.refreshProfile()
            if case .signedIn(var current) = state {
                current.profile = profile
                state = .signedIn(current)
            }
        } catch AccountFailure.signedOut {
            await prepareSignedOut(SignedOut(failure: .signedOut))
        } catch {}
    }

    /// Compte suspendu : la personne demande si son accès est revenu.
    func checkAccess() async {
        guard case .signedIn(var signedIn) = state, !signedIn.busy, !signedIn.checking else { return }
        signedIn.checking = true
        signedIn.failure = nil
        state = .signedIn(signedIn)
        do {
            signedIn.profile = try await client.refreshProfile()
        } catch AccountFailure.signedOut {
            await prepareSignedOut(SignedOut(failure: .signedOut))
            return
        } catch {
            signedIn.failure = AccountFailure(error)
        }
        signedIn.checking = false
        if case .signedIn = state { state = .signedIn(signedIn) }
    }

    /// Le catalogue a constaté que la session n'est plus valable (le cœur l'a
    /// déjà effacée) : retour à l'accueil, avec l'explication.
    func sessionExpired() async {
        guard case .signedIn = state else { return }
        await prepareSignedOut(SignedOut(failure: .signedOut))
    }

    /// Lit une fois les affiches du décor. Un échec est sans conséquence : le
    /// mur dessiné reste, et la lecture sera retentée au prochain affichage.
    func loadWelcomePosters() async {
        guard !postersRequested, welcomePosters.isEmpty else { return }
        postersRequested = true
        do {
            welcomePosters = try await client.welcomePosters()
        } catch {
            postersRequested = false
        }
    }

    private func prepareSignedOut(_ signedOut: SignedOut) async {
        state = .signedOut(signedOut)
        appleNonce = try? await client.newAppleNonce()
    }

    // MARK: Connexion

    /// Résultat de la fenêtre « Se connecter avec Apple ».
    func completeApple(idToken: String?, givenName: String?) async {
        guard let nonce = appleNonce, let idToken else {
            await fail(.invalidIdentity)
            return
        }
        let credential = IdentityCredential(provider: .apple, idToken: idToken, nonce: nonce.raw, givenName: givenName)
        await signIn(with: credential)
    }

    /// La fenêtre Apple a échoué ou a été fermée.
    func appleFailed(cancelled: Bool) async {
        await fail(cancelled ? .cancelled : .providerUnavailable)
    }

    /// Connexion Google : `authenticate` ouvre la page web du système et rend
    /// l'adresse de retour.
    func signInWithGoogle(authenticate: (URL, String) async throws -> URL) async {
        guard begin() else { return }
        do {
            let attempt = try await client.beginGoogle()
            let callback = try await authenticate(attempt.url, attempt.callbackScheme)
            let credential = try await client.completeGoogle(attempt, callback: callback)
            try await submit(credential)
        } catch {
            await fail(AccountFailure(error))
        }
    }

    /// Compte de démonstration des relecteurs des stores, ouvert par un code.
    func signIn(demoCode: String) async {
        guard begin() else { return }
        do {
            let profile = try await client.signIn(demoCode: demoCode)
            state = .signedIn(SignedIn(profile: profile, coreVersion: await client.coreVersion()))
        } catch {
            await fail(AccountFailure(error))
        }
    }

    private func signIn(with credential: IdentityCredential) async {
        guard begin() else { return }
        do {
            try await submit(credential)
        } catch {
            await fail(AccountFailure(error))
        }
    }

    private func submit(_ credential: IdentityCredential) async throws {
        let profile = try await client.signIn(credential)
        state = .signedIn(SignedIn(profile: profile, coreVersion: await client.coreVersion()))
    }

    /// Passe l'écran de connexion en « occupé » ; faux s'il l'était déjà.
    private func begin() -> Bool {
        guard case .signedOut(var signedOut) = state, !signedOut.busy else { return false }
        signedOut.busy = true
        signedOut.failure = nil
        state = .signedOut(signedOut)
        return true
    }

    private func fail(_ failure: AccountFailure) async {
        guard case .signedOut(var signedOut) = state else { return }
        signedOut.busy = false
        // Fenêtre fermée par la personne : pas de message.
        signedOut.failure = failure == .cancelled ? nil : failure
        state = .signedOut(signedOut)
        // Un nonce ne sert qu'une fois : on en prépare un autre.
        appleNonce = try? await client.newAppleNonce()
    }

    // MARK: Réglages

    func signOut() async {
        guard case .signedIn(var signedIn) = state, !signedIn.busy else { return }
        signedIn.busy = true
        state = .signedIn(signedIn)
        await client.signOut()
        await prepareSignedOut(SignedOut())
    }

    /// Supprime le compte ; `appleAuthorizationCode` vient d'une nouvelle
    /// autorisation Apple si le compte y est rattaché.
    func deleteAccount(appleAuthorizationCode: String?) async {
        guard case .signedIn(var signedIn) = state, !signedIn.busy else { return }
        signedIn.busy = true
        signedIn.failure = nil
        state = .signedIn(signedIn)
        do {
            try await client.deleteAccount(appleAuthorizationCode: appleAuthorizationCode)
            await prepareSignedOut(SignedOut())
        } catch AccountFailure.signedOut {
            await prepareSignedOut(SignedOut(failure: .signedOut))
        } catch {
            signedIn.busy = false
            signedIn.failure = AccountFailure(error)
            state = .signedIn(signedIn)
        }
    }

    /// Donne ou retire l'accord pour les choix de l'assistant.
    func setAiConsent(_ granted: Bool) async {
        guard case .signedIn(var signedIn) = state, !signedIn.busy else { return }
        signedIn.busy = true
        signedIn.failure = nil
        state = .signedIn(signedIn)
        do {
            signedIn.profile = try await client.setAiConsent(granted)
        } catch AccountFailure.signedOut {
            await prepareSignedOut(SignedOut(failure: .signedOut))
            return
        } catch {
            signedIn.failure = AccountFailure(error)
        }
        signedIn.busy = false
        state = .signedIn(signedIn)
    }

    /// L'autorisation Apple demandée avant la suppression a échoué.
    func deletionAuthorizationFailed(cancelled: Bool) {
        guard case .signedIn(var signedIn) = state, !cancelled else { return }
        signedIn.failure = .providerUnavailable
        state = .signedIn(signedIn)
    }
}
