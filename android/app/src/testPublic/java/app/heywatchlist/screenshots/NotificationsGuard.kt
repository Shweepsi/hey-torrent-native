package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.settings.NotificationsCardContent
import app.heywatchlist.ui.theme.HeyTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garde-fous de la carte des notifications (Réglages) : elle dit si le
 * téléphone les autorise, et propose les réglages du système seulement quand
 * elles sont coupées. Lancés avec les captures, comme [DesignGuard].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class NotificationsGuard {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    private fun show(configured: Boolean = true, allowed: Boolean, plexMode: Boolean = false) {
        rule.setContent {
            HeyTheme(darkTheme = false) {
                AppBackdrop {
                    NotificationsCardContent(configured = configured, allowed = allowed, plexMode = plexMode, onOpenSettings = {})
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun allowedNotificationsSayTheyAreOnWithoutAButton() {
        show(allowed = true)
        rule.onAllNodesWithText("Activées sur ce téléphone").assertCountEquals(1)
        rule.onAllNodesWithText("Désactivées sur ce téléphone").assertCountEquals(0)
        rule.onAllNodesWithText("Activer dans les réglages").assertCountEquals(0)
    }

    @Test
    fun blockedNotificationsSayTheyAreOffAndOpenTheSystemSettings() {
        show(allowed = false)
        rule.onAllNodesWithText("Désactivées sur ce téléphone").assertCountEquals(1)
        rule.onAllNodesWithText("Activées sur ce téléphone").assertCountEquals(0)
        rule.onAllNodesWithText("Activer dans les réglages").assertCountEquals(1)
    }

    @Test
    fun aVersionWithoutNotificationsShowsNoState() {
        show(configured = false, allowed = false)
        rule.onAllNodesWithText("Les notifications ne sont pas disponibles dans cette version de l’app.").assertCountEquals(1)
        rule.onAllNodesWithText("Désactivées sur ce téléphone").assertCountEquals(0)
        rule.onAllNodesWithText("Activer dans les réglages").assertCountEquals(0)
    }
}
