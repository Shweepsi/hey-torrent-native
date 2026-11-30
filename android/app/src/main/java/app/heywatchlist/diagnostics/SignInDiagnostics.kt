package app.heywatchlist.diagnostics

import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Refus de Google à la connexion, envoyé à Crashlytics comme erreur non fatale :
 * l'écran ne dit que « pas disponible », la vraie réponse (type, code, message
 * des services Google) n'est visible que là. Ni jeton ni adresse : le Credential
 * Manager n'en met pas dans ses exceptions.
 */
object SignInDiagnostics {
    fun record(error: Throwable) {
        try {
            FirebaseCrashlytics.getInstance().recordException(error)
        } catch (_: IllegalStateException) {
            // Firebase non initialisé (compilation sans réglages) : rien à envoyer.
        }
    }
}
