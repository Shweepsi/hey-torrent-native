package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.discover.DetailContent
import app.heywatchlist.ui.discover.DetailUiState
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.WatchlistUiState
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garde-fous du design validé par le propriétaire (v0.13.9, `docs/DESIGN.md`,
 * « Design validé ») : ce qu'il a demandé explicitement et qui ne doit pas
 * revenir en arrière sans son accord. Lancés avec les captures (`-Pscreenshots`,
 * job « Captures d'écran » de la CI Android).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class DesignGuard {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    private val detail = SampleData.seriesDetail

    private fun showDetail(entries: List<WatchlistEntry>, shown: TitleDetail = detail) {
        rule.setContent {
            HeyTheme(darkTheme = false) {
                AppBackdrop {
                    DetailContent(
                        state = DetailUiState.Loaded(shown),
                        // Design validé en mode Plex (v0.13.9).
                        watchlist = WatchlistUiState(entries = entries, loaded = true, plexMode = true),
                        onBack = {},
                        onOpenTitle = {},
                        onRetry = {},
                        onToggleSeason = {},
                        onRetrySeason = {},
                        onAddToWatchlist = {},
                        onRemoveFromWatchlist = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    // Zone d'actions de la fiche (refaite avec le propriétaire, 2026-12-03) : « Vu » à
    // gauche, « Watchlist » à droite, à parts égales, sur une rangée, seules.
    @Test
    fun watchedAndWatchlistShareTheRow() {
        showDetail(entries = emptyList())
        val watched = rule.onNodeWithText("Vu").getBoundsInRoot()
        val watchlist = rule.onNodeWithText("Watchlist").getBoundsInRoot()
        assertTrue("même rangée", abs((watched.top - watchlist.top).value) < 1f)
        assertTrue("Vu à gauche", watched.right <= watchlist.left)
        assertTrue("parts égales", abs((watched.width - watchlist.width).value) < 1f)
    }

    // La bande-annonce (et « Regarder sur Plex ») suivent le synopsis (2026-12-03), pas les
    // bascules : pas de bloc de quatre boutons. Toujours un libellé : un rond ▶ seul
    // désoriente. « Où regarder » n'annonce que des plateformes (2026-12-28).
    @Test
    fun trailerFollowsTheOverviewUnderNoTitle() {
        showDetail(entries = emptyList())
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Bande-annonce"))
        val overview = rule.onNodeWithText(detail.summary.overview).getBoundsInRoot()
        val trailer = rule.onNodeWithText("Bande-annonce").getBoundsInRoot()
        assertTrue("bande-annonce sous le synopsis", trailer.top >= overview.bottom)
        assertTrue("libellé lisible", trailer.width > 120.dp)
        rule.onAllNodesWithText("Où regarder").assertCountEquals(0)
    }

    // Fiche raccourcie (2026-12-28) : ni votes, ni accroche, ni titre « Synopsis ».
    @Test
    fun detailKeepsToWhatHelpsChoosing() {
        showDetail(entries = emptyList())
        rule.onAllNodes(hasText("votes", substring = true)).assertCountEquals(0)
        rule.onAllNodesWithText("Synopsis").assertCountEquals(0)
        rule.onAllNodesWithText(detail.tagline.orEmpty()).assertCountEquals(0)
        rule.onAllNodesWithText("Drame, crime, mystère").assertCountEquals(1)
    }

    // « Modifier » est à côté de « Saisons », pas sous les bascules, et ouvre une feuille.
    @Test
    fun seasonsAreEditedNextToTheirList() {
        showDetail(entries = SampleData.watchlist.filter { it.id == detail.summary.id })
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Saison 1"))
        val title = rule.onNodeWithText("Saisons").getBoundsInRoot()
        val edit = rule.onNodeWithContentDescription("Modifier les saisons")
        assertTrue("même rangée", edit.getBoundsInRoot().let { it.top < title.bottom && it.bottom > title.top })
        edit.performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Quelles saisons vous intéressent ?").assertCountEquals(1)
    }

    @Test
    fun seasonsAreNotEditedBeforeTheSeriesIsAdded() {
        showDetail(entries = emptyList())
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Saison 1"))
        rule.onAllNodesWithContentDescription("Modifier les saisons").assertCountEquals(0)
    }

    // Titre dans la watchlist : les bascules restent à leur place, l'état est une
    // pastille sous le titre, rien ne s'intercale (ni encart, ni « Retirer »).
    @Test
    fun inWatchlistKeepsTheSameZone() {
        showDetail(entries = SampleData.watchlist.filter { it.id == detail.summary.id })
        rule.onAllNodesWithText("Retirer").assertCountEquals(0)
        rule.onAllNodesWithText("Watchlist").assertCountEquals(1)
        val state = rule.onNodeWithText("Bientôt sur Plex").getBoundsInRoot()
        val watched = rule.onNodeWithText("Vu").getBoundsInRoot()
        assertTrue("pastille au-dessus des bascules", state.bottom <= watched.top)
    }

    // Film déjà sur Plex, en mode Plex : la même zone qu'ailleurs (« Watchlist » le garde
    // de côté sans demande) ; « Sur Plex » en pastille sous le titre.
    @Test
    fun movieOnPlexKeepsTheSameZone() {
        showDetail(entries = emptyList(), shown = SampleData.movieOnPlexDetail)
        rule.onAllNodesWithText("Watchlist").assertCountEquals(1)
        rule.onAllNodesWithText("Vu").assertCountEquals(1)
        // La première : les titres similaires sur Plex portent aussi la pastille, plus bas.
        val pill = rule.onAllNodesWithText("Sur Plex").onFirst().getBoundsInRoot()
        val watchlist = rule.onNodeWithText("Watchlist").getBoundsInRoot()
        assertTrue("pastille au-dessus des bascules", pill.bottom <= watchlist.top)
    }

    // Jamais de titre dans la barre du haut : le nom n'apparaît qu'une fois, dans l'en-tête.
    @Test
    fun topBarHasNoTitle() {
        showDetail(entries = emptyList())
        rule.onAllNodesWithText(detail.summary.title).assertCountEquals(1)
    }
}
