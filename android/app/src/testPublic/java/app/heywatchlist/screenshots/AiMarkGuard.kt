package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.discover.GenresState
import app.heywatchlist.ui.discover.SearchContent
import app.heywatchlist.ui.discover.SearchState
import app.heywatchlist.ui.discover.SearchUiState
import app.heywatchlist.ui.theme.HeyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garde-fou du libellé « IA » (2026-12-02) : le bouton de la recherche se
 * trouve par ce qu'il fait (« Demander à l'IA »), pas par son libellé, et il
 * répond au toucher ; sans rien de saisi, des idées et les genres. Lancé avec les captures, comme [DesignGuard].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class AiMarkGuard {
    @get:Rule
    val rule = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { HeyTheme(darkTheme = false) { AppBackdrop { content() } } }
        rule.waitForIdle()
    }

    private fun showSearch(text: String, state: SearchUiState) = show {
        SearchContent(
            text = text,
            onTextChange = { typed += it },
            state = state,
            onBack = {},
            onRetry = {},
            onLoadMore = {},
            onOpenTitle = {},
            onAsk = { asked++ },
            onOpenGenre = { genres += it.name },
        )
    }

    private val typed = mutableListOf<String>()
    private val genres = mutableListOf<String>()
    private var asked = 0
    private val idle = SearchUiState(genres = GenresState.Loaded(SampleData.genres))

    @Test
    fun theAskButtonFollowsTheTypedTextAndAnswersATap() {
        showSearch("un polar", SearchUiState(query = "un polar", state = SearchState.Loading))
        rule.onNodeWithText("Demander à l’IA").assertHasClickAction().performClick()
        assertEquals(1, asked)
    }

    @Test
    fun theAskButtonLeavesOnceTheAiHasAnswered() {
        val answer = SearchState.Results(SampleData.titles(3), nextPage = null, byAssistant = true)
        showSearch("un polar", SearchUiState(query = "un polar", state = answer, asked = true))
        rule.onAllNodesWithText("Demander à l’IA").assertCountEquals(0)
        rule.onAllNodesWithText("Proposés par l’IA").assertCountEquals(1)
    }

    // Rien de saisi : une idée part chez l'IA d'un toucher, et les genres sont là (2026-12-28).
    @Test
    fun anEmptySearchOffersIdeasAndGenres() {
        showSearch("", idle)
        rule.onAllNodesWithText("Demander à l’IA").assertCountEquals(0)
        rule.onNodeWithText("Un thriller nordique").performScrollTo().performClick()
        assertEquals(listOf("Un thriller nordique"), typed)
        assertEquals(1, asked)
        rule.onNodeWithText("Comédie").performScrollTo().performClick()
        assertEquals(listOf("Comédie"), genres)
    }
}
