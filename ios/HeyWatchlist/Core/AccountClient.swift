import Foundation

/// Accès à l'app : tout nouveau compte est actif ; l'administrateur peut le suspendre.
enum Access: Equatable, Sendable {
    case active
    /// Compte suspendu par l'administrateur, ou état inconnu d'une version future du serveur.
    case refused
}

/// Ce que l'interface affiche du compte connecté.
struct Profile: Equatable, Sendable {
    let firstName: String?
    let isAdmin: Bool
    /// Compte rattaché à Apple : la suppression demande une nouvelle autorisation Apple.
    let hasApple: Bool
    var access: Access = .active
    /// Compte associé par l'administrateur (mode Plex) : watchlist = demandes,
    /// « Sur Plex », notifications. Faux, par défaut : compte libre, rien de Plex.
    var plexMode = false
    /// L'administrateur a relié ce compte à un compte Plex.
    var plexLinked = false
    /// Accord pour confier la watchlist (et l'historique Plex) à l'assistant.
    var aiConsent = false
    /// Déjà répondu (oui ou non) à la demande d'accord : elle ne s'ouvre plus d'elle-même.
    var aiConsentAnswered = false
    /// Adresse e-mail du compte, si le fournisseur en a donné une.
    var email: String?
    /// Nom du compte Plex relié par l'administrateur.
    var plexAccountName: String?
    /// Identifiant du compte : un autre compte, c'est un autre écran Découvrir.
    var id = ""
}

/// Ce que le serveur dit aux apps, même sans compte.
struct ServiceStatus: Equatable, Sendable {
    /// Cette version de l'app n'est plus acceptée : seul l'écran de mise à jour s'affiche.
    var updateRequired = false
    /// Adresse de contact (Réglages, compte suspendu).
    var contactEmail: String?
}

/// Fournisseur d'identité. Distinct de l'`IdentityProvider` du cœur, compilé
/// dans le même module : seul `LiveAccountClient` connaît les deux.
enum SignInProvider: Equatable, Sendable {
    case apple
    case google
}

/// Jeton d'identité obtenu d'Apple ou de Google, à faire vérifier par le serveur.
struct IdentityCredential: Equatable, Sendable {
    let provider: SignInProvider
    let idToken: String
    /// Nonce brut ayant servi à obtenir ce jeton.
    let nonce: String
    let givenName: String?
}

/// Nonce d'une connexion Apple : Apple reçoit `sha256`, le serveur `raw`.
struct AppleNonce: Equatable, Sendable {
    let raw: String
    let sha256: String
}

/// Tentative de connexion Google en cours (page web du système).
struct GoogleAttempt: Equatable, Sendable {
    let url: URL
    let callbackScheme: String
    let redirectUri: String
    let clientId: String
    let state: String
    let codeVerifier: String
    let nonce: String
}

/// Seul point d'entrée de l'interface vers le compte géré par le cœur.
///
/// Les appels se font hors du fil principal ; l'implémentation réelle
/// (`LiveAccountClient`) parle à Rust, les tests utilisent une doublure.
/// Chaque erreur levée est une `AccountFailure`.
protocol AccountClient: Sendable {
    func coreVersion() async -> String
    /// Compte gardé sur l'appareil, sans réseau.
    func currentUser() async throws -> Profile?
    /// Profil à jour depuis le serveur.
    func refreshProfile() async throws -> Profile
    func newAppleNonce() async throws -> AppleNonce
    func beginGoogle() async throws -> GoogleAttempt
    func completeGoogle(_ attempt: GoogleAttempt, callback: URL) async throws -> IdentityCredential
    /// Une personne inconnue du serveur obtient un compte libre, actif tout de suite.
    func signIn(_ credential: IdentityCredential) async throws -> Profile
    /// Compte de démonstration, avec le code donné aux relecteurs des stores.
    func signIn(demoCode: String) async throws -> Profile
    /// Toujours réussie : la session locale est effacée même sans réseau.
    func signOut() async
    func deleteAccount(appleAuthorizationCode: String?) async throws
    /// Donne ou retire l'accord pour les choix de l'assistant.
    func setAiConsent(_ granted: Bool) async throws -> Profile
    /// Affiches en tendance pour le décor de l'accueil, sans compte.
    func welcomePosters() async throws -> [URL]
    /// Version minimale et contact, sans compte. Jamais en échec : sans réponse, rien n'est imposé.
    func serviceInfo() async -> ServiceStatus
}
