package app.heywatchlist

import androidx.compose.runtime.Composable
import app.heywatchlist.admin.AdminEntryCard
import app.heywatchlist.admin.BootstrapCard
import app.heywatchlist.core.AccountGateway
import app.heywatchlist.core.Profile

/**
 * Édition admin : ajoute dans Réglages l'entrée de l'espace admin (l'adresse
 * des webhooks Plex est dans ses réglages) ou, tant qu'aucun administrateur
 * n'existe, le code d'amorçage.
 */
object EditionContent {
    @Composable
    fun SettingsExtras(gateway: AccountGateway, isAdmin: Boolean, onProfileChanged: (Profile) -> Unit) {
        if (isAdmin) {
            AdminEntryCard()
        } else {
            BootstrapCard(gateway, onProfileChanged)
        }
    }
}
