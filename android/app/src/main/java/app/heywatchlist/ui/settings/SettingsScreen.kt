package app.heywatchlist.ui.settings

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.BuildConfig
import app.heywatchlist.EditionContent
import app.heywatchlist.R
import app.heywatchlist.ui.account.AccountUiState
import app.heywatchlist.ui.account.AccountViewModel
import app.heywatchlist.ui.components.ContactButton
import app.heywatchlist.ui.components.FloatingTopBar
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.LargeTitle
import app.heywatchlist.ui.components.LocalHazeState
import app.heywatchlist.ui.components.barsPadding
import app.heywatchlist.ui.components.scrolledFraction
import app.heywatchlist.ui.components.underBars
import app.heywatchlist.ui.theme.HeyTheme
import uniffi.heywatchlist_core.privacyPolicyUrl

/**
 * Réglages : prénom, adresse et compte Plex du compte, déconnexion, suppression
 * du compte, version, confidentialité, contact, mentions.
 */
@Composable
fun SettingsScreen(state: AccountUiState.SignedIn, viewModel: AccountViewModel) {
    // Adresse construite par le cœur ; absente si le serveur n'est pas réglé.
    val privacyUrl = remember { privacyPolicyUrl(BuildConfig.API_BASE_URL) }
    val service by viewModel.service.collectAsStateWithLifecycle()
    SettingsContent(
        state = state,
        privacyUrl = privacyUrl,
        contactEmail = service.contactEmail,
        onSignOut = viewModel::signOut,
        onDelete = viewModel::requestDeletion,
        onConfirmDelete = viewModel::confirmDeletion,
        onCancelDelete = viewModel::cancelDeletion,
        extras = {
            AssistantPicksCard(granted = state.profile.aiConsent, busy = state.busy, onChange = viewModel::setAiConsent)
            // Les notifications ne parlent que des demandes : comptes associés seulement.
            if (state.profile.plexMode) NotificationsCard()
            EditionContent.SettingsExtras(
                gateway = viewModel.gateway,
                isAdmin = state.profile.isAdmin,
                onProfileChanged = viewModel::profileChanged,
            )
        },
    )
}

@Composable
internal fun SettingsContent(
    state: AccountUiState.SignedIn,
    privacyUrl: String?,
    contactEmail: String?,
    onSignOut: () -> Unit,
    onDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    extras: @Composable () -> Unit = {},
) {
    val scroll = rememberScrollState()
    // Bord à bord : la page passe sous la barre du haut et sous la barre d'onglets, qui la floutent.
    Box(modifier = Modifier.fillMaxSize()) {
        SettingsPage(state, privacyUrl, contactEmail, scroll, onSignOut, onDelete, extras)
        FloatingTopBar(revealed = { scroll.scrolledFraction() })
    }
    if (state.confirmingDeletion) {
        DeleteDialog(busy = state.busy, onConfirm = onConfirmDelete, onCancel = onCancelDelete)
    }
}

