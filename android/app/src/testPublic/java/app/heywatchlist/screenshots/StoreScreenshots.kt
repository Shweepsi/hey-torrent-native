package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.heywatchlist.R
import app.heywatchlist.ui.account.AccountUiState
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
import app.heywatchlist.ui.watchlist.WatchlistContent
import app.heywatchlist.ui.watchlist.WatchlistUiState
import app.heywatchlist.ui.welcome.WelcomeContent
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Captures des fiches Google Play (`store-*.png`), thème clair, titres et
 * affiches inventés. Rien de Plex : ni badge ni bouton « Sur Plex », ni
 * rangée Plex, ni Réglages (qui parlent des notifications Plex) ; aucun
 * écran admin.
 * Lancées avec les autres captures (`-Pscreenshots`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.STORE_PHONE, application = Application::class)
class StoreScreenshots {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installStoreImages()

    @Test
    fun decouvrir() = Screenshots.capture(rule, "store-1-decouvrir") {
        Tabs(Tab.Discover) {
            DiscoverContent(
                state = DiscoverUiState(
                    shelves = DiscoverShelves.mapIndexed { i, shelf ->
                        shelf to ShelfState.Loaded(SampleData.titles(8, offset = i * 3), stale = false)
                    }.toMap(),
                    genres = GenresState.Loaded(SampleData.genres),
                    // « Pour toi » : tiré de la watchlist, sans Plex ni assistant.
                    personal = mapOf(PersonalRow.ForYou to SampleData.titles(8, offset = 5)),
                ),
                onRefresh = {},
                onRetryShelf = {},
                onRetryGenres = {},
                onOpenTitle = {},
                onOpenSearch = {},
                onOpenGenre = {},
            )
        }
    }

    @Test
    fun fiche() = Screenshots.capture(rule, "store-2-fiche") { DetailScene() }

    // Série pas encore demandée : le choix des saisons ouvert.
    @Test
    fun saisons() = Screenshots.capture(
        rule,
        "store-3-saisons",
        act = { onNodeWithText(text(R.string.watchlist_add_short)).performClick() },
    ) { DetailScene() }

    @Composable
    private fun DetailScene() = DetailContent(
        state = DetailUiState.Loaded(SampleData.seriesDetail),
        watchlist = WatchlistUiState(entries = emptyList(), loaded = true),
        onBack = {},
        onOpenTitle = {},
        onRetry = {},
        onToggleSeason = {},
        onRetrySeason = {},
        onAddToWatchlist = {},
        onRemoveFromWatchlist = {},
    )

    @Test
    fun watchlist() = Screenshots.capture(rule, "store-4-watchlist") {
        Tabs(Tab.Watchlist) {
            WatchlistContent(
                state = WatchlistUiState(entries = SampleData.watchlist, loaded = true),
                onRefresh = {},
                onOpenTitle = {},
            )
        }
    }

    @Test
    fun recherche() = Screenshots.capture(rule, "store-5-recherche") {
        SearchContent(
            text = "les",
            onTextChange = {},
            state = SearchUiState(query = "les", state = SearchState.Results(SampleData.titles(12, offset = 3), nextPage = null)),
            onBack = {},
            onRetry = {},
            onLoadMore = {},
            onOpenTitle = {},
        )
    }

    @Test
    fun accueil() = Screenshots.capture(rule, "store-6-accueil") {
        WelcomeContent(AccountUiState.SignedOut(), onGoogle = {}, posters = SampleData.titles(16).mapNotNull { it.posterUrl })
    }

    @Composable
    private fun Tabs(selected: Tab, content: @Composable () -> Unit) {
        TabsScaffold(selected = selected, onSelect = {}) { content() }
    }

    private fun text(id: Int): String = ApplicationProvider.getApplicationContext<Application>().getString(id)
}
