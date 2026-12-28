package app.heywatchlist.ui.main

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.ExperimentalTransitionApi
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.heywatchlist.R
import app.heywatchlist.core.CatalogGateway
import app.heywatchlist.core.RequestState
import app.heywatchlist.core.Title
import app.heywatchlist.core.WatchlistFailure
import app.heywatchlist.core.WatchlistGateway
import app.heywatchlist.push.PushRegistrationEffect
import app.heywatchlist.ui.account.AccountUiState
import app.heywatchlist.ui.account.AccountViewModel
import app.heywatchlist.ui.components.AuroraBackground
import app.heywatchlist.ui.components.BottomFade
import app.heywatchlist.ui.components.GlassTab
import app.heywatchlist.ui.components.GlassTabBar
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.LocalPosterMarks
import app.heywatchlist.ui.components.LocalPosterShortcuts
import app.heywatchlist.ui.components.LocalTabBarSpace
import app.heywatchlist.ui.components.LocalWaitingTitles
import app.heywatchlist.ui.components.PosterMarks
import app.heywatchlist.ui.components.PosterShortcuts
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.discover.DetailScreen
import app.heywatchlist.ui.discover.DetailViewModel
import app.heywatchlist.ui.discover.DiscoverDestination
import app.heywatchlist.ui.discover.DiscoverEntry
import app.heywatchlist.ui.discover.DiscoverNavigator
import app.heywatchlist.ui.discover.DiscoverScreen
import app.heywatchlist.ui.discover.DiscoverViewModel
import app.heywatchlist.ui.discover.GenreScreen
import app.heywatchlist.ui.discover.GenreViewModel
import app.heywatchlist.ui.discover.SearchScreen
import app.heywatchlist.ui.discover.SearchViewModel
import app.heywatchlist.ui.settings.AiConsentSheet
import app.heywatchlist.ui.settings.SettingsScreen
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.WatchlistScreen
import app.heywatchlist.ui.watchlist.WatchlistViewModel
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Les trois onglets de l'app. */
enum class Tab(@param:StringRes val labelRes: Int, val icon: ImageVector) {
    Discover(R.string.tab_discover, HeyIcons.Compass),
    Watchlist(R.string.tab_watchlist, HeyIcons.Bookmark),
    Settings(R.string.tab_settings, HeyIcons.Sliders),
}

/**
 * Onglets Découvrir, Watchlist et Réglages, avec la barre en verre flottante en
 * bas. Les écrans ouverts depuis Découvrir (recherche, fiche, genre) passent
 * par-dessus en plein écran. Découvrir garde ses données (son ViewModel vit avec
 * l'activité) et sa position de défilement (états sauvegardés par onglet) quand
 * on change d'onglet ou qu'on ouvre une fiche. Ces ViewModels sont rangés par
 * compte et par mode ([AccountScope]) : un autre compte sur le même téléphone,
 * ou une association, repart d'écrans neufs, sans rien du précédent.
 *
 * Transitions sans clignotement : l'écran du dessus est toujours opaque, et
 * celui du dessous reste affiché tant qu'il bouge. À l'ouverture, le nouvel
 * écran glisse et apparaît par-dessus l'ancien ; au retour, l'écran quitté
 * glisse et s'efface en découvrant celui du dessous, déjà en place. Jamais de
 * passage par le décor seul entre les deux.
 */
