package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import app.heywatchlist.core.RequestState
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
import app.heywatchlist.ui.discover.ShelfState
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.WatchlistContent
import app.heywatchlist.ui.watchlist.WatchlistUiState
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garde-fous de « Vu » (2026-12-02) : le bouton existe aussi en mode Plex, les
 * titres vus ont leur section, une demande qui attend ne se marque pas « Vu »,
 * la pastille « Vu » l'emporte sur « Sur Plex »
 * sur une affiche, et Découvrir ne propose pas ce qui est vu. Lancés avec les
 * captures, comme [DesignGuard].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class WatchedGuard {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { HeyTheme(darkTheme = false) { AppBackdrop { content() } } }
        rule.waitForIdle()
    }

    @Test
    fun aTitleCanBeMarkedWatchedFromItsPageInPlexMode() {
        show {
            DetailContent(
                state = DetailUiState.Loaded(SampleData.seriesDetail),
                watchlist = WatchlistUiState(entries = emptyList(), loaded = true, plexMode = true),
                onBack = {},
                onOpenTitle = {},
                onRetry = {},
                onToggleSeason = {},
                onRetrySeason = {},
                onAddToWatchlist = {},
                onRemoveFromWatchlist = {},
            )
        }
        rule.onAllNodesWithText("Vu").assertCountEquals(1)
    }

    @Test
    fun watchedTitlesHaveTheirOwnSectionInPlexMode() {
        val entries = SampleData.watchlist
        // Un titre vu n'a plus de demande : son état est vide.
        val seen = entries.last().copy(state = null, refusalReason = null, watchedAt = 1_790_000_000L)
        show {
            WatchlistContent(
                state = WatchlistUiState(entries = entries.dropLast(1) + seen, loaded = true, plexMode = true),
                onRefresh = {},
                onOpenTitle = {},
            )
        }
        rule.onAllNodes(hasContentDescription("Marquer « ${entries.first().title} » comme vu")).assertCountEquals(1)
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(seen.title))
        rule.onAllNodesWithText("Déjà vus").assertCountEquals(1)
        rule.onAllNodes(hasContentDescription("Marquer « ${seen.title} » comme vu")).assertCountEquals(0)
    }

    // Une demande qui attend (demandée ou en cours) se marque « Vu » après confirmation :
    // cela la retire (décision du propriétaire, 2026-12-03). Chaque titre à voir a « Vu ».
    @Test
    fun aPendingRequestIsMarkedWatchedAfterConfirmation() {
        val entries = SampleData.watchlist
        var marked = 0
        show {
            WatchlistContent(
                state = WatchlistUiState(entries = entries, loaded = true, plexMode = true),
                onRefresh = {},
                onOpenTitle = {},
                onMarkWatched = { marked++ },
            )
        }
        entries.forEach { entry ->
            rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(entry.title))
            rule.onAllNodes(hasContentDescription("Marquer «\u00A0${entry.title}\u00A0» comme vu")).assertCountEquals(1)
        }
        val requested = entries.first { it.state == RequestState.Requested }
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(requested.title))
        rule.onNode(hasContentDescription("Marquer «\u00A0${requested.title}\u00A0» comme vu")).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Marquer comme vu ?").assertCountEquals(1)
        assertEquals("rien avant la confirmation", 0, marked)
        rule.onNodeWithText("Marquer comme vu").performClick()
        rule.waitForIdle()
        assertEquals(1, marked)
    }

    @Test
    fun aRequestedTitlePageAsksBeforeMarkingWatched() {
        val detail = SampleData.seriesDetail
        val requested = SampleData.watchlist.first { it.state == RequestState.Requested }
            .copy(kind = detail.summary.kind, id = detail.summary.id, title = detail.summary.title)
        show {
            DetailContent(
                state = DetailUiState.Loaded(detail),
                watchlist = WatchlistUiState(entries = listOf(requested), loaded = true, plexMode = true),
                onBack = {},
                onOpenTitle = {},
                onRetry = {},
                onToggleSeason = {},
                onRetrySeason = {},
                onAddToWatchlist = {},
                onRemoveFromWatchlist = {},
            )
        }
        rule.onAllNodesWithText("Demandé").assertCountEquals(1)
        rule.onNodeWithText("Vu").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Marquer comme vu ?").assertCountEquals(1)
    }

    // Une bascule allumée au plus (retour du propriétaire, 2026-12-03) : un titre vu
    // n'allume pas « Watchlist », qui le remet à voir.
    @Test
    fun aWatchedTitleLeavesWatchlistOff() {
        val detail = SampleData.seriesDetail
        val seen = SampleData.watchlist.first()
            .copy(kind = detail.summary.kind, id = detail.summary.id, title = detail.summary.title, state = null, watchedAt = 1_790_000_000L)
        var unwatched = 0
        show {
            DetailContent(
                state = DetailUiState.Loaded(detail),
                watchlist = WatchlistUiState(entries = listOf(seen), loaded = true, plexMode = true),
                onBack = {},
                onOpenTitle = {},
                onRetry = {},
                onToggleSeason = {},
                onRetrySeason = {},
                onAddToWatchlist = {},
                onRemoveFromWatchlist = {},
                onSetWatched = { watched -> if (!watched) unwatched++ },
            )
        }
        rule.onNodeWithText("Vu").assertIsSelected()
        rule.onNodeWithText("Watchlist").assertIsNotSelected().performClick()
        rule.waitForIdle()
        assertEquals("remis à voir, sans question", 1, unwatched)
        rule.onAllNodesWithText("Retirer de ma watchlist ?").assertCountEquals(0)
    }

    @Test
    fun seenWinsOverOnPlexOnAPoster() {
        val titles = SampleData.titles(3).map { it.copy(onPlex = true) }
        // En mode Plex, seuls les titres vus sont marqués : pas de marque-page.
        val marks = PosterMarks(seen = setOf(titles[0].key))
        show {
            CompositionLocalProvider(LocalPosterMarks provides marks) {
                Row {
                    titles.forEach { TitleCard(it, onClick = {}, modifier = Modifier.width(110.dp)) }
                }
            }
        }
        rule.onAllNodesWithText("Vu").assertCountEquals(1)
        rule.onAllNodesWithText("Sur Plex").assertCountEquals(2)
        rule.onAllNodes(hasContentDescription("Dans ma watchlist")).assertCountEquals(0)
    }

    @Test
    fun discoverHidesTheTitlesAlreadySeen() {
        val titles = SampleData.titles(4)
        val state = DiscoverUiState(
            shelves = DiscoverShelves.associateWith { ShelfState.Loaded(titles, stale = false) },
            genres = GenresState.Loaded(SampleData.genres),
            forYouPending = false,
        )
        show {
            CompositionLocalProvider(LocalPosterMarks provides PosterMarks(seen = setOf(titles[0].key))) {
                DiscoverContent(
                    state = state,
                    emptyWatchlist = false,
                    onRefresh = {},
                    onRetryShelf = {},
                    onRetryGenres = {},
                    onOpenTitle = {},
                    onOpenSearch = {},
                    onOpenGenre = {},
                )
            }
        }
        // Le titre vu n'est proposé nulle part (ni rangées, ni carrousel) ; les autres le sont.
        rule.onAllNodesWithText(titles[0].title).assertCountEquals(0)
        rule.onAllNodesWithText(titles[1].title).onFirst().assertExists()
    }
}
