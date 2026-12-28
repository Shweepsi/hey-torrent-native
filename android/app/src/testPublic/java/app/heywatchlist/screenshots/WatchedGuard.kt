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
 * titres vus ont leur liste, une demande qui attend ne se marque pas « Vu »
 * depuis la Watchlist,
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

    /** Fait défiler l'onglet jusqu'au titre. */
    private fun scrollTo(title: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(title))
    }

    // Les titres vus ont leur liste, derrière « Vus » : jamais à la suite des titres à voir.
    @Test
    fun watchedTitlesAreBehindTheirTab() {
        val entries = SampleData.watchlist
        // Un titre vu n'a plus de demande : son état est vide.
        val seen = entries.last().copy(state = null, refusalReason = null, pending = false, watchedAt = 1_790_000_000L)
        show {
            WatchlistContent(
                state = WatchlistUiState(entries = entries.dropLast(1) + seen, loaded = true, plexMode = true),
                onRefresh = {},
                onOpenTitle = {},
            )
        }
        rule.onNodeWithText("À voir").assertIsSelected()
        entries.dropLast(1).forEach { scrollTo(it.title) }
        rule.onAllNodesWithText(seen.title).assertCountEquals(0)
        scrollTo("Vus")
        rule.onNodeWithText("Vus").performClick()
        rule.waitForIdle()
        scrollTo(seen.title)
        rule.onAllNodesWithText(entries.first().title).assertCountEquals(0)
        rule.onAllNodes(hasContentDescription("Marquer «\u00A0${seen.title}\u00A0» comme vu")).assertCountEquals(0)
        // Tout est vu dans cette liste : pas de pastille « Vu » sur l'affiche.
        rule.onAllNodesWithText("Vu").assertCountEquals(0)
    }

    // Mode Plex : ce qui se regarde d'abord, avec « Vu » ; un titre en attente se marque
    // depuis sa fiche, qui demande confirmation (choix du propriétaire, 2026-12-28).
    @Test
    fun onlyAReadyTitleHasTheWatchedButtonInPlexMode() {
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
        scrollTo("Prêts à regarder")
        scrollTo("En attente")
        entries.forEach { entry ->
            scrollTo(entry.title)
            val buttons = if (entry.state == RequestState.Available) 1 else 0
            rule.onAllNodes(hasContentDescription("Marquer «\u00A0${entry.title}\u00A0» comme vu")).assertCountEquals(buttons)
        }
        val ready = entries.first { it.state == RequestState.Available }
        scrollTo(ready.title)
        rule.onNode(hasContentDescription("Marquer «\u00A0${ready.title}\u00A0» comme vu")).performClick()
        assertEquals(1, marked)
    }

    @Test
    fun aRequestedTitlePageAsksBeforeMarkingWatched() {
        val detail = SampleData.seriesDetail
        val requested = SampleData.watchlist.first { it.state == RequestState.Requested }
            .copy(kind = detail.summary.kind, id = detail.summary.id, title = detail.summary.title)
        var marked = 0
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
                onSetWatched = { watched -> if (watched) marked++ },
            )
        }
        rule.onAllNodesWithText("Demandé").assertCountEquals(1)
        rule.onNodeWithText("Vu").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Marquer comme vu ?").assertCountEquals(1)
        assertEquals("rien avant la confirmation", 0, marked)
        rule.onNodeWithText("Marquer comme vu").performClick()
        rule.waitForIdle()
        assertEquals(1, marked)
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
            forYouPending = false,
        )
        show {
            CompositionLocalProvider(LocalPosterMarks provides PosterMarks(seen = setOf(titles[0].key))) {
                DiscoverContent(
                    state = state,
                    emptyWatchlist = false,
                    onRefresh = {},
                    onRetryShelf = {},
                    onOpenTitle = {},
                    onOpenSearch = {},
                )
            }
        }
        // Le titre vu n'est proposé nulle part (ni rangées, ni carrousel) ; les autres le sont.
        rule.onAllNodesWithText(titles[0].title).assertCountEquals(0)
        rule.onAllNodesWithText(titles[1].title).onFirst().assertExists()
    }
}
