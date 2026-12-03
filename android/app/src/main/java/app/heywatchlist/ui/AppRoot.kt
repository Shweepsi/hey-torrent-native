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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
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
import app.heywatchlist.ui.welcome.SuspendedScreen
import app.heywatchlist.ui.welcome.UpdateRequiredScreen
import app.heywatchlist.ui.welcome.WelcomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Racine de l'interface : accueil tant qu'on n'est pas connecté, écran « compte
 * suspendu » si l'administrateur l'a suspendu, sinon les onglets. Une version
 * que le serveur n'accepte plus ne montre que l'écran de mise à jour.
 */
@Composable
fun AppRoot(
    viewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory),
    catalog: CatalogGateway = LocalContext.current.appServices.catalog,
    watchlist: WatchlistGateway = LocalContext.current.appServices.watchlist,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val service by viewModel.service.collectAsStateWithLifecycle()
    // Version minimale et contact : relus à chaque arrivée dans l'app, quel que soit l'écran.
    LifecycleResumeEffect(viewModel) {
        viewModel.readService()
        onPauseOrDispose { }
    }
    val animations = rememberAnimationsEnabled()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Lu tout de suite (petit fichier) : l'app reste en pause tant que le rapport
    // est affiché, sinon un plantage immédiat empêcherait de le copier.
    var crashReport by remember { mutableStateOf(runCatching { CrashReport.pending(context) }.getOrNull()) }
    // Notifications « disponible » d'un compte associé (mode Plex), dès la
    // connexion. Hors du fondu : une seule fois. Un compte libre s'enregistre
    // plus tard, à son premier titre (MainScreen).
    if ((state as? AccountUiState.SignedIn)?.profile?.plexMode == true && !service.updateRequired) PushRegistrationEffect()
    AppBackdrop {
        val report = crashReport
        if (report != null) {
            // Après un plantage : le rapport passe devant tout, pour être copié.
            CrashReportPanel(report = report, contactEmail = service.contactEmail, onDismiss = {
                crashReport = null
                scope.launch(Dispatchers.IO) { runCatching { CrashReport.dismiss(context) } }
            })
        } else {
            // Fondu entre l'accueil, la suspension, la mise à jour et les onglets ; pas entre deux états d'un même écran.
            AnimatedContent(
                targetState = Root(state, service.updateRequired),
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
                        fadeIn(tween(durationMillis = 300)) togetherWith fadeOut(tween(durationMillis = 200))
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                label = "root",
            ) { current ->
                if (current.updateRequired) {
                    val posters by viewModel.welcomePosters.collectAsStateWithLifecycle()
                    LaunchedEffect(Unit) { viewModel.loadWelcomePosters() }
                    UpdateRequiredScreen(posters = posters)
                } else {
                    RootScreen(current.account, viewModel, catalog, watchlist)
                }
            }
        }
    }
}

private const val MAIN_SCREEN = 3
private const val ENTRANCE_MILLIS = 500
private const val ENTRANCE_SCALE = 0.96f
private const val ENTRANCE_SLIDE = 20

/** Ce que montre la racine : l'état du compte, ou la mise à jour obligatoire par-dessus tout. */
private data class Root(val account: AccountUiState, val updateRequired: Boolean)

/** Les grands écrans de l'app, pour ne déclencher le fondu qu'en passant de l'un à l'autre. */
private val Root.screen: Int
    get() = when {
        updateRequired -> UPDATE_SCREEN
        account == AccountUiState.Starting -> 0
        account is AccountUiState.SignedOut -> 1
        account is AccountUiState.SignedIn && account.profile.access != Access.Active -> 2
        else -> MAIN_SCREEN
    }

private const val UPDATE_SCREEN = 4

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
            SuspendedScreen(state = current, viewModel = viewModel)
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
