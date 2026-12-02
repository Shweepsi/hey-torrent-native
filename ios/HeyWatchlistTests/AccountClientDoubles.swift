import Foundation

@testable import HeyWatchlist

extension Profile {
    static let camille = Profile(firstName: "Camille", isAdmin: false, hasApple: true)
    static let demo = Profile(firstName: "Démo", isAdmin: false, hasApple: false)
    static let camilleSuspended = Profile(firstName: "Camille", isAdmin: false, hasApple: true, access: .refused)
}

extension IdentityCredential {
    static let google = IdentityCredential(provider: .google, idToken: "jeton", nonce: "nonce", givenName: nil)
}

/// Doublure du compte, sans toucher au cœur natif. Les réponses se règlent
/// test par test ; les appels reçus sont notés.
actor FakeAccountClient: AccountClient {
    private let stored: Profile?
    private var refreshResult: Result<Profile, AccountFailure> = .failure(.network)
    private var signInResult: Result<Profile, AccountFailure> = .success(.camille)
    private var demoResult: Result<Profile, AccountFailure> = .success(.demo)
    private(set) var demoCodes: [String] = []
    private var deleteResult: Result<Void, AccountFailure> = .success(())
    private var googleIosClient = true
    private var consentResult: Result<Profile, AccountFailure> = .failure(.network)
    private(set) var consents: [Bool] = []
    private var postersResult: Result<[URL], AccountFailure> = .failure(.network)
    private(set) var postersReads = 0
    private(set) var deletedWithCode: String??
    private(set) var signedOut = false
    private var serviceResult = ServiceStatus()

    init(stored: Profile? = nil) {
        self.stored = stored
    }

    func set(refresh: Result<Profile, AccountFailure>) { refreshResult = refresh }
    func set(signIn: Result<Profile, AccountFailure>) { signInResult = signIn }
    func set(demo: Result<Profile, AccountFailure>) { demoResult = demo }
    func set(delete: Result<Void, AccountFailure>) { deleteResult = delete }
    func set(googleIosClient: Bool) { self.googleIosClient = googleIosClient }
    func set(consent: Result<Profile, AccountFailure>) { consentResult = consent }
    func set(posters: Result<[URL], AccountFailure>) { postersResult = posters }
    func set(service: ServiceStatus) { serviceResult = service }

    func coreVersion() async -> String { "0.2.0" }
    func currentUser() async throws -> Profile? { stored }
    func refreshProfile() async throws -> Profile { try refreshResult.get() }
    func newAppleNonce() async throws -> AppleNonce { AppleNonce(raw: "brut", sha256: "condense") }

    func beginGoogle() async throws -> GoogleAttempt {
        guard googleIosClient else { throw AccountFailure.providerUnavailable }
        return GoogleAttempt(
            url: URL(string: "https://accounts.google.com/o/oauth2/v2/auth")!,
            callbackScheme: "com.googleusercontent.apps.test",
            redirectUri: "com.googleusercontent.apps.test:/oauth2redirect",
            clientId: "test.apps.googleusercontent.com",
            state: "etat",
            codeVerifier: "verif",
            nonce: "nonce"
        )
    }

    func completeGoogle(_ attempt: GoogleAttempt, callback: URL) async throws -> IdentityCredential { .google }

    func signIn(_ credential: IdentityCredential) async throws -> Profile {
        try signInResult.get()
    }

    func signIn(demoCode: String) async throws -> Profile {
        demoCodes.append(demoCode)
        return try demoResult.get()
    }

    func signOut() async { signedOut = true }

    func deleteAccount(appleAuthorizationCode: String?) async throws {
        deletedWithCode = .some(appleAuthorizationCode)
        try deleteResult.get()
    }

    func setAiConsent(_ granted: Bool) async throws -> Profile {
        consents.append(granted)
        return try consentResult.get()
    }

    func serviceInfo() async -> ServiceStatus { serviceResult }

    func welcomePosters() async throws -> [URL] {
        postersReads += 1
        return try postersResult.get()
    }
}

/// Page web Google simulée : rend tout de suite une adresse de retour.
let fakeWebAuthentication: @Sendable (URL, String) async throws -> URL = { _, scheme in
    URL(string: "\(scheme):/oauth2redirect?state=etat&code=code")!
}
