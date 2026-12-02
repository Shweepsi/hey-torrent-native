package app.heywatchlist.core

import androidx.annotation.StringRes
import app.heywatchlist.R

/** Accès à l'app : tout nouveau compte est actif ; l'administrateur peut le suspendre. */
enum class Access {
    Active,

    /** Compte suspendu par l'administrateur, ou état inconnu d'une version future du serveur. */
    Refused,
}

/** Ce que l'interface affiche du compte connecté. */
data class Profile(
    val firstName: String?,
    val isAdmin: Boolean,
    val access: Access = Access.Active,
    /**
     * Compte associé par l'administrateur (mode Plex) : watchlist = demandes,
     * « Sur Plex », notifications. Faux, par défaut : compte libre, rien de Plex.
     */
    val plexMode: Boolean = false,
    /** L'administrateur a relié ce compte à un compte Plex : l'accord ci-dessous peut se donner. */
    val plexLinked: Boolean = false,
    /** Accord donné pour l'envoi de la watchlist (et de l'historique Plex) à Claude. */
    val aiConsent: Boolean = false,
    /** Déjà répondu (oui ou non) à la demande d'accord : elle ne s'ouvre plus d'elle-même. */
    val aiConsentAnswered: Boolean = false,
    /** Adresse e-mail du compte, si le fournisseur en a donné une. */
    val email: String? = null,
    /** Nom du compte Plex relié par l'administrateur. */
    val plexAccountName: String? = null,
    /** Identifiant du compte : un autre compte, c'est un autre écran Découvrir. */
    val id: String = "",
)

/** Ce que le serveur dit aux apps, même sans compte. */
data class ServiceInfo(
    /** Cette version de l'app n'est plus acceptée : seul l'écran de mise à jour s'affiche. */
    val updateRequired: Boolean = false,
    /** Adresse de contact (Réglages, compte suspendu, rapport de plantage). */
    val contactEmail: String? = null,
)

/** Jeton d'identité obtenu de Google, à faire vérifier par le serveur. */
data class IdentityCredential(
    val idToken: String,
    /** Nonce brut donné à Google pour obtenir ce jeton. */
    val nonce: String,
    val givenName: String?,
)

/**
 * Cause d'un échec, traduite en français par ressource. Indépendante des types
 * générés par UniFFI : les écrans et leurs tests JVM n'en dépendent pas.
 */
enum class AccountFailure(@param:StringRes val messageRes: Int) {
    Network(R.string.error_network),
    InvalidIdentity(R.string.error_invalid_identity),
    SignedOut(R.string.error_signed_out),
    ProviderUnavailable(R.string.error_provider_unavailable),
    Cancelled(R.string.error_cancelled),
    Server(R.string.error_server),

    /** Code de démonstration refusé, ou démonstration fermée sur ce serveur. */
    DemoCodeRefused(R.string.error_demo_code),

    /** Adresse du serveur absente de cette compilation de l'app. */
    NotConfigured(R.string.error_not_configured),

    /** La bibliothèque native n'a pas pu être chargée. */
    Unavailable(R.string.error_core_unavailable),
    Unknown(R.string.error_unknown),
}

class AccountFailureException(val failure: AccountFailure, cause: Throwable? = null) :
    Exception(failure.name, cause)

/**
 * Frontière entre l'interface et le compte géré par le cœur Rust. Chaque
 * méthode s'exécute hors du fil principal et lève [AccountFailureException].
 */
interface AccountGateway {
    /** Version du cœur, affichée dans Réglages. */
    suspend fun coreVersion(): String

    /** Compte gardé sur l'appareil, sans réseau. */
    suspend fun currentUser(): Profile?

    /** Profil à jour depuis le serveur. */
    suspend fun refreshProfile(): Profile

    /** Client « Application Web » de Google, ou `null` s'il n'est pas configuré. */
    suspend fun googleWebClientId(): String?

    /** Affiches en tendance (adresses d'images) pour le décor de l'accueil ; sans compte. */
    suspend fun welcomePosters(): List<String>

    /** Version minimale et contact ; sans compte. Jamais en échec : sans réponse, rien n'est imposé. */
    suspend fun serviceInfo(): ServiceInfo

    /** Nonce brut pour une nouvelle connexion. */
    suspend fun newNonce(): String

    /** Une personne inconnue du serveur obtient un compte libre, actif tout de suite. */
    suspend fun signIn(credential: IdentityCredential): Profile

    /** Compte de démonstration, avec le code donné aux relecteurs des stores. */
    suspend fun signInWithDemoCode(code: String): Profile

    /** Toujours réussie : la session locale est effacée même sans réseau. */
    suspend fun signOut()

    suspend fun deleteAccount()

    /** Donne ou retire l'accord pour les titres choisis par Claude ; rend le profil à jour. */
    suspend fun setAiConsent(granted: Boolean): Profile
}
