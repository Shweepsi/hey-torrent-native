package app.heywatchlist.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeySheet

/**
 * Demande d'accord pour « Suggestions de l’IA », ouverte d'elle-même tant que la
 * personne n'a pas répondu. « Activer » ou « Non merci » sont des réponses gardées par le
 * serveur ; fermer la feuille remet la question à plus tard. La carte de
 * Réglages permet toujours de changer d'avis.
 */
@Composable
fun AiConsentSheet(plexLinked: Boolean, busy: Boolean, onAnswer: (granted: Boolean) -> Unit, onLater: () -> Unit) {
    HeySheet(
        title = stringResource(R.string.settings_ai_title),
        // Ce qui part chez l'IA : l'historique Plex seulement pour un compte relié.
        body = stringResource(if (plexLinked) R.string.consent_ai_body else R.string.consent_ai_body_watchlist),
        onDismiss = onLater,
    ) {
        HeyButton(
            text = stringResource(R.string.settings_ai_enable),
            onClick = { onAnswer(true) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        HeyButton(
            text = stringResource(R.string.consent_decline),
            onClick = { onAnswer(false) },
            kind = HeyButtonKind.Link,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
