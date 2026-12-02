package app.heywatchlist.ui.settings

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.heywatchlist.R
import app.heywatchlist.push.PushSetup
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyStatusLine
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.StatusKind
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Notifications dans Réglages : ce qu'elles annoncent (« Disponible sur Plex »
 * en mode Plex, streaming et nouvelles saisons pour un compte libre), si le
 * téléphone les autorise, et un bouton vers les réglages du téléphone quand
 * elles sont coupées. L'état est relu à chaque retour dans l'app, donc en
 * revenant de ces réglages.
 */
@Composable
fun NotificationsCard(plexMode: Boolean) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = notificationsAllowed(context)
        onPauseOrDispose { }
    }
    NotificationsCardContent(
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
internal fun NotificationsCardContent(configured: Boolean, allowed: Boolean, plexMode: Boolean, onOpenSettings: () -> Unit) {
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeyText(text = stringResource(R.string.settings_push_title), style = HeyTheme.typography.title)
            if (configured) {
                HeyStatusLine(
                    text = stringResource(if (allowed) R.string.settings_push_state_on else R.string.settings_push_state_off),
                    kind = if (allowed) StatusKind.Success else StatusKind.Failure,
                )
            }
            @StringRes val bodyRes = when {
                !configured -> R.string.settings_push_unavailable
                !allowed -> R.string.settings_push_denied
                plexMode -> R.string.settings_push_body
                else -> R.string.settings_push_body_personal
            }
            HeyText(text = stringResource(bodyRes), color = HeyTheme.colors.onBackgroundMuted)
            if (configured && !allowed) {
                HeyButton(
                    text = stringResource(R.string.settings_push_open_settings),
                    kind = HeyButtonKind.Secondary,
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
