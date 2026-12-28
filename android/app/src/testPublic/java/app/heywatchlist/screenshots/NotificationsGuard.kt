package app.heywatchlist.screenshots

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.heywatchlist.ui.components.AppBackdrop
import app.heywatchlist.ui.components.HeyRowGroup
import app.heywatchlist.ui.settings.NotificationsRowContent
import app.heywatchlist.ui.theme.HeyTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garde-fous de la ligne des notifications (Réglages) : elle dit si le
 * téléphone les autorise et ouvre les réglages du système. Lancés avec les captures, comme [DesignGuard].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Screenshots.PHONE, application = Application::class)
class NotificationsGuard {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    private var opened = 0

    private fun show(configured: Boolean = true, allowed: Boolean, plexMode: Boolean = false) {
        rule.setContent {
            HeyTheme(darkTheme = false) {
                AppBackdrop {
                    HeyRowGroup {
                        NotificationsRowContent(
                            configured = configured,
                            allowed = allowed,
                            plexMode = plexMode,
                            onOpenSettings = { opened++ },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun allowedNotificationsSayTheyAreOn() {
        show(allowed = true)
        rule.onAllNodesWithText("Activées").assertCountEquals(1)
        rule.onAllNodesWithText("Désactivées").assertCountEquals(0)
    }

    @Test
    fun blockedNotificationsSayTheyAreOffAndOpenTheSystemSettings() {
        show(allowed = false)
        rule.onAllNodesWithText("Activées").assertCountEquals(0)
        rule.onNodeWithText("Désactivées").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aVersionWithoutNotificationsShowsNoState() {
        show(configured = false, allowed = false)
        rule.onAllNodesWithText("Pas disponibles dans cette version").assertCountEquals(1)
        rule.onAllNodesWithText("Désactivées").assertCountEquals(0)
        rule.onNodeWithText("Notifications").assertHasNoClickAction()
    }

    // Seul un compte en mode Plex entend parler de Plex.
    @Test
    fun aFreeAccountReadsNothingAboutPlex() {
        show(allowed = true, plexMode = false)
        rule.onAllNodes(hasText("Plex", substring = true)).assertCountEquals(0)
    }
}
