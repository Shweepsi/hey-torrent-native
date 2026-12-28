package app.heywatchlist.ui.settings

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.heywatchlist.R
import app.heywatchlist.push.PushSetup
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyRow
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.IconBadge
import app.heywatchlist.ui.components.RowChevron
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Notifications dans Réglages, sur une ligne : ce qu'elles annoncent (arrivée
 * sur Plex, ou streaming et nouvelles saisons pour un compte libre), si le
 * téléphone les autorise, et ses réglages au toucher. L'état est relu à chaque
 * retour dans l'app, donc en revenant de ces réglages.
 */
@Composable
internal fun NotificationsRow(plexMode: Boolean) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = notificationsAllowed(context)
        onPauseOrDispose { }
    }
    NotificationsRowContent(
        configured = PushSetup.isConfigured,
        allowed = allowed,
        plexMode = plexMode,
        onOpenSettings = { context.startActivity(notificationSettingsIntent(context)) },
    )
}

/**
 * Le téléphone laisse l'app afficher des notifications : l'autorisation du
 * système (Android 13 et plus) et l'interrupteur de l'app, puis le canal des
 * alertes de la watchlist, que la personne peut couper à part.
 */
internal fun notificationsAllowed(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    if (!manager.areNotificationsEnabled()) return false
    return manager.getNotificationChannel(PushSetup.CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
}

private fun notificationSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

/** [configured] : cette version de l'app a de quoi recevoir des notifications (Firebase). */
@Composable
internal fun NotificationsRowContent(configured: Boolean, allowed: Boolean, plexMode: Boolean, onOpenSettings: () -> Unit) {
    @StringRes val subtitle = when {
        !configured -> R.string.settings_push_unavailable
        plexMode -> R.string.settings_push_body
        else -> R.string.settings_push_body_personal
    }
    HeyRow(
        title = stringResource(R.string.settings_push_title),
        subtitle = stringResource(subtitle),
        subtitleLines = 2,
        badge = { IconBadge(HeyIcons.Bell) },
        status = {
            if (configured) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeyText(
                        text = stringResource(if (allowed) R.string.settings_push_state_on else R.string.settings_push_state_off),
                        style = HeyTheme.typography.caption,
                        color = if (allowed) HeyTheme.colors.success else HeyTheme.colors.onBackgroundMuted,
                    )
                    RowChevron()
                }
            }
        },
        onClick = onOpenSettings.takeIf { configured },
    )
}
