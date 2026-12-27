package app.heywatchlist.screenshots

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import app.heywatchlist.diagnostics.CrashReport
import app.heywatchlist.ui.discover.DetailContent
import app.heywatchlist.ui.discover.DetailUiState
import app.heywatchlist.ui.main.Tab
import app.heywatchlist.ui.main.TabsScaffold
import app.heywatchlist.ui.theme.isNight
import app.heywatchlist.ui.watchlist.WatchlistContent
import app.heywatchlist.ui.watchlist.WatchlistUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Android 10, version minimum : les écrans s'y affichent sans flou et le code
 * propre aux versions suivantes n'y est pas appelé. Lancé avec les captures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = Screenshots.PHONE, application = Application::class)
class Android10Guard {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun images() = Screenshots.installFakeImages()

    // Au lancement, l'app cherche un rapport de plantage : l'historique du système n'existe pas ici.
    @Test
    fun crashReportWorksWithoutSystemHistory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        CrashReport.dismiss(context)
        assertNull(CrashReport.pending(context))
    }

    @Test
    fun nightModeIsRead() {
        assertTrue(Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_YES }.isNight)
        assertFalse(Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_NO }.isNight)
    }

    @Test
    fun fiche() = Screenshots.capture(rule, "android10-fiche") { DetailScene() }

    @Test
    fun ficheSombre() = Screenshots.capture(rule, "android10-fiche-sombre", dark = true, act = { scrollDown() }) { DetailScene() }

    @Test
    fun watchlist() = Screenshots.capture(rule, "android10-watchlist", act = { scrollDown() }) { WatchlistScene() }

    @Test
    fun watchlistSombre() = Screenshots.capture(rule, "android10-watchlist-sombre", dark = true) { WatchlistScene() }

    @Composable
    private fun DetailScene() = DetailContent(
        state = DetailUiState.Loaded(SampleData.seriesDetail),
        watchlist = WatchlistUiState(entries = SampleData.watchlist, loaded = true, plexMode = true),
        onBack = {},
        onOpenTitle = {},
        onRetry = {},
        onToggleSeason = {},
        onRetrySeason = {},
        onAddToWatchlist = {},
        onRemoveFromWatchlist = {},
    )

    @Composable
    private fun WatchlistScene() = TabsScaffold(selected = Tab.Watchlist, onSelect = {}) {
        WatchlistContent(
            state = WatchlistUiState(entries = SampleData.watchlist, loaded = true, plexMode = true),
            onRefresh = {},
            onOpenTitle = {},
        )
    }

    private fun ComposeContentTestRule.scrollDown() {
        onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.2f) }
    }
}
