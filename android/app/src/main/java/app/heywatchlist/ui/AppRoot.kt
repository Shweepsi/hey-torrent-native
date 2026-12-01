package app.heywatchlist.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.heywatchlist.appServices
import app.heywatchlist.core.Access
import app.heywatchlist.core.CatalogGateway
import app.heywatchlist.core.WatchlistGateway
import app.heywatchlist.diagnostics.CrashReport
import app.heywatchlist.diagnostics.CrashReportPanel
import app.heywatchlist.push.PushRegistrationEffect
import app.heywatchlist.ui.account.AccountUiState
import app.heywatchlist.ui.account.AccountViewModel
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.main.MainScreen
import app.heywatchlist.ui.welcome.WaitingScreen
import app.heywatchlist.ui.welcome.WelcomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Racine de l'interface : accueil tant qu'on n'est pas connecté, écran
 * d'attente tant que l'accès n'est pas accepté, sinon les onglets.
 */
@Composable
fun AppRoot(
    viewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory),
    catalog: CatalogGateway = LocalContext.current.appServices.catalog,
    watchlist: WatchlistGateway = LocalContext.current.appServices.watchlist,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val animations = rememberAnimationsEnabled()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Lu tout de suite (petit fichier) : l'app reste en pause tant que le rapport
    // est affiché, sinon un plantage immédiat empêcherait de le copier.
    var crashReport by remember { mutableStateOf(runCatching { CrashReport.pending(context) }.getOrNull()) }
    // Notifications « disponible » : seulement pour un compte associé (mode
    // Plex) ; un compte libre n'a rien à recevoir. Hors du fondu : une seule fois.
    if ((state as? AccountUiState.SignedIn)?.profile?.plexMode == true) PushRegistrationEffect()
    AppBackdrop {
        val report = crashReport
        if (report != null) {
            // Après un plantage : le rapport passe devant tout, pour être copié.
            CrashReportPanel(report = report, onDismiss = {
                crashReport = null
                scope.launch(Dispatchers.IO) { runCatching { CrashReport.dismiss(context) } }
            })
        } else {
            // Fondu entre l'accueil, l'attente et les onglets ; pas entre deux états d'un même écran.
            AnimatedContent(
                targetState = state,
                contentKey = { it.screen },
                transitionSpec = {
                    if (animations && targetState.screen == MAIN_SCREEN) {
                        // Arrivée sur l'app (ouverture, connexion) : elle se lève doucement du bas
                        // en apparaissant, avec un très léger zoom.
                        val enter = tween<Float>(durationMillis = ENTRANCE_MILLIS, easing = FastOutSlowInEasing)
                        (
                            fadeIn(enter) +
                                scaleIn(enter, initialScale = ENTRANCE_SCALE) +
                                slideInVertically(
                                    tween(durationMillis = ENTRANCE_MILLIS, easing = FastOutSlowInEasing),
                                ) { it / ENTRANCE_SLIDE }
                            ) togetherWith fadeOut(tween(durationMillis = 200))
                    } else if (animations) {
                        fadeIn(tween(durationMillis = 320)) togetherWith fadeOut(tween(durationMillis = 200))
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                label = "root",
            ) { current ->
                RootScreen(current, viewModel, catalog, watchlist)
            }
        }
    }
}

private const val MAIN_SCREEN = 3
private const val ENTRANCE_MILLIS = 520
private const val ENTRANCE_SCALE = 0.96f
private const val ENTRANCE_SLIDE = 20

/** Les grands écrans de l'app, pour ne déclencher le fondu qu'en passant de l'un à l'autre. */
private val AccountUiState.screen: Int
    get() = when (this) {
        AccountUiState.Starting -> 0
        is AccountUiState.SignedOut -> 1
        is AccountUiState.SignedIn -> if (profile.access != Access.Active) 2 else 3
    }

@Composable
private fun RootScreen(
    state: AccountUiState,
    viewModel: AccountViewModel,
    catalog: CatalogGateway,
    watchlist: WatchlistGateway,
) {
    when (val current = state) {
        // Lecture locale très courte : on garde le décor seul.
        AccountUiState.Starting -> Unit
        is AccountUiState.SignedOut -> WelcomeScreen(state = current, viewModel = viewModel)
        is AccountUiState.SignedIn -> if (current.profile.access != Access.Active) {
            WaitingScreen(state = current, viewModel = viewModel)
        } else {
            MainScreen(
                state = current,
                accountViewModel = viewModel,
                catalog = catalog,
                watchlistGateway = watchlist,
            )
        }
    }
}
