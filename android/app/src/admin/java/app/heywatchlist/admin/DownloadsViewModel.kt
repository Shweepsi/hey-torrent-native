package app.heywatchlist.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uniffi.heywatchlist_core.Download
import uniffi.heywatchlist_core.DownloadState

data class DownloadsUiState(
    val downloads: List<Download> = emptyList(),
    /** Première lecture, ou relecture demandée à la main. */
    val loading: Boolean = true,
    val failure: AdminFailure? = null,
    /** Téléchargements dont une action est en cours. */
    val busy: Set<String> = emptySet(),
    /** Téléchargement dont la suppression attend confirmation. */
    val deleting: Download? = null,
    val actionFailure: AdminFailure? = null,
    /** Recherche sur le titre ou le nom du fichier. */
    val query: String = "",
    val kind: DownloadKind = DownloadKind.All,
    /** Groupes de terminés dépliés en entier. */
    val expanded: Set<DownloadPeriod> = emptySet(),
    /** Ligne glissée qui montre « Supprimer » (une seule à la fois). */
    val revealed: String? = null,
    /** Message après une suppression réussie. */
    val notice: DeleteNotice? = null,
    /** Téléchargement dont on choisit la nouvelle catégorie. */
    val moving: Download? = null,
    /** Catégories de qBittorrent pour le déplacement ; `null` tant qu'elles ne sont pas lues. */
    val categories: List<String>? = null,
    val categoriesFailure: AdminFailure? = null,
) {
    private val shown: List<Download> get() = downloads.filter { it.matches(query, kind) }

    /** À surveiller : tout ce qui n'est pas terminé, les erreurs d'abord, puis le plus récent. */
    val inProgress: List<Download> get() = shown
        .filter { it.state != DownloadState.COMPLETED }
        .sortedWith(compareBy<Download> { it.state.rank() }.thenByDescending { it.addedAt })

    /** Terminés, le plus récent d'abord. */
    val completed: List<Download> get() = shown
        .filter { it.state == DownloadState.COMPLETED }
        .sortedByDescending { it.finishedAt }
}

/** Ce qui vient d'être supprimé : titre, et place libérée si les fichiers ont été effacés. */
data class DeleteNotice(val title: String, val freedBytes: Long?)

/** Ordre dans « En cours » : ce qui demande une action d'abord. */
private fun DownloadState.rank(): Int = when (this) {
    DownloadState.ERROR, DownloadState.UNKNOWN -> 0
    DownloadState.STALLED -> 1
    DownloadState.DOWNLOADING, DownloadState.CHECKING -> 2
    DownloadState.QUEUED -> 3
    DownloadState.PAUSED -> 4
    DownloadState.COMPLETED -> 5
}

/** Suivi des téléchargements de qBittorrent (catégories de l'app et envois de l'app). */
class DownloadsViewModel(private val gateway: AdminGateway) : ViewModel() {
    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    private var job: Job? = null

    init {
        refresh()
    }

    /** Relit la liste ; [quiet] : sans indicateur (relecture périodique). */
    fun refresh(quiet: Boolean = false) {
        if (quiet && job?.isActive == true) return
        job?.cancel()
        if (!quiet) _uiState.update { it.copy(loading = true, failure = null) }
        job = viewModelScope.launch {
            attemptAdmin { gateway.downloads() }
                .onSuccess { list -> _uiState.update { it.copy(downloads = list, loading = false, failure = null) } }
                .onFailure { error -> _uiState.update { it.copy(loading = false, failure = error.adminFailure) } }
        }
    }

    fun pause(download: Download) = act(download.hash) { gateway.pauseDownload(download.hash) }

    fun resume(download: Download) = act(download.hash) { gateway.resumeDownload(download.hash) }

    fun setQuery(query: String) {
        _uiState.update { it.copy(query = query, revealed = null) }
    }

    fun setKind(kind: DownloadKind) {
        _uiState.update { it.copy(kind = kind, revealed = null) }
    }

    fun expand(period: DownloadPeriod) {
        _uiState.update { it.copy(expanded = it.expanded + period) }
    }

    /** Montre « Supprimer » sous une ligne glissée ([hash]), ou referme ([hash] nul). */
    fun reveal(hash: String?) {
        _uiState.update { it.copy(revealed = hash) }
    }

    fun dismissNotice() {
        _uiState.update { it.copy(notice = null) }
    }

    fun askDelete(download: Download) {
        _uiState.update { it.copy(deleting = download, revealed = null) }
    }

    fun cancelDelete() {
        _uiState.update { it.copy(deleting = null) }
    }

    fun delete(deleteFiles: Boolean) {
        val download = _uiState.value.deleting ?: return
        _uiState.update { it.copy(deleting = null) }
        val notice = DeleteNotice(download.title, download.sizeBytes.toLong().takeIf { deleteFiles })
        act(download.hash, onSuccess = { it.copy(notice = notice, downloads = it.downloads.filter { d -> d.hash != download.hash }) }) {
            gateway.deleteDownload(download.hash, deleteFiles)
        }
    }

    /** Ouvre le choix de catégorie ; la liste est relue à chaque ouverture. */
    fun askMove(download: Download) {
        _uiState.update { it.copy(moving = download, revealed = null, categories = null, categoriesFailure = null) }
        viewModelScope.launch {
            attemptAdmin { gateway.qbitCategories() }
                .onSuccess { list -> _uiState.update { it.copy(categories = list) } }
                .onFailure { error -> _uiState.update { it.copy(categoriesFailure = error.adminFailure) } }
        }
    }

    fun cancelMove() {
        _uiState.update { it.copy(moving = null) }
    }

    fun move(category: String) {
        val download = _uiState.value.moving ?: return
        _uiState.update { it.copy(moving = null) }
        if (category == download.category) return
        act(download.hash, onSuccess = { state ->
            state.copy(downloads = state.downloads.map { if (it.hash == download.hash) it.copy(category = category) else it })
        }) {
            gateway.setDownloadCategory(download.hash, category)
        }
    }

    fun dismissFailure() {
        _uiState.update { it.copy(actionFailure = null) }
    }

    /** Lance une action sur un téléchargement ; [onSuccess] ajuste l'état si elle réussit. */
    private fun act(
        hash: String,
        onSuccess: (DownloadsUiState) -> DownloadsUiState = { it },
        block: suspend () -> Unit,
    ) {
        if (hash in _uiState.value.busy) return
        _uiState.update { it.copy(busy = it.busy + hash, actionFailure = null) }
        viewModelScope.launch {
            val failure = attemptAdmin { block() }.exceptionOrNull()?.adminFailure
            _uiState.update {
                val done = it.copy(busy = it.busy - hash, actionFailure = failure)
                if (failure == null) onSuccess(done) else done
            }
            refresh(quiet = true)
        }
    }

    companion object {
        /** Intervalle de relecture tant que l'écran est visible. */
        const val POLL_MILLIS = 5_000L

        fun factory(gateway: AdminGateway): ViewModelProvider.Factory = viewModelFactory {
            initializer { DownloadsViewModel(gateway) }
        }
    }
}
