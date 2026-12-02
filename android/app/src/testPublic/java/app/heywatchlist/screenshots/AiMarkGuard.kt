package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.heywatchlist.ui.components.AiButton
import app.heywatchlist.ui.components.AppBackdrop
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
 * répond au toucher. Lancé avec les captures, comme [DesignGuard].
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

    @Test
    fun theAiButtonIsNamedByWhatItDoesAndAnswersATap() {
        var taps = 0
        show { AiButton(contentDescription = "Demander à l’IA", onClick = { taps++ }) }
        rule.onNodeWithContentDescription("Demander à l’IA").assertHasClickAction().performClick()
        assertEquals(1, taps)
    }
}