// Retour prédictif : transition pilotée par le geste (SeekableTransitionState).
@OptIn(ExperimentalTransitionApi::class, ExperimentalAnimationApi::class)
@Composable
fun MainScreen(
    state: AccountUiState.SignedIn,
    accountViewModel: AccountViewModel,
    catalog: CatalogGateway,
    watchlistGateway: WatchlistGateway,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Discover) }
    val savedStates = rememberSaveableStateHolder()
    val profile = state.profile
    val accountScope: AccountScope = viewModel()
    val owner = remember(accountScope, profile.id, profile.plexMode) { accountScope.owner("${profile.id}-${profile.plexMode}") }
    val navigator: DiscoverNavigator = viewModel(viewModelStoreOwner = owner, factory = DiscoverNavigator.Factory)
    val discoverFactory = remember(catalog) { DiscoverViewModel.factory(catalog) }
    val discover: DiscoverViewModel = viewModel(viewModelStoreOwner = owner, factory = discoverFactory)
    // Partagée par l'onglet et les fiches : un ajout se voit partout.
    val watchlist: WatchlistViewModel = viewModel(
        viewModelStoreOwner = owner,
        factory = remember(watchlistGateway) { WatchlistViewModel.factory(watchlistGateway) },
    )
    val stack by navigator.stack.collectAsStateWithLifecycle()
    // Après une reconnexion ou une rotation, ce qui avait échoué se relit.
    LaunchedEffect(discover) { discover.reloadFailed() }
    // À chaque arrivée sur les onglets (connexion, retour de l'app) : copie locale, puis synchronisation.
    LaunchedEffect(watchlist) { watchlist.open() }
    WatchlistMessages(watchlist)
    // Retour dans l'app : le profil est relu (l'administrateur a pu associer le compte, ou le relier à Plex).
    LifecycleResumeEffect(accountViewModel) {
        accountViewModel.refreshProfile()
        onPauseOrDispose { }
    }
    val watchlistState by watchlist.uiState.collectAsStateWithLifecycle()
    // Accord pour « Suggestions de l’IA » : demandé de lui-même, jusqu'à une réponse, mais seulement
    // quand l'IA a de quoi travailler (un titre dans la watchlist, ou l'historique Plex relié).
    var consentLater by rememberSaveable { mutableStateOf(false) }
    val consentUseful = profile.plexLinked || watchlistState.entries.isNotEmpty()
    if (!profile.aiConsentAnswered && !consentLater && consentUseful) {
        AiConsentSheet(
            plexLinked = profile.plexLinked,
            busy = state.busy,
            onAnswer = accountViewModel::setAiConsent,
            onLater = { consentLater = true },
        )
    }
    // Compte libre : les notifications (arrivée en streaming, nouvelle saison) ne servent
    // qu'une fois un titre dans la watchlist ; la permission se demande alors, après l'accord IA.
    val consentSettled = profile.aiConsentAnswered || consentLater
    if (!profile.plexMode && watchlistState.entries.isNotEmpty() && consentSettled) PushRegistrationEffect()
    // Titres demandés pas encore disponibles : pastille « Demandé » sur leurs affiches.
    LaunchedEffect(watchlist, profile.plexMode) { watchlist.setPlexMode(profile.plexMode) }
    val waiting = remember(watchlistState.entries) {
        watchlistState.entries
            .filter { it.state == RequestState.Requested || it.state == RequestState.InProgress }
            .mapTo(mutableSetOf()) { it.key }
    }
    // « Vu » sur les affiches de tous les comptes ; le petit marque-page des titres à voir, seulement
    // pour un compte libre (en mode Plex, « Sur Plex » et « Demandé » parlent).
    val marks = remember(watchlistState.entries, profile.plexMode) {
        val (seen, toSee) = watchlistState.entries.partition { it.watched }
        PosterMarks(
            seen = seen.mapTo(mutableSetOf()) { it.key },
            saved = if (profile.plexMode) emptySet() else toSee.mapTo(mutableSetOf()) { it.key },
        )
    }
    // Appui long sur une affiche : ajouter ou retirer de la watchlist, comme sur iPhone.
    val shortcuts = remember(watchlistState.entries, watchlist) {
        PosterShortcuts(
            inWatchlist = watchlistState.entries.mapTo(mutableSetOf()) { it.key },
            onAdd = { watchlist.add(it, seasons = null) },
            onRemove = { watchlist.remove(it.kind, it.id) },
        )
    }
    // Un écran quitté ne garde pas son état sauvegardé (défilement, saisie) : sans cela il s'accumulerait.
    val openIds = remember { mutableSetOf<String>() }
    LaunchedEffect(stack) {
        val ids = stack.mapTo(mutableSetOf()) { it.id }
        (openIds - ids).forEach { savedStates.removeState(entryStateKey(it)) }
        openIds.clear()
        openIds.addAll(ids)
    }

    // Retour prédictif : pendant le geste, l'écran précédent apparaît en suivant le doigt ;
    // le lâcher termine le retour, l'annuler ramène l'écran du dessus.
    val shown = Shown(stack.lastOrNull(), stack.size)
    val stackState = remember { SeekableTransitionState(shown) }
    LaunchedEffect(shown) { stackState.animateTo(shown) }
    PredictiveBackHandler(enabled = stack.isNotEmpty()) { progress ->
        val previous = Shown(stack.getOrNull(stack.size - 2), stack.size - 1)
        try {
            progress.collect { stackState.seekTo(it.progress, previous) }
            navigator.back()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { stackState.animateTo(shown) }
            throw cancelled
        }
    }
    // Convention Android : depuis un autre onglet, retour revient à Découvrir avant de quitter l'app.
    if (stack.isEmpty() && tab != Tab.Discover) BackHandler { tab = Tab.Discover }
    val animations = rememberAnimationsEnabled()
    CompositionLocalProvider(
        LocalWaitingTitles provides waiting,
        LocalPosterShortcuts provides shortcuts,
        LocalPosterMarks provides marks,
    ) {
        rememberTransition(stackState, label = "stack").AnimatedContent(
            contentKey = { it.entry?.id },
            transitionSpec = { stackTransition(forward = targetState.depth > initialState.depth, animations = animations) },
        ) { top ->
            val entry = top.entry
            if (entry != null) {
                savedStates.SaveableStateProvider(entryStateKey(entry.id)) {
                    OpaqueScreen {
                        DiscoverEntryScreen(entry = entry, catalog = catalog, watchlist = watchlist, navigator = navigator)
                    }
                }
            } else {
                TabsScaffold(selected = tab, onSelect = { tab = it }) { shownTab ->
                    savedStates.SaveableStateProvider(shownTab.name) {
                        when (shownTab) {
                            Tab.Discover -> DiscoverScreen(
                                viewModel = discover,
                                // Watchlist vide : une carte invite à l'alimenter pour recevoir des suggestions.
                                emptyWatchlist = watchlistState.loaded && watchlistState.entries.isEmpty(),
                                onOpenTitle = { navigator.open(DiscoverDestination.Detail(it)) },
                                onOpenSearch = { navigator.open(DiscoverDestination.Search) },
                            )

                            Tab.Watchlist -> WatchlistScreen(
                                viewModel = watchlist,
                                onOpenTitle = { navigator.open(DiscoverDestination.Detail(it)) },
                            )
                            Tab.Settings -> SettingsScreen(state = state, viewModel = accountViewModel)
                        }
                    }
                }
            }
        }
    }
}

