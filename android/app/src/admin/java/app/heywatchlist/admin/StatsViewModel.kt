package app.heywatchlist.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uniffi.heywatchlist_core.AdminStats
import uniffi.heywatchlist_core.PeriodStats
import uniffi.heywatchlist_core.ServiceHealth

/** Période des chiffres de demandes. */
enum class StatsPeriod { Last30Days, AllTime }

data class StatsUiState(
    val stats: AdminStats? = null,
    val loading: Boolean = true,
    val failure: AdminFailure? = null,
    val period: StatsPeriod = StatsPeriod.Last30Days,
    /** qBittorrent, testé à part ; `null` pendant le test. */
    val qbit: ServiceHealth? = null,
) {
    /** Demandes de la période choisie. */
    val periodStats: PeriodStats?
        get() = stats?.let { if (period == StatsPeriod.Last30Days) it.last30Days else it.allTime }
}

/**
 * Statistiques : relues à chaque ouverture de l'onglet ([StatsScreen]) et en
 * tirant la liste, pour un état des services à jour.
 */
class StatsViewModel(private val gateway: AdminGateway) : ViewModel() {
    private val _uiState = MutableStateFlow(StatsUiState())
    val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

    fun refresh() {
        _uiState.update { it.copy(loading = true, failure = null, qbit = null) }
        viewModelScope.launch {
            attemptAdmin { gateway.stats() }
                .onSuccess { stats -> _uiState.update { it.copy(stats = stats, loading = false) } }
                .onFailure { error -> _uiState.update { it.copy(loading = false, failure = error.adminFailure) } }
        }
        // En parallèle : un qBittorrent injoignable ne retarde pas le reste de l'écran.
        viewModelScope.launch {
            attemptAdmin { gateway.qbitHealth() }.onSuccess { health -> _uiState.update { it.copy(qbit = health) } }
        }
    }

    fun selectPeriod(period: StatsPeriod) = _uiState.update { it.copy(period = period) }

    companion object {
        fun factory(gateway: AdminGateway): ViewModelProvider.Factory = viewModelFactory {
            initializer { StatsViewModel(gateway) }
        }
    }
}
