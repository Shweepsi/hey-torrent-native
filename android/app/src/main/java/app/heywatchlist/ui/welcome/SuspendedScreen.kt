package app.heywatchlist.ui.welcome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.account.AccountUiState
import app.heywatchlist.ui.account.AccountViewModel
import app.heywatchlist.ui.components.ContactButton
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.settings.DeleteDialog
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Compte suspendu par l'administrateur : rien d'autre de l'app n'est
 * accessible. L'accès est relu à chaque retour dans l'app ; l'adresse de
 * contact permet de signaler une erreur.
 */
@Composable
fun SuspendedScreen(state: AccountUiState.SignedIn, viewModel: AccountViewModel) {
    LifecycleResumeEffect(Unit) {
        viewModel.checkAccess()
        onPauseOrDispose { }
    }
    val posters by viewModel.welcomePosters.collectAsStateWithLifecycle()
    val service by viewModel.service.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadWelcomePosters() }
    SuspendedContent(
        state = state,
        contactEmail = service.contactEmail,
        posters = posters,
        onCheck = viewModel::checkAccess,
        onSignOut = viewModel::signOut,
        onDelete = viewModel::requestDeletion,
        onConfirmDelete = viewModel::confirmDeletion,
        onCancelDelete = viewModel::cancelDeletion,
    )
}

@Composable
internal fun SuspendedContent(
    state: AccountUiState.SignedIn,
    contactEmail: String?,
    onCheck: () -> Unit,
    onSignOut: () -> Unit,
    onDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    posters: List<String> = emptyList(),
) {
    WelcomeLayout(posters = posters) {
        StatusOrb()
        HeyText(
            text = stringResource(R.string.app_name),
            style = HeyTheme.typography.headline,
            color = HeyTheme.colors.onBackgroundMuted,
            modifier = Modifier.semantics { heading() },
        )
        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                HeyText(text = stringResource(R.string.suspended_title), style = HeyTheme.typography.title)
                HeyText(
                    text = stringResource(if (contactEmail != null) R.string.suspended_body_contact else R.string.suspended_body),
                    color = HeyTheme.colors.onBackgroundMuted,
                )
                contactEmail?.let { email ->
                    ContactButton(
                        email = email,
                        subject = stringResource(R.string.suspended_subject),
                        text = stringResource(R.string.contact_write),
                        kind = HeyButtonKind.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                HeyButton(
                    text = stringResource(if (state.checking) R.string.suspended_checking else R.string.suspended_check),
                    onClick = onCheck,
                    kind = HeyButtonKind.Secondary,
                    enabled = !state.checking && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.errorRes?.let { message ->
                    HeyText(
                        text = stringResource(message),
                        color = HeyTheme.colors.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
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
    }
    if (state.confirmingDeletion) {
        DeleteDialog(busy = state.busy, onConfirm = onConfirmDelete, onCancel = onCancelDelete)
    }
}

/** Pastille d'état en haut de l'écran : une croix, sans mouvement. */
@Composable
private fun StatusOrb() {
    Box(modifier = Modifier.size(88.dp), contentAlignment = Alignment.Center) {
        GlassSurface(modifier = Modifier.size(64.dp), shape = CircleShape) {
            HeyIcon(
                icon = HeyIcons.Close,
                contentDescription = null,
                tint = HeyTheme.colors.error,
                iconSize = 32.dp,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
