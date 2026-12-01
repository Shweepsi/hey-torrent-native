package app.heywatchlist.ui.discover

import app.heywatchlist.MainDispatcherRule
import app.heywatchlist.core.CatalogFailure
import app.heywatchlist.core.FakeCatalogGateway
import app.heywatchlist.core.ForYou
import app.heywatchlist.core.Genre
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.Shelf
import app.heywatchlist.core.failing
import app.heywatchlist.core.pageOf
import app.heywatchlist.core.titleOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DiscoverViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = FakeCatalogGateway()

    private fun loaded(state: DiscoverUiState, shelf: Shelf) = state.shelf(shelf) as ShelfState.Loaded

    @Test
    fun shelvesAreInTheOrderOfTheScreen() {
        assertEquals(
            listOf(
                Shelf.TrendingWeek,
                Shelf.NowPlayingMovies,
                Shelf.UpcomingMovies,
                Shelf.PopularMovies,
                Shelf.PopularSeries,
                Shelf.OnTheAirSeries,
                Shelf.TopRatedMovies,
                Shelf.TopRatedSeries,
            ),
            DiscoverShelves,
        )
        assertEquals(Shelf.entries.toSet(), DiscoverShelves.toSet())
    }

    @Test
    fun everythingLoadsOnceAtStart() = runTest(main.dispatcher) {
        catalog.onShelf = { shelf, _ -> pageOf(titleOf(shelf.ordinal.toLong())) }
        catalog.onGenres = { listOf(Genre(28, "Action")) }

        val viewModel = DiscoverViewModel(catalog)
        assertTrue(viewModel.uiState.value.shelves.values.all { it is ShelfState.Loading })
        advanceUntilIdle()

        val state = viewModel.uiState.value
        DiscoverShelves.forEach { assertEquals(1, loaded(state, it).titles.size) }
        assertEquals(GenresState.Loaded(listOf(Genre(28, "Action"))), state.genres)
        assertEquals(DiscoverShelves.map { it to 1 }.toSet(), catalog.shelfCalls.toSet())
        assertEquals(listOf(MediaKind.Movie), catalog.genreCalls)
        assertFalse(state.isStale)
    }

    @Test
    fun personalRowsLoadAtStartWithoutDuplicates() = runTest(main.dispatcher) {
        catalog.onForYou = { pageOf(titleOf(1), titleOf(1), titleOf(2, MediaKind.Tv)) }
        catalog.onRecentlyAdded = { pageOf(titleOf(3)) }

        val viewModel = DiscoverViewModel(catalog)
        assertTrue(viewModel.uiState.value.personal.isEmpty())
        advanceUntilIdle()

        val personal = viewModel.uiState.value.personal
        assertEquals(listOf(titleOf(1), titleOf(2, MediaKind.Tv)), personal[PersonalRow.ForYou])
        assertEquals(listOf(titleOf(3)), personal[PersonalRow.RecentlyOnPlex])
        assertEquals(1, catalog.forYouCalls)
        assertEquals(1, catalog.recentlyAddedCalls)
    }

    @Test
    fun forYouSaysWhenTheAssistantChose() = runTest(main.dispatcher) {
        catalog.onForYou = { pageOf(titleOf(1)) }
        catalog.onRecentlyAdded = { pageOf(titleOf(3)) }
        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.chosenByAssistant)

        catalog.forYouByAssistant = true
        viewModel.refresh()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.chosenByAssistant)
    }

    @Test
    fun forYouKeepsItsPlaceUntilItsFirstReadEndsEvenOnFailure() = runTest(main.dispatcher) {
        catalog.onForYou = { failing(CatalogFailure.Server) }
        val viewModel = DiscoverViewModel(catalog)
        assertTrue(viewModel.uiState.value.forYouPending)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.forYouPending)
    }

    @Test
    fun aFailingPersonalRowStaysAbsentAndDoesNotStopTheRest() = runTest(main.dispatcher) {
        catalog.onForYou = { failing(CatalogFailure.Server) }
        catalog.onRecentlyAdded = { pageOf(titleOf(3)) }
        catalog.onShelf = { _, _ -> pageOf(titleOf(1)) }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(PersonalRow.ForYou in state.personal)
        assertEquals(listOf(titleOf(3)), state.personal[PersonalRow.RecentlyOnPlex])
        DiscoverShelves.forEach { loaded(state, it) }
    }

    @Test
    fun refreshRereadsPersonalRowsAndKeepsThemOnFailure() = runTest(main.dispatcher) {
        catalog.onForYou = { pageOf(titleOf(1)) }
        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        catalog.onForYou = { failing(CatalogFailure.Network) }
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(listOf(titleOf(1)), viewModel.uiState.value.personal[PersonalRow.ForYou])

        catalog.onForYou = { pageOf() }
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), viewModel.uiState.value.personal[PersonalRow.ForYou])
        assertEquals(3, catalog.forYouCalls)
    }

    @Test
    fun aFailingShelfDoesNotStopTheOthers() = runTest(main.dispatcher) {
        catalog.onShelf = { shelf, _ ->
            if (shelf == Shelf.UpcomingMovies) failing(CatalogFailure.Server) else pageOf(titleOf(1))
        }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(ShelfState.Failed(CatalogFailure.Server), state.shelf(Shelf.UpcomingMovies))
        (DiscoverShelves - Shelf.UpcomingMovies).forEach { loaded(state, it) }
    }

    @Test
    fun anUnexpectedErrorBecomesAnUnknownFailureNotACrash() = runTest(main.dispatcher) {
        catalog.onShelf = { _, _ -> error("défaut du cœur") }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        assertEquals(ShelfState.Failed(CatalogFailure.Unknown), viewModel.uiState.value.shelf(Shelf.TrendingWeek))
    }

    @Test
    fun retryReadsOnlyTheFailedShelf() = runTest(main.dispatcher) {
        var failFirst = true
        catalog.onShelf = { shelf, _ ->
            if (shelf == Shelf.PopularSeries && failFirst) failing(CatalogFailure.Network) else pageOf(titleOf(1))
        }
        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()
        catalog.shelfCalls.clear()
        failFirst = false

        viewModel.retry(Shelf.TrendingWeek)
        viewModel.retry(Shelf.PopularSeries)
        advanceUntilIdle()

        assertEquals(listOf(Shelf.PopularSeries to 1), catalog.shelfCalls)
        loaded(viewModel.uiState.value, Shelf.PopularSeries)
    }

    @Test
    fun reloadFailedRetriesShelvesAndGenres() = runTest(main.dispatcher) {
        var offline = true
        catalog.onShelf = { _, _ -> if (offline) failing(CatalogFailure.Network) else pageOf(titleOf(1)) }
        catalog.onGenres = { if (offline) failing(CatalogFailure.Network) else listOf(Genre(1, "Drame")) }
        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()
        assertEquals(GenresState.Failed(CatalogFailure.Network), viewModel.uiState.value.genres)

        offline = false
        viewModel.reloadFailed()
        advanceUntilIdle()

        DiscoverShelves.forEach { loaded(viewModel.uiState.value, it) }
        assertEquals(GenresState.Loaded(listOf(Genre(1, "Drame"))), viewModel.uiState.value.genres)
    }

    @Test
    fun staleShelfRaisesTheBannerFlag() = runTest(main.dispatcher) {
        catalog.onShelf = { shelf, _ -> pageOf(titleOf(1), stale = shelf == Shelf.TopRatedSeries) }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isStale)
    }

    @Test
    fun duplicateTitlesInAShelfAreShownOnce() = runTest(main.dispatcher) {
        catalog.onShelf = { _, _ -> pageOf(titleOf(1), titleOf(1), titleOf(1, MediaKind.Tv)) }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        assertEquals(2, loaded(viewModel.uiState.value, Shelf.TrendingWeek).titles.size)
    }

    @Test
    fun refreshKeepsWhatIsShownWhileReading() = runTest(main.dispatcher) {
        val viewModel = DiscoverViewModel(catalog.apply { onShelf = { _, _ -> pageOf(titleOf(1)) } })
        advanceUntilIdle()
        val gate = CompletableDeferred<Unit>()
        catalog.onShelf = { _, _ ->
            gate.await()
            pageOf(titleOf(2))
        }

        viewModel.refresh()
        runCurrent()

        val during = viewModel.uiState.value
        assertTrue(during.refreshing)
        assertEquals(1L, loaded(during, Shelf.TrendingWeek).titles.single().id)

        gate.complete(Unit)
        advanceUntilIdle()

        val after = viewModel.uiState.value
        assertFalse(after.refreshing)
        assertEquals(2L, loaded(after, Shelf.TrendingWeek).titles.single().id)
    }

    @Test
    fun refreshThatFailsKeepsTheOldContent() = runTest(main.dispatcher) {
        val viewModel = DiscoverViewModel(catalog.apply { onShelf = { _, _ -> pageOf(titleOf(1)) } })
        advanceUntilIdle()
        catalog.onShelf = { _, _ -> failing(CatalogFailure.Network) }

        viewModel.refresh()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.refreshing)
        assertEquals(1L, loaded(state, Shelf.TrendingWeek).titles.single().id)
    }

    @Test
    fun aSecondRefreshWhileOneRunsIsIgnored() = runTest(main.dispatcher) {
        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()
        catalog.shelfCalls.clear()
        val gate = CompletableDeferred<Unit>()
        catalog.onShelf = { _, _ ->
            gate.await()
            pageOf(titleOf(1))
        }

        viewModel.refresh()
        viewModel.refresh()
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(DiscoverShelves.size, catalog.shelfCalls.size)
    }

    @Test
    fun whatTheDeviceKeptIsShownAtOnceAndStaysOnScreen() = runTest(main.dispatcher) {
        catalog.keptShelves = mapOf(Shelf.TrendingWeek to pageOf(titleOf(1), titleOf(1), titleOf(2)))
        catalog.keptGenres = listOf(Genre(28, "Action"))
        catalog.keptRecentlyAdded = pageOf(titleOf(3))
        val gate = CompletableDeferred<Unit>()
        catalog.onShelf = { shelf, _ ->
            gate.await()
            pageOf(titleOf(10 + shelf.ordinal.toLong()))
        }
        catalog.onGenres = {
            gate.await()
            listOf(Genre(35, "Comédie"))
        }
        catalog.onRecentlyAdded = {
            gate.await()
            pageOf(titleOf(4))
        }

        val viewModel = DiscoverViewModel(catalog)
        runCurrent()

        // Le serveur n'a pas encore répondu : la copie gardée est déjà là, sans doublon.
        var state = viewModel.uiState.value
        assertEquals(listOf(titleOf(1), titleOf(2)), loaded(state, Shelf.TrendingWeek).titles)
        assertFalse(state.isStale)
        assertEquals(GenresState.Loaded(listOf(Genre(28, "Action"))), state.genres)
        assertEquals(listOf(titleOf(3)), state.personal[PersonalRow.RecentlyOnPlex])
        // Une rangée sans copie gardée attend sa lecture.
        assertEquals(ShelfState.Loading, state.shelf(Shelf.PopularMovies))

        // La lecture est faite (elle met à jour la copie de l'appareil) sans rien changer à l'écran.
        gate.complete(Unit)
        advanceUntilIdle()
        state = viewModel.uiState.value
        assertEquals(listOf(titleOf(1), titleOf(2)), loaded(state, Shelf.TrendingWeek).titles)
        assertEquals(GenresState.Loaded(listOf(Genre(28, "Action"))), state.genres)
        assertEquals(listOf(titleOf(3)), state.personal[PersonalRow.RecentlyOnPlex])
        assertEquals(DiscoverShelves.size, catalog.shelfCalls.size)
        assertEquals(1, catalog.recentlyAddedCalls)
        // Sans copie gardée, la lecture s'affiche.
        assertEquals(listOf(titleOf(10 + Shelf.PopularMovies.ordinal.toLong())), loaded(state, Shelf.PopularMovies).titles)

        // Tirer pour rafraîchir affiche la lecture.
        viewModel.refresh()
        advanceUntilIdle()
        state = viewModel.uiState.value
        assertEquals(listOf(titleOf(10 + Shelf.TrendingWeek.ordinal.toLong())), loaded(state, Shelf.TrendingWeek).titles)
        assertEquals(GenresState.Loaded(listOf(Genre(35, "Comédie"))), state.genres)
        assertEquals(listOf(titleOf(4)), state.personal[PersonalRow.RecentlyOnPlex])
    }

    @Test
    fun whatTheDeviceKeptStaysWhenTheReadFails() = runTest(main.dispatcher) {
        catalog.keptShelves = mapOf(Shelf.TrendingWeek to pageOf(titleOf(1)))
        catalog.keptGenres = listOf(Genre(28, "Action"))
        catalog.keptRecentlyAdded = pageOf(titleOf(3))
        catalog.onShelf = { _, _ -> failing(CatalogFailure.Unknown) }
        catalog.onGenres = { failing(CatalogFailure.Unknown) }
        catalog.onRecentlyAdded = { failing(CatalogFailure.Unknown) }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(titleOf(1)), loaded(state, Shelf.TrendingWeek).titles)
        assertEquals(GenresState.Loaded(listOf(Genre(28, "Action"))), state.genres)
        assertEquals(listOf(titleOf(3)), state.personal[PersonalRow.RecentlyOnPlex])
        // Sans copie gardée, l'échec s'affiche comme avant.
        assertEquals(ShelfState.Failed(CatalogFailure.Unknown), state.shelf(Shelf.PopularMovies))
    }

    @Test
    fun theKeptChosenForYouRowIsShownAtOnceAndStaysOnScreen() = runTest(main.dispatcher) {
        catalog.keptForYou = ForYou(pageOf(titleOf(5), titleOf(5), titleOf(6)), byAssistant = true)
        val gate = CompletableDeferred<Unit>()
        catalog.onForYou = {
            gate.await()
            pageOf(titleOf(7))
        }
        catalog.forYouByAssistant = true

        val viewModel = DiscoverViewModel(catalog)
        runCurrent()

        // Titres et nom « Choisi pour toi » d'un coup, avant la réponse du serveur.
        var state = viewModel.uiState.value
        assertEquals(listOf(titleOf(5), titleOf(6)), state.personal[PersonalRow.ForYou])
        assertTrue(state.chosenByAssistant)

        gate.complete(Unit)
        advanceUntilIdle()
        state = viewModel.uiState.value
        assertEquals(1, catalog.forYouCalls)
        assertEquals(listOf(titleOf(5), titleOf(6)), state.personal[PersonalRow.ForYou])
        assertFalse(state.forYouPending)

        // Tirer pour rafraîchir affiche la lecture.
        catalog.forYouByAssistant = false
        viewModel.refresh()
        advanceUntilIdle()
        state = viewModel.uiState.value
        assertEquals(listOf(titleOf(7)), state.personal[PersonalRow.ForYou])
        assertFalse(state.chosenByAssistant)
    }

    @Test
    fun theKeptForYouRowStaysWhenTheReadFails() = runTest(main.dispatcher) {
        catalog.keptForYou = ForYou(pageOf(titleOf(5)), byAssistant = true)
        catalog.onForYou = { failing(CatalogFailure.Unknown) }

        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(titleOf(5)), state.personal[PersonalRow.ForYou])
        assertTrue(state.chosenByAssistant)
        assertFalse(state.forYouPending)
    }

    @Test
    fun aRefreshNeverPutsBackWhatTheDeviceKept() = runTest(main.dispatcher) {
        catalog.onShelf = { _, _ -> pageOf(titleOf(1)) }
        val viewModel = DiscoverViewModel(catalog)
        advanceUntilIdle()

        catalog.keptShelves = mapOf(Shelf.TrendingWeek to pageOf(titleOf(9)))
        val gate = CompletableDeferred<Unit>()
        catalog.onShelf = { _, _ ->
            gate.await()
            pageOf(titleOf(2))
        }
        viewModel.refresh()
        runCurrent()
        assertEquals(listOf(titleOf(1)), loaded(viewModel.uiState.value, Shelf.TrendingWeek).titles)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(titleOf(2)), loaded(viewModel.uiState.value, Shelf.TrendingWeek).titles)
    }
}