/** Ce que montre la pile : son écran du dessus (aucun : les onglets) et sa profondeur, pour le sens du mouvement. */
private data class Shown(val entry: DiscoverEntry?, val depth: Int)

/**
 * Fondu enchaîné sur l'axe horizontal : l'écran quitté s'efface vite
 * ([FADE_OUT_MILLIS]) en glissant un peu, puis le nouveau apparaît en glissant
 * de l'autre côté. Les deux ne sont jamais visibles en même temps, donc pas de
 * surimpression, et rien ne traverse tout l'écran. Le décor entre les deux est
 * le même que celui des écrans : pas de flash.
 */
private fun stackTransition(forward: Boolean, animations: Boolean): ContentTransform {
    if (!animations) return EnterTransition.None togetherWith ExitTransition.None
    val direction = if (forward) 1 else -1
    val slide = tween<IntOffset>(durationMillis = TRANSITION_MILLIS, easing = FastOutSlowInEasing)
    val fadeIn = tween<Float>(durationMillis = TRANSITION_MILLIS - FADE_OUT_MILLIS, delayMillis = FADE_OUT_MILLIS, easing = LinearOutSlowInEasing)
    val fadeOut = tween<Float>(durationMillis = FADE_OUT_MILLIS, easing = FastOutLinearInEasing)
    return (slideInHorizontally(slide) { direction * it / SLIDE_FRACTION } + fadeIn(fadeIn)) togetherWith
        (slideOutHorizontally(slide) { -direction * it / SLIDE_FRACTION } + fadeOut(fadeOut))
}

private const val TRANSITION_MILLIS = 300
private const val FADE_OUT_MILLIS = 90
private const val SLIDE_FRACTION = 12

/**
 * Écran de la pile, posé sur son propre décor opaque : pendant une transition,
 * on ne voit jamais l'écran du dessous au travers.
 */
@Composable
private fun OpaqueScreen(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().background(HeyTheme.colors.background)) {
        AuroraBackground(Modifier.fillMaxSize())
        content()
    }
}

/**
 * Les onglets : l'écran choisi occupe tout l'écran, bord à bord, et la barre
 * d'onglets flotte en bas par-dessus, au-dessus de la barre système. L'écran
 * réserve sa place par [LocalTabBarSpace]. Un changement d'onglet est immédiat,
 * avec un court fondu d'arrivée du nouvel écran (l'ancien disparaît aussitôt :
 * pas de superposition ni de passage par un écran vide).
 */