@Composable
private fun SettingsPage(
    state: AccountUiState.SignedIn,
    privacyUrl: String?,
    contactEmail: String?,
    scroll: ScrollState,
    onSignOut: () -> Unit,
    onDelete: () -> Unit,
    extras: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .underBars(LocalHazeState.current)
            .verticalScroll(scroll)
            .padding(barsPadding(horizontal = 16.dp, top = 8.dp, bottom = 24.dp)),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LargeTitle(title = stringResource(R.string.tab_settings))
        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val name = state.profile.firstName
                ProfileBadge(name = name)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HeyText(
                        text = if (name != null) stringResource(R.string.settings_hello, name) else stringResource(R.string.settings_hello_anonymous),
                        style = HeyTheme.typography.title,
                    )
                    state.profile.email?.let { email ->
                        HeyText(
                            text = email,
                            style = HeyTheme.typography.caption,
                            color = HeyTheme.colors.onBackgroundMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    state.profile.plexAccountName?.let { name ->
                        HeyText(
                            text = stringResource(R.string.settings_plex_account, name),
                            style = HeyTheme.typography.caption,
                            color = HeyTheme.colors.onBackgroundMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        extras()
        state.errorRes?.let { message ->
            HeyText(
                text = stringResource(message),
                color = HeyTheme.colors.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        HeyButton(
            text = stringResource(R.string.settings_sign_out),
            onClick = onSignOut,
            kind = HeyButtonKind.Secondary,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        HeyButton(
            text = stringResource(R.string.settings_delete),
            onClick = onDelete,
            kind = HeyButtonKind.Danger,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.coreVersion.isNotEmpty()) {
            HeyText(
                text = stringResource(R.string.settings_version, state.coreVersion),
                color = HeyTheme.colors.onBackgroundMuted,
            )
        }
        privacyUrl?.let { url -> PrivacyButton(url) }
        contactEmail?.let { email ->
            ContactButton(
                email = email,
                subject = stringResource(R.string.contact_subject),
                text = stringResource(R.string.settings_contact),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HeyText(
            text = stringResource(R.string.settings_tmdb_notice),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
        )
    }
}

/**
 * « Choisi pour toi » sur une rangée : le nom, une phrase, et le bouton qui
 * donne ou retire l'accord (« Désactiver » dit que c'est activé). Montrée à
 * tout compte.
 */
@Composable
internal fun AssistantPicksCard(granted: Boolean, busy: Boolean, onChange: (Boolean) -> Unit) {
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                HeyText(text = stringResource(R.string.settings_ai_title), style = HeyTheme.typography.label)
                HeyText(
                    text = stringResource(R.string.settings_ai_body),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
            }
            HeyButton(
                text = stringResource(if (granted) R.string.settings_ai_disable else R.string.settings_ai_enable),
                onClick = { onChange(!granted) },
                kind = if (granted) HeyButtonKind.Secondary else HeyButtonKind.Primary,
                compact = true,
                enabled = !busy,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Pastille ronde à l'initiale du prénom (ou une silhouette), en dégradé. Décorative. */
@Composable
private fun ProfileBadge(name: String?) {
    val colors = HeyTheme.colors
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(colors.primary, colors.accent)))
            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val initial = name?.trim()?.take(1)?.uppercase()
        if (initial.isNullOrEmpty()) {
            HeyIcon(icon = HeyIcons.Person, contentDescription = null, tint = Color.White, iconSize = 28.dp)
        } else {
            HeyText(text = initial, style = HeyTheme.typography.headline, color = Color.White)
        }
    }
}

/**
 * Ouvre la politique de confidentialité dans un onglet du navigateur posé sur
 * l'app (Custom Tabs, convention Android) : « retour » ramène aux Réglages.
 */
@Composable
private fun PrivacyButton(url: String) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.settings_privacy_unavailable)
    HeyButton(
        text = stringResource(R.string.settings_privacy),
        onClick = {
            try {
                CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            }
        },
        kind = HeyButtonKind.Secondary,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun DeleteDialog(busy: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = { if (!busy) onCancel() }) {
        // Pas de décor derrière une fenêtre de dialogue : verre sans flou.
        GlassSurface(modifier = Modifier.fillMaxWidth(), hazeState = null) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                HeyText(text = stringResource(R.string.delete_title), style = HeyTheme.typography.title)
                HeyText(text = stringResource(R.string.delete_body), color = HeyTheme.colors.onBackgroundMuted)
                HeyButton(
                    text = stringResource(if (busy) R.string.delete_in_progress else R.string.delete_confirm),
                    onClick = onConfirm,
                    kind = HeyButtonKind.Danger,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                HeyButton(
                    text = stringResource(R.string.delete_cancel),
                    onClick = onCancel,
                    kind = HeyButtonKind.Secondary,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
