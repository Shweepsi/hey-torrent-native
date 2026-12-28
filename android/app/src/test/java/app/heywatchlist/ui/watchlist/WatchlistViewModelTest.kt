package app.heywatchlist.ui.watchlist

import app.heywatchlist.MainDispatcherRule
import app.heywatchlist.core.FakeWatchlistGateway
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.RequestState
import app.heywatchlist.core.SeasonProgress
import app.heywatchlist.core.WatchlistFailure
import app.heywatchlist.core.entryOf
import app.heywatchlist.core.titleOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WatchlistViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeWatchlistGateway()

    @Test
    fun openingShowsTheLocalCopyThenSynchronises() = runTest(main.dispatcher) {
        gateway.stored += entryOf(603, state = RequestState.InProgress)
        val viewModel = WatchlistViewModel(gateway)
        assertFalse(viewModel.uiState.value.loaded)

        viewModel.open()
        advanceUntilIdle()

        assertEquals(listOf("entries", "refresh"), gateway.calls)
        val state = viewModel.uiState.value
        assertTrue(state.loaded)
        assertFalse(state.refreshing)
        assertEquals(RequestState.InProgress, state.entryFor(MediaKind.Movie, 603)?.state)
        assertNull(state.entryFor(MediaKind.Tv, 603))
    }

    @Test
    fun aPersonalEntryHasNoRequestAndTheModeFollowsTheProfile() = runTest(main.dispatcher) {
        gateway.stored += entryOf(603, state = null)
        val viewModel = WatchlistViewModel(gateway)
        // Avant la lecture du profil : compte libre, jamais « chaque ajout est une demande ».
        assertFalse(viewModel.uiState.value.plexMode)
        viewModel.open()
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertFalse(state.plexMode)
        assertNull(state.entryFor(MediaKind.Movie, 603)?.state)
        viewModel.setPlexMode(true)
        assertTrue(viewModel.uiState.value.plexMode)
    }

    @Test
    fun addingASeriesSendsTheChosenSeasons() = runTest(main.dispatcher) {
        val viewModel = WatchlistViewModel(gateway)
        viewModel.add(titleOf(95396, MediaKind.Tv), listOf(1, 2))
        assertTrue(watchlistKey(MediaKind.Tv, 95396) in viewModel.uiState.value.busy)
        advanceUntilIdle()

        assertEquals(listOf("add Tv-95396 [1, 2]", "refresh"), gateway.calls)
        val state = viewModel.uiState.value
        assertTrue(state.busy.isEmpty())
        assertEquals(listOf(1, 2), state.entryFor(MediaKind.Tv, 95396)?.seasons)
    }

    @Test
    fun aChangeShowsAtOnceWhileTheServerIsStillSlow() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        gateway.syncGate = gate
        val viewModel = WatchlistViewModel(gateway)
        viewModel.add(titleOf(603), null)
        runCurrent()
        // L'envoi est lancé mais n'a pas fini : le titre est déjà à l'écran, en attente, et plus rien n'est bloqué.
        assertEquals(listOf("add Movie-603 null", "refresh"), gateway.calls)
        val shown = viewModel.uiState.value
        assertTrue(shown.entryFor(MediaKind.Movie, 603)?.pending == true)
        assertTrue(shown.busy.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.entryFor(MediaKind.Movie, 603)?.pending == false)
        assertFalse(viewModel.uiState.value.refreshing)
    }

    @Test
    fun aChangeMadeDuringASyncIsSentByAnotherOne() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        gateway.syncGate = gate
        val viewModel = WatchlistViewModel(gateway)
        viewModel.add(titleOf(603), null)
        runCurrent()
        viewModel.add(titleOf(604), null)
        runCurrent()
        // Le premier envoi est en cours : le second titre est déjà là, sans attendre, et n'ouvre pas d'envoi parallèle.
        assertEquals(2, viewModel.uiState.value.entries.size)
        assertEquals(1, gateway.calls.count { it == "refresh" })

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, gateway.calls.count { it == "refresh" })
        assertTrue(viewModel.uiState.value.entries.none { it.pending })
    }

    @Test
    fun aWatchedTitleMovesToTheWatchedEntriesAndBack() = runTest(main.dispatcher) {
        gateway.stored += entryOf(603, state = null)
        val viewModel = WatchlistViewModel(gateway)
        viewModel.setWatched(titleOf(603), watched = true)
        advanceUntilIdle()
        assertEquals(listOf("watched Movie-603 true", "refresh"), gateway.calls)
        assertEquals(true, viewModel.uiState.value.entryFor(MediaKind.Movie, 603)?.watched)

        viewModel.setWatched(titleOf(603), watched = false)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.value.entryFor(MediaKind.Movie, 603)?.watched)
        assertTrue(viewModel.uiState.value.busy.isEmpty())
    }

    /** « Prêts à regarder » en mode Plex : arrivé, gardé sans demande, ou des saisons sur Plex. */
    @Test
    fun onlyWhatCanBeWatchedIsReady() {
        assertTrue(entryOf(1, state = RequestState.Available).readyToWatch)
        assertTrue(entryOf(1, state = null).readyToWatch)
        assertFalse(entryOf(1, state = null, pending = true).readyToWatch)
        assertFalse(entryOf(1, state = RequestState.Requested).readyToWatch)
        assertFalse(entryOf(1, state = RequestState.InProgress).readyToWatch)
        assertFalse(entryOf(1, state = RequestState.Refused).readyToWatch)
        val partly = entryOf(95, MediaKind.Tv).copy(seasonProgress = SeasonProgress(onPlex = listOf(1), waiting = listOf(2)))
        assertTrue(partly.readyToWatch)
        assertFalse(partly.copy(seasonProgress = SeasonProgress(onPlex = listOf(1), seen = listOf(1), waiting = listOf(2))).readyToWatch)
    }

    @Test
    fun seasonsMarkedSeenKeepTheRequest() = runTest(main.dispatcher) {
        val waiting = entryOf(95, MediaKind.Tv, seasons = listOf(1, 2, 3))
            .copy(seasonProgress = SeasonProgress(onPlex = listOf(1, 2), seen = listOf(1), announced = listOf(3)))
        assertTrue(waiting.hasSeasonsToSee)
        gateway.stored += waiting
        val viewModel = WatchlistViewModel(gateway)
        viewModel.markSeasonsSeen(95)
        advanceUntilIdle()
        val entry = viewModel.uiState.value.entryFor(MediaKind.Tv, 95)
        assertEquals(listOf("seen Tv-95", "refresh"), gateway.calls)
        assertEquals(false, entry?.watched)
        assertEquals(RequestState.Requested, entry?.state)
        // Tout ce qui est sur Plex est vu : « Vu » vaudra pour toute la série, après confirmation.
        assertEquals(false, entry?.hasSeasonsToSee)
    }

    @Test
    fun aChangeIsNotSentTwiceWhileItIsOnItsWay() = runTest(main.dispatcher) {
        val viewModel = WatchlistViewModel(gateway)
        viewModel.add(titleOf(603), null)
        viewModel.add(titleOf(603), null)
        advanceUntilIdle()
        assertEquals(1, gateway.calls.count { it.startsWith("add") })
    }

    @Test
    fun offlineChangesAreShownAsPending() = runTest(main.dispatcher) {
        gateway.offline = true
        val viewModel = WatchlistViewModel(gateway)
        viewModel.add(titleOf(603), null)
        advanceUntilIdle()

        // L'envoi n'a pas joint le serveur : le titre reste là, en attente, sans message d'erreur.
        val state = viewModel.uiState.value
        assertTrue(state.offline)
        assertTrue(state.entryFor(MediaKind.Movie, 603)?.pending == true)
        assertNull(state.message)
    }

    @Test
    fun aChangeRefusedByTheServerDisappearsWithAMessage() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        gateway.syncGate = gate
        gateway.rejectOnSync = true
        val viewModel = WatchlistViewModel(gateway)
        viewModel.add(titleOf(999), null)
        runCurrent()
        // Montré aussitôt, le temps que le serveur réponde…
        assertTrue(viewModel.uiState.value.entryFor(MediaKind.Movie, 999) != null)
        gate.complete(Unit)
        advanceUntilIdle()

        // … puis retiré, avec le message, quand le serveur refuse.
        assertEquals(listOf("add Movie-999 null", "refresh"), gateway.calls)
        assertEquals(WatchlistFailure.Rejected, viewModel.uiState.value.message)
        assertNull(viewModel.uiState.value.entryFor(MediaKind.Movie, 999))
        viewModel.consumeMessage()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun removingATitleTakesItOutOfTheList() = runTest(main.dispatcher) {
        gateway.stored += entryOf(603)
        val viewModel = WatchlistViewModel(gateway)
        viewModel.open()
        advanceUntilIdle()

        viewModel.remove(MediaKind.Movie, 603)
        runCurrent()
        assertTrue(viewModel.uiState.value.entries.isEmpty())
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.entries.isEmpty())
    }

    @Test
    fun aFailedRefreshKeepsWhatIsShown() = runTest(main.dispatcher) {
        gateway.stored += entryOf(603)
        val viewModel = WatchlistViewModel(gateway)
        gateway.failure = WatchlistFailure.Unknown
        viewModel.open()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, state.entries.size)
        assertFalse(state.refreshing)
        assertEquals(WatchlistFailure.Unknown, state.message)
    }
}