@Composable
internal fun TabsScaffold(selected: Tab, onSelect: (Tab) -> Unit, content: @Composable (Tab) -> Unit) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Fondu seulement quand on change d'onglet, pas quand les onglets réapparaissent sous une fiche qu'on quitte.
        val previous = remember { mutableStateOf(selected) }
        val switched = previous.value != selected
        SideEffect { previous.value = selected }
        CompositionLocalProvider(LocalTabBarSpace provides TabBarSpace) {
            key(selected) {
                FadeIn(enabled = switched) { content(selected) }
            }
        }
        // Le contenu s'efface en douceur vers la barre d'onglets, comme sous la barre d'état.
        val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        BottomFade(
            height = navigationBar + TabBarSpace + BottomFadeExtra,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        TabBar(
            selected = selected,
            onSelect = onSelect,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}

/** Court fondu d'arrivée si [enabled] ; sans animations système, l'écran est là tout de suite. */
@Composable
private fun FadeIn(enabled: Boolean, content: @Composable () -> Unit) {
    val animations = rememberAnimationsEnabled()
    val alpha = remember { Animatable(if (animations && enabled) 0f else 1f) }
    LaunchedEffect(alpha) { alpha.animateTo(1f, tween(TAB_FADE_MILLIS)) }
    Box(modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) { content() }
}

private const val TAB_FADE_MILLIS = 150

/** Barre d'onglets (56 dp + 12 dp de marge intérieure) et ses marges de 8 dp. */
private val TabBarSpace = 84.dp

/** Hauteur du fondu du bas au-dessus de la barre d'onglets. */
private val BottomFadeExtra = 24.dp

/** Clé sous laquelle l'état sauvegardé d'un écran de la pile est rangé. */
private fun entryStateKey(id: String) = "entry-$id"

/**
 * ViewModel d'une étape de la pile, lu une fois : l'écran quitté reste affiché
 * le temps de sa sortie, alors que la pile a déjà vidé ses ViewModels ; le
 * redemander créerait un ViewModel neuf (et une nouvelle lecture).
 */
private inline fun <reified T : ViewModel> entryViewModel(entry: DiscoverEntry, factory: ViewModelProvider.Factory): T =
    ViewModelProvider.create(entry, factory)[T::class]

/** Un écran de la pile de Découvrir, avec les ViewModels de son étape. */
@Composable
private fun DiscoverEntryScreen(
    entry: DiscoverEntry,
    catalog: CatalogGateway,
    watchlist: WatchlistViewModel,
    navigator: DiscoverNavigator,
) {
    val onBack = { navigator.back() }
    val onOpenTitle = { title: Title -> navigator.open(DiscoverDestination.Detail(title)) }
    when (val destination = entry.destination) {
        DiscoverDestination.Search -> {
            val model = remember(entry, catalog) { entryViewModel<SearchViewModel>(entry, SearchViewModel.factory(catalog)) }
            SearchScreen(
                viewModel = model,
                onBack = onBack,
                onOpenTitle = onOpenTitle,
                onOpenGenre = { navigator.open(DiscoverDestination.GenreTitles(it)) },
            )
        }

        is DiscoverDestination.Detail -> {
            val model = remember(entry, catalog) { entryViewModel<DetailViewModel>(entry, DetailViewModel.factory(catalog, destination.title)) }
            DetailScreen(viewModel = model, watchlist = watchlist, onBack = onBack, onOpenTitle = onOpenTitle)
        }

        is DiscoverDestination.GenreTitles -> {
            val model = remember(entry, catalog) { entryViewModel<GenreViewModel>(entry, GenreViewModel.factory(catalog, destination.genre)) }
            GenreScreen(genre = destination.genre, viewModel = model, onBack = onBack, onOpenTitle = onOpenTitle)
        }
    }
}

/** Un échec de la watchlist (titre refusé, erreur imprévue) s'affiche une fois, en bref. */
@Composable
private fun WatchlistMessages(watchlist: WatchlistViewModel) {
    val context = LocalContext.current
    val state by watchlist.uiState.collectAsStateWithLifecycle()
    val message = state.message
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        // La session expirée ramène déjà à l'accueil : pas de message en plus.
        if (message != WatchlistFailure.SignedOut) {
            Toast.makeText(context, context.getString(message.messageRes), Toast.LENGTH_SHORT).show()
        }
        watchlist.consumeMessage()
    }
}

@Composable
internal fun TabBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    GlassTabBar(
        tabs = Tab.entries.map { GlassTab(label = stringResource(it.labelRes), icon = it.icon) },
        selectedIndex = selected.ordinal,
        onSelect = { onSelect(Tab.entries[it]) },
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
