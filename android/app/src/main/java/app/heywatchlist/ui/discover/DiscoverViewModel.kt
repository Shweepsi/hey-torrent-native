package app.heywatchlist.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.heywatchlist.core.CatalogGateway
import app.heywatchlist.core.CatalogResult
import app.heywatchlist.core.ForYou
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.Shelf
import app.heywatchlist.core.Title
import app.heywatchlist.core.attempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * Écran Découvrir : une page de chaque liste du catalogue et les genres de
 * films. Chaque rangée charge à part : l'échec de l'une n'empêche pas les
 * autres. Les rangées personnelles (« Pour toi », « Arrivé récemment sur
 * Plex ») sont un plus : vides ou en échec, elles ne s'affichent pas. Il vit autant que l'activité, donc les données survivent au
 * changement d'onglet et à la rotation.
 *
 * À l'ouverture, ce que l'appareil a gardé de la dernière fois s'affiche tout
 * de suite ; la lecture du serveur le remplace ensuite, sans squelette.
 */
class DiscoverViewModel(private val catalog: CatalogGateway) : ViewModel() {
    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private val shelfJobs = mutableMapOf<Shelf, Job>()
    private val personalJobs = mutableMapOf<PersonalRow, Job>()
    private var genresJob: Job? = null

    init {
        PersonalRow.entries.forEach { loadPersonal(it) }
        DiscoverShelves.forEach { loadShelf(it) }
        loadGenres()
    }

    /** Relance une rangée en échec. */
    fun retry(shelf: Shelf) {
        if (_uiState.value.shelf(shelf) is ShelfState.Failed) loadShelf(shelf)
    }

    fun retryGenres() {
        if (_uiState.value.genres is GenresState.Failed) loadGenres()
    }

    /** Relance tout ce qui avait échoué (retour sur l'écran après une reconnexion, par exemple). */
    fun reloadFailed() {
        DiscoverShelves.forEach { retry(it) }
        retryGenres()
    }

    /**
     * « Tirer pour rafraîchir » : tout est relu, et ce qui est affiché reste en
     * place pendant la lecture (et si elle échoue).
     */
    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true) }
        val jobs = PersonalRow.entries.map { loadPersonal(it) } + DiscoverShelves.map { loadShelf(it) } + loadGenres()
        viewModelScope.launch {
            jobs.joinAll()
            _uiState.update { it.copy(refreshing = false) }
        }
    }

    private fun loadPersonal(row: PersonalRow): Job {
        personalJobs[row]?.cancel()
        val job = viewModelScope.launch {
            if (row !in _uiState.value.personal) {
                when (row) {
                    PersonalRow.RecentlyOnPlex -> catalog.cachedRecentlyAdded()?.let { kept -> setPersonal(row, kept.items) }
                    // Titres et nom de la rangée d'un coup, à la place réservée : rien ne saute.
                    PersonalRow.ForYou -> catalog.cachedForYou()?.let { kept ->
                        _uiState.update { state ->
                            state.copy(
                                personal = state.personal + (row to kept.titles.items.distinctBy { title -> title.key }),
                                chosenByAssistant = kept.byAssistant,
                            )
                        }
                    }
                }
            }
            val read = attempt {
                when (row) {
                    PersonalRow.ForYou -> catalog.forYou()
                    PersonalRow.RecentlyOnPlex -> ForYou(catalog.recentlyAdded(), byAssistant = false)
                }
            }
            // Un échec garde ce qui est affiché ; une rangée jamais lue reste absente.
            // Titres, nom de la rangée et fin de l'attente changent d'un coup : rien ne clignote.
            _uiState.update { state ->
                val value = (read as? CatalogResult.Success)?.value
                val personal = value?.let { state.personal + (row to it.titles.items.distinctBy { title -> title.key }) } ?: state.personal
                if (row == PersonalRow.ForYou) {
                    state.copy(personal = personal, chosenByAssistant = value?.byAssistant ?: state.chosenByAssistant, forYouPending = false)
                } else {
                    state.copy(personal = personal)
                }
            }
        }
        personalJobs[row] = job
        return job
    }

    private fun setPersonal(row: PersonalRow, titles: List<Title>) {
        _uiState.update { it.copy(personal = it.personal + (row to titles.distinctBy { title -> title.key })) }
    }

    private fun loadShelf(shelf: Shelf): Job {
        shelfJobs[shelf]?.cancel()
        if (_uiState.value.shelf(shelf) !is ShelfState.Loaded) setShelf(shelf, ShelfState.Loading)
        val job = viewModelScope.launch {
            if (_uiState.value.shelf(shelf) !is ShelfState.Loaded) {
                catalog.cachedShelf(shelf)?.let { kept ->
                    setShelf(shelf, ShelfState.Loaded(kept.items.distinctBy { it.key }, stale = false))
                }
            }
            val next = when (val result = attempt { catalog.shelf(shelf, FIRST_PAGE) }) {
                is CatalogResult.Success ->
                    ShelfState.Loaded(result.value.items.distinctBy { it.key }, result.value.stale)

                // Un échec ne remplace pas ce qui est déjà affiché.
                is CatalogResult.Failure ->
                    _uiState.value.shelf(shelf).takeIf { it is ShelfState.Loaded } ?: ShelfState.Failed(result.failure)
            }
            setShelf(shelf, next)
        }
        shelfJobs[shelf] = job
        return job
    }

    private fun setShelf(shelf: Shelf, state: ShelfState) {
        _uiState.update { it.copy(shelves = it.shelves + (shelf to state)) }
    }

    private fun loadGenres(): Job {
        genresJob?.cancel()
        if (_uiState.value.genres !is GenresState.Loaded) _uiState.update { it.copy(genres = GenresState.Loading) }
        val job = viewModelScope.launch {
            if (_uiState.value.genres !is GenresState.Loaded) {
                catalog.cachedGenres(MediaKind.Movie)?.let { kept ->
                    _uiState.update { it.copy(genres = GenresState.Loaded(kept.distinctBy { genre -> genre.id })) }
                }
            }
            val next = when (val result = attempt { catalog.genres(MediaKind.Movie) }) {
                is CatalogResult.Success -> GenresState.Loaded(result.value.distinctBy { it.id })
                is CatalogResult.Failure ->
                    _uiState.value.genres.takeIf { it is GenresState.Loaded } ?: GenresState.Failed(result.failure)
            }
            _uiState.update { it.copy(genres = next) }
        }
        genresJob = job
        return job
    }

    companion object {
        private const val FIRST_PAGE = 1

        fun factory(catalog: CatalogGateway): ViewModelProvider.Factory = viewModelFactory {
            initializer { DiscoverViewModel(catalog) }
        }
    }
}
