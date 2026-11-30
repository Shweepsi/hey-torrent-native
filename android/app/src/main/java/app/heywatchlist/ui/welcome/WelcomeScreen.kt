package app.heywatchlist.ui.welcome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.auth.requestGoogleCredential
import app.heywatchlist.ui.account.AccountUiState
import app.heywatchlist.ui.account.AccountViewModel
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeySheet
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.HeyTextField
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Accueil : ce qu'est l'app (réservée aux invités ; ni Plex ni demandes,
 * choix du propriétaire) et connexion Google. Un nouveau compte attend
 * ensuite d'être accepté ([WaitingScreen]). Un lien discret ouvre le compte
 * de démonstration des relecteurs d'Apple et de Google, avec le code des
 * notes de revue.
 */
@Composable
fun WelcomeScreen(state: AccountUiState.SignedOut, viewModel: AccountViewModel) {
    val context = LocalContext.current
    val posters by viewModel.welcomePosters.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadWelcomePosters() }
    WelcomeContent(
        state = state,
        posters = posters,
        onGoogle = {
            viewModel.signInWithGoogle { clientId, nonce -> requestGoogleCredential(context, clientId, nonce) }
        },
        onDemoCode = viewModel::signInWithDemoCode,
    )
}

@Composable
internal fun WelcomeContent(
    state: AccountUiState.SignedOut,
    onGoogle: () -> Unit,
    posters: List<String> = emptyList(),
    onDemoCode: (String) -> Unit = {},
) {
    var demoOpen by rememberSaveable { mutableStateOf(false) }
    WelcomeLayout(posters = posters) {
        LogoMark()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HeyText(
                text = stringResource(R.string.app_name),
                style = HeyTheme.typography.display,
                modifier = Modifier.semantics { heading() },
            )
            HeyText(
                text = stringResource(R.string.welcome_tagline),
                style = HeyTheme.typography.title,
                color = HeyTheme.colors.onBackgroundMuted,
            )
        }
        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FeatureRow(icon = HeyIcons.Compass, text = stringResource(R.string.welcome_feature_discover))
                FeatureRow(icon = HeyIcons.Plus, text = stringResource(R.string.welcome_feature_request))
                FeatureRow(icon = HeyIcons.Bell, text = stringResource(R.string.welcome_feature_notify))
                HeyText(
                    text = stringResource(R.string.welcome_access_note),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
                HeyButton(
                    text = stringResource(if (state.busy) R.string.welcome_signing_in else R.string.welcome_google),
                    onClick = onGoogle,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.errorRes?.let { message ->
                    HeyText(
                        text = stringResource(message),
                        color = HeyTheme.colors.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                HeyButton(
                    text = stringResource(R.string.welcome_demo_link),
                    onClick = { demoOpen = true },
                    kind = HeyButtonKind.Link,
                    enabled = !state.busy,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (demoOpen) {
        DemoCodeSheet(state = state, onSubmit = onDemoCode, onDismiss = { demoOpen = false })
    }
}

/** Saisie du code de démonstration ; l'erreur éventuelle s'affiche dans la feuille. */
@Composable
private fun DemoCodeSheet(state: AccountUiState.SignedOut, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val submit = { if (code.isNotBlank() && !state.busy) onSubmit(code) }
    HeySheet(
        title = stringResource(R.string.welcome_demo_title),
        body = stringResource(R.string.welcome_demo_body),
        onDismiss = onDismiss,
    ) {
        HeyTextField(
            value = code,
            onValueChange = { code = it },
            placeholder = stringResource(R.string.welcome_demo_field),
            label = stringResource(R.string.welcome_demo_field),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        state.errorRes?.let { message ->
            HeyText(
                text = stringResource(message),
                color = HeyTheme.colors.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        HeyButton(
            text = stringResource(if (state.busy) R.string.welcome_signing_in else R.string.welcome_demo_submit),
            onClick = submit,
            enabled = code.isNotBlank() && !state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
