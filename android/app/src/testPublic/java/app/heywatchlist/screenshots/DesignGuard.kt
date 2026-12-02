package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.discover.DetailContent
import app.heywatchlist.ui.discover.DetailUiState
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.WatchlistUiState
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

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

    // Titre pas encore dans la watchlist : « ▶ Bande-annonce » et « + Ajouter »
    // côte à côte, à parts égales. Jamais un rond ▶ sans libellé.
    @Test
    fun trailerAndAddShareTheRow() {
        showDetail(entries = emptyList())
        val trailer = rule.onNodeWithText("Bande-annonce").getBoundsInRoot()
        val add = rule.onNodeWithText("Ajouter").getBoundsInRoot()
        rule.onAllNodesWithText("Ajouter à ma watchlist").assertCountEquals(0)
        assertTrue("même rangée", abs((trailer.top - add.top).value) < 1f)
        assertTrue("bande-annonce à gauche", trailer.right <= add.left)
        assertTrue("parts égales", abs((trailer.width - add.width).value) < 1f)
        assertTrue("libellés lisibles", trailer.width > 120.dp)
    }

    // Titre dans la watchlist : état compact sur une ligne, bande-annonce libellée dessous.
    @Test
    fun inWatchlistKeepsLabelledTrailer() {
        showDetail(entries = SampleData.watchlist.filter { it.id == detail.summary.id })
        rule.onAllNodesWithText("Dans ma watchlist").assertCountEquals(1)
        val remove = rule.onNodeWithText("Retirer").getBoundsInRoot()
        val trailer = rule.onNodeWithText("Bande-annonce").getBoundsInRoot()
        assertTrue("bande-annonce sous l'état", trailer.top >= remove.bottom)
    }

    // Film déjà sur Plex (demandé par le propriétaire, v0.14.0) : « Sur Plex » remplace
    // le bouton d'ajout, la bande-annonce libellée reste dessous.
    @Test
    fun movieOnPlexIsNotRequested() {
        showDetail(entries = emptyList(), shown = SampleData.movieOnPlexDetail)
        rule.onAllNodesWithText("Ajouter").assertCountEquals(0)
        // La première : les titres similaires sur Plex portent aussi la pastille, plus bas.
        val notice = rule.onAllNodesWithText("Sur Plex").onFirst().getBoundsInRoot()
        val trailer = rule.onNodeWithText("Bande-annonce").getBoundsInRoot()
        assertTrue("bande-annonce sous l'encart", trailer.top >= notice.bottom)
    }

    // Jamais de titre dans la barre du haut : le nom n'apparaît qu'une fois, dans l'en-tête.
    @Test
    fun topBarHasNoTitle() {
        showDetail(entries = emptyList())
        rule.onAllNodesWithText(detail.summary.title).assertCountEquals(1)
    }
}
