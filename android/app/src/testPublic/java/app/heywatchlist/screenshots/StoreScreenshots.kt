package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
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
 * Captures des fiches Google Play (`store-*.png`), thème clair, vrais titres
 * ([StoreData]) ; vraies affiches quand la CI les a téléchargées, sinon
 * affiches inventées. Rien de Plex : ni badge ni bouton « Sur Plex », ni
 * rangée Plex, ni état « Disponible », ni Réglages (qui parlent des
 * notifications Plex) ; aucun écran admin.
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
                        shelf to ShelfState.Loaded(StoreData.titles(i * 3 + 1), stale = false)
                    }.toMap(),
                    genres = GenresState.Loaded(StoreData.genres),
                    // « Pour toi » : tiré de la watchlist, sans Plex ni assistant.
                    personal = mapOf(PersonalRow.ForYou to StoreData.titles(6)),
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

    @Composable
    private fun DetailScene() = DetailContent(
        state = DetailUiState.Loaded(StoreData.seriesDetail),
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
    fun watchlist() = Screenshots.capture(rule, "store-3-watchlist") {
        Tabs(Tab.Watchlist) {
            WatchlistContent(
                state = WatchlistUiState(entries = StoreData.watchlist, loaded = true),
                onRefresh = {},
                onOpenTitle = {},
            )
        }
    }

    @Test
    fun recherche() = Screenshots.capture(rule, "store-4-recherche") {
        SearchContent(
            text = "le",
            onTextChange = {},
            state = SearchUiState(query = "le", state = SearchState.Results(StoreData.titles(4, count = 12), nextPage = null)),
            onBack = {},
            onRetry = {},
            onLoadMore = {},
            onOpenTitle = {},
        )
    }

    @Test
    fun accueil() = Screenshots.capture(rule, "store-5-accueil") {
        WelcomeContent(AccountUiState.SignedOut(), onGoogle = {}, posters = StoreData.titles(1, count = 16).mapNotNull { it.posterUrl })
    }

    @Composable
    private fun Tabs(selected: Tab, content: @Composable () -> Unit) {
        TabsScaffold(selected = selected, onSelect = {}) { content() }
    }
}
