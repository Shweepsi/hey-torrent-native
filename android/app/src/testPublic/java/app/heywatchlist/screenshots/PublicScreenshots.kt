package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import app.heywatchlist.core.Access
import app.heywatchlist.core.Profile
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.account.AccountUiState
import app.heywatchlist.ui.components.HeyRowDivider
import app.heywatchlist.ui.components.HeyRowGroup
import app.heywatchlist.ui.discover.DetailContent
import app.heywatchlist.ui.discover.DetailUiState
import app.heywatchlist.ui.discover.DiscoverContent
import app.heywatchlist.ui.discover.DiscoverShelves
import app.heywatchlist.ui.discover.DiscoverUiState
import app.heywatchlist.ui.discover.GenresState
import app.heywatchlist.ui.discover.PersonalRow
import app.heywatchlist.ui.discover.SearchContent
import app.heywatchlist.ui.discover.SearchState
import app.heywatchlist.ui.discover.SearchUiState
import app.heywatchlist.ui.discover.ShelfState
import app.heywatchlist.ui.main.Tab
import app.heywatchlist.ui.main.TabsScaffold
import app.heywatchlist.ui.settings.AssistantPicksRow
import app.heywatchlist.ui.settings.NotificationsRowContent
import app.heywatchlist.ui.settings.SettingsContent
import app.heywatchlist.ui.watchlist.WatchlistContent
import app.heywatchlist.ui.watchlist.WatchlistTab
import app.heywatchlist.ui.watchlist.WatchlistUiState
import app.heywatchlist.ui.welcome.SuspendedContent
import app.heywatchlist.ui.welcome.UpdateRequiredScreen
import app.heywatchlist.ui.welcome.WelcomeContent
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Captures des écrans de l'app publique, avec des données inventées. Lancées
 * seulement avec `-Pscreenshots` (job « Captures d'écran » de la CI Android).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class PublicScreenshots {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    private val signedIn = AccountUiState.SignedIn(
        profile = Profile(firstName = "Léa", isAdmin = false, access = Access.Active),
        coreVersion = "0.0.0",
    )

    private val discover = DiscoverUiState(
        shelves = DiscoverShelves.mapIndexed { i, shelf -> shelf to ShelfState.Loaded(SampleData.titles(8, offset = i), stale = false) }
            .toMap(),
        personal = mapOf(
            PersonalRow.ForYou to SampleData.titles(8, offset = 5),
            PersonalRow.RecentlyOnPlex to SampleData.titles(6, offset = 2).map { it.copy(onPlex = true) },
        ),
    )

    @Test
    fun accueil() = Screenshots.capture(rule, "01-accueil") {
        WelcomeContent(AccountUiState.SignedOut(), onGoogle = {}, posters = posters)
    }

    @Test
    fun accueilSombre() = Screenshots.capture(rule, "02-accueil-sombre", dark = true) {
        WelcomeContent(AccountUiState.SignedOut(), onGoogle = {}, posters = posters)
    }

    /** Sans affiches (pas de réseau) : le mur dessiné. */
    @Test
    fun accueilSansReseau() = Screenshots.capture(rule, "02b-accueil-sans-reseau") {
        WelcomeContent(AccountUiState.SignedOut(), onGoogle = {})
    }

    private val posters = SampleData.titles(16).mapNotNull { it.posterUrl }

    @Test
    fun suspendu() = Screenshots.capture(rule, "03-compte-suspendu") {
        SuspendedContent(
            state = signedIn.copy(profile = signedIn.profile.copy(access = Access.Refused)),
            contactEmail = "contact@exemple.invalid",
            onCheck = {},
            onSignOut = {},
            onDelete = {},
            onConfirmDelete = {},
            onCancelDelete = {},
        )
    }

    @Test
    fun miseAJour() = Screenshots.capture(rule, "03b-mise-a-jour") { UpdateRequiredScreen(posters = posters) }

    @Test
    fun decouvrir() = Screenshots.capture(rule, "04-decouvrir") { Tabs(Tab.Discover) { DiscoverScene() } }

    // Compte libre, watchlist vide : la carte qui explique comment recevoir des suggestions.
    @Test
    fun decouvrirDepart() = Screenshots.capture(rule, "04b-decouvrir-depart", act = { scrollDown() }) {
        Tabs(Tab.Discover) {
            DiscoverContent(
                state = discover.copy(personal = emptyMap(), forYouPending = false),
                emptyWatchlist = true,
                onRefresh = {},
                onRetryShelf = {},
                onOpenTitle = {},
                onOpenSearch = {},
            )
        }
    }

    @Test
    fun decouvrirSombre() = Screenshots.capture(rule, "05-decouvrir-sombre", dark = true) { Tabs(Tab.Discover) { DiscoverScene() } }

    // Contenu défilé : les barres flottantes floutent ce qui passe dessous.
    @Test
    fun decouvrirDefile() = Screenshots.capture(rule, "05b-decouvrir-defile", act = { scrollDown() }) {
        Tabs(Tab.Discover) { DiscoverScene() }
    }

    @Test
    fun decouvrirDefileSombre() = Screenshots.capture(rule, "05c-decouvrir-defile-sombre", dark = true, act = { scrollDown() }) {
        Tabs(Tab.Discover) { DiscoverScene() }
    }

    @Test
    fun fiche() = Screenshots.capture(rule, "06-fiche") { DetailScene() }

    @Test
    fun ficheSombre() = Screenshots.capture(rule, "06b-fiche-sombre", dark = true) { DetailScene() }

    @Test
    fun ficheDefilee() = Screenshots.capture(rule, "06c-fiche-defilee", act = { scrollDown() }) { DetailScene() }

    // Titre pas encore dans la watchlist : « Vu » et le bouton principal « Watchlist ».
    @Test
    fun ficheAAjouter() = Screenshots.capture(rule, "06d-fiche-a-ajouter") { DetailScene(entries = emptyList()) }

    @Test
    fun ficheAAjouterSombre() = Screenshots.capture(rule, "06e-fiche-a-ajouter-sombre", dark = true) {
        DetailScene(entries = emptyList())
    }

    @Test
    fun ficheSurPlex() = Screenshots.capture(rule, "06f-fiche-sur-plex") {
        DetailScene(entries = emptyList(), detail = SampleData.movieOnPlexDetail)
    }

    // Série envoyée en partie, puis première saison arrivée : la pastille nomme la saison.
    @Test
    fun ficheEnvoyeeEnPartie() = Screenshots.capture(rule, "06i-fiche-envoyee-en-partie") { DetailScene(entries = SampleData.partlySent) }

    @Test
    fun ficheEnPartieSurPlex() = Screenshots.capture(rule, "06j-fiche-en-partie-sur-plex") { DetailScene(entries = SampleData.partlyOnPlex) }

    // Compte libre : « Où regarder » sous le synopsis.
    @Test
    fun ficheOuRegarder() = Screenshots.capture(rule, "06g-fiche-ou-regarder", act = { scrollDown() }) {
        DetailScene(entries = emptyList(), detail = SampleData.freeMovieDetail)
    }

    @Test
    fun ficheOuRegarderSombre() = Screenshots.capture(rule, "06h-fiche-ou-regarder-sombre", dark = true, act = { scrollDown() }) {
        DetailScene(entries = emptyList(), detail = SampleData.freeMovieDetail)
    }

    @Composable
    private fun DetailScene(entries: List<WatchlistEntry> = SampleData.watchlist, detail: TitleDetail = SampleData.seriesDetail) {
        // Compte libre si la fiche a « Où regarder » (le cœur ne la donne qu'à lui), sinon mode Plex.
        val plexMode = detail.watch == null
        DetailContent(
            state = DetailUiState.Loaded(detail),
            watchlist = WatchlistUiState(entries = entries, loaded = true, plexMode = plexMode),
            onBack = {},
            onOpenTitle = {},
            onRetry = {},
            onToggleSeason = {},
            onRetrySeason = {},
            onAddToWatchlist = {},
            onRemoveFromWatchlist = {},
        )
    }

    // En-tête flottant de la recherche, résultats défilés dessous.
    @Test
    fun recherche() = Screenshots.capture(rule, "10-recherche", act = { scrollDown() }) { SearchScene() }

    @Test
    fun rechercheSombre() = Screenshots.capture(rule, "10b-recherche-sombre", dark = true) { SearchScene() }

    // Rien de saisi : des idées pour l'IA et les genres.
    @Test
    fun rechercheVide() = Screenshots.capture(rule, "10c-recherche-vide") { EmptySearchScene() }

    @Test
    fun rechercheVideSombre() = Screenshots.capture(rule, "10d-recherche-vide-sombre", dark = true) { EmptySearchScene() }

    @Composable
    private fun EmptySearchScene() = SearchContent(
        text = "",
        onTextChange = {},
        state = SearchUiState(genres = GenresState.Loaded(SampleData.genres)),
        onBack = {},
        onRetry = {},
        onLoadMore = {},
        onOpenTitle = {},
    )

    @Composable
    private fun SearchScene() = SearchContent(
        text = "la",
        onTextChange = {},
        state = SearchUiState(query = "la", state = SearchState.Results(SampleData.titles(12), nextPage = null)),
        onBack = {},
        onRetry = {},
        onLoadMore = {},
        onOpenTitle = {},
    )

    @Test
    fun watchlist() = Screenshots.capture(rule, "07-watchlist") { Tabs(Tab.Watchlist) { WatchlistScene() } }

    @Test
    fun watchlistSombre() = Screenshots.capture(rule, "08-watchlist-sombre", dark = true) { Tabs(Tab.Watchlist) { WatchlistScene() } }

    @Test
    fun watchlistEnPartie() = Screenshots.capture(rule, "08b-watchlist-en-partie") {
        Tabs(Tab.Watchlist) { WatchlistScene(SampleData.partlySent) }
    }

    @Test
    fun watchlistSaisonSuivante() = Screenshots.capture(rule, "08c-watchlist-saison-suivante") {
        Tabs(Tab.Watchlist) { WatchlistScene(SampleData.nextSeasonRequested) }
    }

    // Les saisons déjà vues ne se confondent pas avec la suite, encore demandée.
    @Test
    fun watchlistSaisonsVues() = Screenshots.capture(rule, "08d-watchlist-saisons-vues") {
        Tabs(Tab.Watchlist) { WatchlistScene(SampleData.nextSeasonAfterSeen) }
    }

    @Test
    fun watchlistVus() = Screenshots.capture(rule, "08e-watchlist-vus") {
        Tabs(Tab.Watchlist) {
            WatchlistScene(SampleData.watchlist.take(2) + SampleData.watched, tab = WatchlistTab.Watched)
        }
    }

    @Test
    fun ficheChoixDesSaisons() = Screenshots.capture(
        rule,
        "06k-fiche-choix-des-saisons",
        act = { onNodeWithText("Watchlist").performClick() },
        sheet = true,
    ) { DetailScene(entries = emptyList()) }

    @Test
    fun reglages() = Screenshots.capture(rule, "09-reglages") { SettingsScene() }

    @Test
    fun reglagesSombre() = Screenshots.capture(rule, "09b-reglages-sombre", dark = true) { SettingsScene() }

    @Composable
    private fun SettingsScene() {
        Tabs(Tab.Settings) {
            SettingsContent(
                state = signedIn,
                privacyUrl = "https://exemple.invalid/confidentialite",
                contactEmail = "contact@exemple.invalid",
                onSignOut = {},
                onDelete = {},
                onConfirmDelete = {},
                onCancelDelete = {},
                extras = {
                    HeyRowGroup {
                        AssistantPicksRow(granted = true, busy = false, onChange = {})
                        HeyRowDivider()
                        NotificationsRowContent(configured = true, allowed = true, plexMode = true, onOpenSettings = {})
                    }
                },
            )
        }
    }

    @Composable
    private fun DiscoverScene() = DiscoverContent(
        state = discover,
        onRefresh = {},
        onRetryShelf = {},
        onOpenTitle = {},
        onOpenSearch = {},
    )

    @Composable
    private fun WatchlistScene(
        entries: List<WatchlistEntry> = SampleData.watchlist,
        tab: WatchlistTab = WatchlistTab.ToWatch,
    ) = WatchlistContent(
        state = WatchlistUiState(entries = entries, loaded = true, plexMode = true),
        onRefresh = {},
        onOpenTitle = {},
        initialTab = tab,
    )

    /** Onglets comme dans `MainScreen` : l'écran bord à bord, la barre flottante par-dessus. */
    @Composable
    private fun Tabs(selected: Tab, content: @Composable () -> Unit) {
        TabsScaffold(selected = selected, onSelect = {}) { content() }
    }

    /** Un défilement d'environ un écran vers le bas. */
    private fun ComposeContentTestRule.scrollDown() {
        onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.2f) }
    }
}
