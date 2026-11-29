package app.heywatchlist.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.heywatchlist.core.CatalogGateway
import app.heywatchlist.core.CatalogResult
import app.heywatchlist.core.Title
import app.heywatchlist.core.attempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Fiche d'un film ou d'une série, et épisodes des saisons que l'on ouvre. */
class DetailViewModel(private val catalog: CatalogGateway, private val title: Title) : ViewModel() {
    private val _uiState = MutableStateFlow<DetailUiState>(DetailUiState.Loading(title))
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val seasonJobs = mutableMapOf<Int, Job>()

    init {
        load()
    }

    fun retry() {
        if (_uiState.value is DetailUiState.Failed) {
            _uiState.value = DetailUiState.Loading(title)
            load()
        }
    }

    /** Ouvre les épisodes d'une saison (en les lisant si besoin), ou les referme si elle est déjà ouverte. */
    fun toggleSeason(number: Int) {
        val current = _uiState.value as? DetailUiState.Loaded ?: return
        if (current.expandedSeason == number) {
            _uiState.value = current.copy(expandedSeason = null)
            return
        }
        _uiState.value = current.copy(expandedSeason = number)
        if (current.seasons[number] !is SeasonState.Loaded) loadSeason(number)
    }

    fun retrySeason(number: Int) {
        val current = _uiState.value as? DetailUiState.Loaded ?: return
        if (current.seasons[number] is SeasonState.Failed) loadSeason(number)
    }

    /**
     * Lit la fiche et, pour un titre sur Plex, son lien en même temps : la fiche
     * se publie en une fois, au lieu de se remettre en page à l'arrivée du lien.
     * Un lien plus lent qu'un court délai arrive ensuite, sans retenir la fiche.
     */
    private fun load() {
        viewModelScope.launch {
            val early = if (title.onPlex) async { catalog.plexLink(title.kind, title.id) } else null
            val result = attempt { catalog.detail(title.kind, title.id) }
            val detail = when (result) {
                is CatalogResult.Success -> result.value
                is CatalogResult.Failure -> {
                    early?.cancel()
                    _uiState.value = DetailUiState.Failed(title, result.failure)
                    return@launch
                }
            }
            if (!detail.summary.onPlex) {
                early?.cancel()
                _uiState.value = DetailUiState.Loaded(detail, opened = title)
                return@launch
            }
            val link = early ?: async { catalog.plexLink(title.kind, title.id) }
            val inTime = withTimeoutOrNull(PLEX_LINK_WAIT_MILLIS) { link.await() }
            _uiState.value = DetailUiState.Loaded(detail, plexLink = inTime, opened = title)
            if (inTime == null) {
                val late = link.await() ?: return@launch
                _uiState.update { current ->
                    if (current is DetailUiState.Loaded) current.copy(plexLink = late) else current
                }
            }
        }
    }

    private fun loadSeason(number: Int) {
        seasonJobs[number]?.cancel()
        setSeason(number, SeasonState.Loading)
        seasonJobs[number] = viewModelScope.launch {
            val next = when (val result = attempt { catalog.season(title.id, number) }) {
                is CatalogResult.Success -> SeasonState.Loaded(result.value)
                is CatalogResult.Failure -> SeasonState.Failed(result.failure)
            }
            setSeason(number, next)
        }
    }

    private fun setSeason(number: Int, state: SeasonState) {
        _uiState.update { current ->
            if (current is DetailUiState.Loaded) current.copy(seasons = current.seasons + (number to state)) else current
        }
    }

    companion object {
        /** Attente du lien Plex après la fiche, avant de la montrer sans lui. */
        private const val PLEX_LINK_WAIT_MILLIS = 1_500L

        fun factory(catalog: CatalogGateway, title: Title): ViewModelProvider.Factory = viewModelFactory {
            initializer { DetailViewModel(catalog, title) }
        }
    }
}
