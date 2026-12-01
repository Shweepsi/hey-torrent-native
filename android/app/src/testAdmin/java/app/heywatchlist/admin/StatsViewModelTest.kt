package app.heywatchlist.admin

import app.heywatchlist.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `les chiffres arrivent, puis la période change sans relire le serveur`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { statsResult = Result.success(sampleStats()) }
        val model = StatsViewModel(gateway)
        model.refresh()
        advanceUntilIdle()
        val state = model.uiState.value
        assertFalse(state.loading)
        assertNull(state.failure)
        assertEquals(4u, state.periodStats?.added)
        assertEquals(gateway.qbitHealth, state.qbit)
        model.selectPeriod(StatsPeriod.AllTime)
        assertEquals(42u, model.uiState.value.periodStats?.added)
    }

    @Test
    fun `un échec se montre et garde les derniers chiffres`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { statsResult = Result.success(sampleStats()) }
        val model = StatsViewModel(gateway)
        model.refresh()
        advanceUntilIdle()
        gateway.statsResult = Result.failure(AdminFailureException(AdminFailure.Network))
        model.refresh()
        advanceUntilIdle()
        assertEquals(AdminFailure.Network, model.uiState.value.failure)
        assertEquals(4u, model.uiState.value.periodStats?.added)
    }
}
