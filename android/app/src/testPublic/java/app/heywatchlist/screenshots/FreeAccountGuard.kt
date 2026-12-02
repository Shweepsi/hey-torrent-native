package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.WatchOptions
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.components.LocalPosterMarks
import app.heywatchlist.ui.components.PosterMarks
import app.heywatchlist.ui.components.TitleCard
import app.heywatchlist.ui.discover.DetailContent
import app.heywatchlist.ui.discover.DetailUiState
import app.heywatchlist.ui.discover.DiscoverContent
import app.heywatchlist.ui.discover.DiscoverShelves
import app.heywatchlist.ui.discover.DiscoverUiState
import app.heywatchlist.ui.discover.GenresState
import app.heywatchlist.ui.discover.PersonalRow
import app.heywatchlist.ui.discover.ShelfState
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.WatchlistContent
import app.heywatchlist.ui.watchlist.WatchlistUiState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garde-fous du compte libre (audit tout public, 2026-12-02) : rien de Plex
 * ni de demande sur ses écrans, et « Où regarder » sur ses fiches. Lancés
 * avec les captures, comme [DesignGuard].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class FreeAccountGuard {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { HeyTheme(darkTheme = false) { AppBackdrop { content() } } }
        rule.waitForIdle()
    }

    private fun showDetail(detail: TitleDetail) = show {
        DetailContent(
            state = DetailUiState.Loaded(detail),
            watchlist = WatchlistUiState(entries = SampleData.freeWatchlist, loaded = true, plexMode = false),
            onBack = {},
            onOpenTitle = {},
            onRetry = {},
            onToggleSeason = {},
            onRetrySeason = {},
            onAddToWatchlist = {},
            onRemoveFromWatchlist = {},
        )
    }

    /** Fait défiler la liste principale (la première qui défile) jusqu'au texte. */
    private fun scrollTo(text: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
    }

    private fun assertNoPlex() {
        rule.onAllNodes(hasText("Plex", substring = true, ignoreCase = true)).assertCountEquals(0)
    }

    @Test
    fun detailShowsWhereToWatchAndNothingFromPlex() {
        showDetail(SampleData.freeMovieDetail)
        assertNoPlex()
        scrollTo("Disponibilités fournies par JustWatch.")
        assertNoPlex()
        for (label in listOf("Où regarder", "Avec un abonnement", "Gratuit", "Location ou achat")) {
            rule.onAllNodesWithText(label).assertCountEquals(1)
        }
    }

    @Test
    fun aTitleWithoutOffersSaysSo() {
        showDetail(SampleData.freeMovieDetail.copy(watch = WatchOptions()))
        scrollTo("Disponibilités fournies par JustWatch.")
        rule.onAllNodesWithText("Pas disponible en streaming en France pour le moment.").assertCountEquals(1)
        rule.onAllNodesWithText("Avec un abonnement").assertCountEquals(0)
    }

    @Test
    fun watchlistHasNoRequestState() {
        show {
            WatchlistContent(
                state = WatchlistUiState(entries = SampleData.freeWatchlist, loaded = true, plexMode = false),
                onRefresh = {},
                onOpenTitle = {},
            )
        }
        assertNoPlex()
        for (word in listOf("Demand", "Refusé", "Disponible", "En cours")) {
            rule.onAllNodes(hasText(word, substring = true)).assertCountEquals(0)
        }
        // « En attente » seul est la pastille des demandes ; « En attente d’envoi »
        // (changement pas encore synchronisé) vaut pour tous les comptes.
        rule.onAllNodesWithText("En attente").assertCountEquals(0)
    }

    @Test
    fun aTitleCanBeMarkedWatchedFromItsPage() {
        showDetail(SampleData.freeMovieDetail)
        rule.onAllNodesWithText("Marquer comme vu").assertCountEquals(1)
    }

    @Test
    fun watchedTitlesHaveTheirOwnSection() {
        val entries = SampleData.freeWatchlist
        val seen = entries.last().copy(watchedAt = 1_790_000_000L)
        show {
            WatchlistContent(
                state = WatchlistUiState(entries = entries.dropLast(1) + seen, loaded = true, plexMode = false),
                onRefresh = {},
                onOpenTitle = {},
            )
        }
        // Un bouton « Vu » sur chaque titre à voir, aucun sur un titre déjà vu.
        rule.onAllNodes(hasContentDescription("Marquer «\u00A0${entries.first().title}\u00A0» comme vu")).assertCountEquals(1)
        scrollTo(seen.title)
        rule.onAllNodesWithText("Déjà vus").assertCountEquals(1)
        rule.onAllNodes(hasContentDescription("Marquer «\u00A0${seen.title}\u00A0» comme vu")).assertCountEquals(0)
    }

    @Test
    fun postersCarryDiscreteMarksForSeenAndSavedTitles() {
        val titles = SampleData.titles(3)
        val marks = PosterMarks(seen = setOf(titles[0].key), saved = setOf(titles[1].key))
        show {
            CompositionLocalProvider(LocalPosterMarks provides marks) {
                Row {
                    titles.forEach { TitleCard(it, onClick = {}, modifier = Modifier.width(110.dp)) }
                }
            }
        }
        // « Vu » sur le titre vu, un marque-page sur celui de la watchlist, rien sur le troisième.
        rule.onAllNodesWithText("Vu").assertCountEquals(1)
        rule.onAllNodes(hasContentDescription("Dans ma watchlist")).assertCountEquals(1)
        assertNoPlex()
    }

    @Test
    fun postersCarryNoMarkWithoutAFreeWatchlist() {
        val titles = SampleData.titles(3)
        show {
            Row {
                titles.forEach { TitleCard(it, onClick = {}, modifier = Modifier.width(110.dp)) }
            }
        }
        rule.onAllNodesWithText("Vu").assertCountEquals(0)
        rule.onAllNodes(hasContentDescription("Dans ma watchlist")).assertCountEquals(0)
    }

    @Test
    fun discoverWithAnEmptyWatchlistExplainsSuggestions() {
        val state = DiscoverUiState(
            shelves = DiscoverShelves.mapIndexed { i, shelf -> shelf to ShelfState.Loaded(SampleData.titles(8, offset = i), stale = false) }
                .toMap(),
            genres = GenresState.Loaded(SampleData.genres),
            forYouPending = false,
        )
        show {
            DiscoverContent(
                state = state,
                emptyWatchlist = true,
                onRefresh = {},
                onRetryShelf = {},
                onRetryGenres = {},
                onOpenTitle = {},
                onOpenSearch = {},
                onOpenGenre = {},
            )
        }
        assertNoPlex()
        scrollTo("Vos suggestions")
        rule.onAllNodesWithText("Vos suggestions").assertCountEquals(1)
    }

    @Test
    fun discoverWithSuggestionsHasNoStartCard() {
        val state = DiscoverUiState(
            shelves = DiscoverShelves.associateWith { ShelfState.Loaded(SampleData.titles(8), stale = false) },
            genres = GenresState.Loaded(SampleData.genres),
            personal = mapOf(PersonalRow.ForYou to SampleData.titles(8, offset = 5)),
            forYouPending = false,
        )
        show {
            DiscoverContent(
                state = state,
                emptyWatchlist = true,
                onRefresh = {},
                onRetryShelf = {},
                onRetryGenres = {},
                onOpenTitle = {},
                onOpenSearch = {},
                onOpenGenre = {},
            )
        }
        scrollTo("Pour toi")
        rule.onAllNodesWithText("Vos suggestions").assertCountEquals(0)
    }
}
