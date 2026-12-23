package app.heywatchlist.ui.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.Title
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.core.WatchlistFailure
import app.heywatchlist.core.WatchlistFailureException
import app.heywatchlist.core.WatchlistGateway
import app.heywatchlist.core.WatchlistSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * État de la watchlist, partagé par l'onglet Watchlist et les fiches.
 * [busy] : clés des titres dont un changement part ; [message] : échec à
 * montrer une fois, puis [WatchlistViewModel.consumeMessage]. [plexMode] :
 * compte associé, dont la watchlist fait des demandes (faux : compte libre).
 */
data class WatchlistUiState(
    val entries: List<WatchlistEntry> = emptyList(),
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    val offline: Boolean = false,
    val busy: Set<String> = emptySet(),
    val message: WatchlistFailure? = null,
    val plexMode: Boolean = false,
) {
    fun entryFor(kind: MediaKind, id: Long): WatchlistEntry? = entries.firstOrNull { it.kind == kind && it.id == id }
}

/** Clé d'un titre, la même que [WatchlistEntry.key]. */
fun watchlistKey(kind: MediaKind, id: Long): String = "${kind.name}-$id"

/**
 * Watchlist de l'utilisateur. Vit avec l'activité : l'onglet et les fiches
 * voient la même liste. Un ajout, un retrait ou un « Vu » s'écrit d'abord dans
 * la copie locale du cœur et s'affiche aussitôt ; l'envoi au serveur suit en
 * arrière-plan, sans rien bloquer. Le réseau n'est jamais un échec : le cœur
 * met les changements en attente et l'état passe [WatchlistUiState.offline] ;
 * un refus du serveur retire le titre et affiche un message.
 */
class WatchlistViewModel(private val gateway: WatchlistGateway) : ViewModel() {
    private val _uiState = MutableStateFlow(WatchlistUiState())
    val uiState: StateFlow<WatchlistUiState> = _uiState.asStateFlow()

    /** Envoi en cours ; un changement fait pendant ce temps en demande un autre ([syncAgain]). */
    private var syncJob: Job? = null
    private var syncAgain = false

    /** Affiche la copie locale tout de suite, puis synchronise. À l'arrivée sur les onglets. */
    fun open() {
        viewModelScope.launch {
            safely { gateway.entries() }?.let { entries -> _uiState.update { it.copy(entries = entries, loaded = true) } }
            refresh()
        }
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true) }
        synchronize()
    }

    /** [seasons] : `null` pour un film ou une série entière. */
    fun add(title: Title, seasons: List<Int>?) = change(watchlistKey(title.kind, title.id)) { gateway.add(title, seasons) }

    fun remove(kind: MediaKind, id: Long) = change(watchlistKey(kind, id)) { gateway.remove(kind, id) }

    /** Compte libre : « Vu » (le titre passe dans les « Déjà vus ») ou de nouveau à voir. */
    fun setWatched(title: Title, watched: Boolean) = change(watchlistKey(title.kind, title.id)) { gateway.setWatched(title, watched) }

    /** Les saisons de cette série qui sont sur Plex sont vues ; la suite reste demandée. */
    fun markSeasonsSeen(id: Long) = change(watchlistKey(MediaKind.Tv, id)) { gateway.markSeasonsSeen(id) }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    /** Mode du compte connecté, lu dans son profil : il change les textes de la watchlist. */
    fun setPlexMode(on: Boolean) = _uiState.update { it.copy(plexMode = on) }

    /**
     * Écrit le changement dans la copie locale du cœur, sans réseau : la liste
     * à l'écran change tout de suite. L'envoi au serveur part ensuite, en
     * arrière-plan. [busy] ne couvre que l'écriture locale, qui prend un instant.
     */
    private fun change(key: String, operation: suspend () -> WatchlistSnapshot) {
        if (key in _uiState.value.busy) return
        _uiState.update { it.copy(busy = it.busy + key) }
        viewModelScope.launch {
            val snapshot = safely(operation)
            _uiState.update { it.applied(snapshot).copy(busy = it.busy - key) }
            if (snapshot != null) synchronize()
        }
    }

    /**
     * Envoie les changements en attente et relit la liste du serveur, un envoi
     * à la fois. Un changement fait pendant un envoi en déclenche un autre ; le
     * résultat du premier, plus ancien que ce que l'écran montre, ne le recouvre
     * pas. Un changement refusé par le serveur a disparu de la liste : message.
     */
    private fun synchronize() {
        if (syncJob?.isActive == true) {
            syncAgain = true
            return
        }
        syncJob = viewModelScope.launch {
            do {
                syncAgain = false
                val snapshot = safely { gateway.refresh() }
                if (!syncAgain) _uiState.update { it.applied(snapshot) }
                if (snapshot?.rejected == true) _uiState.update { it.copy(message = WatchlistFailure.Rejected) }
            } while (syncAgain)
            _uiState.update { it.copy(refreshing = false) }
        }
    }

    private fun WatchlistUiState.applied(snapshot: WatchlistSnapshot?): WatchlistUiState =
        if (snapshot == null) this else copy(entries = snapshot.entries, loaded = true, offline = snapshot.offline)

    /** Exécute [operation] ; un échec est rangé dans [WatchlistUiState.message] et rend `null`. */
    private suspend fun <T> safely(operation: suspend () -> T): T? = try {
        operation()
    } catch (error: CancellationException) {
        throw error
    } catch (error: WatchlistFailureException) {
        _uiState.update { it.copy(message = error.failure, loaded = true) }
        null
    } catch (error: Exception) {
        _uiState.update { it.copy(message = WatchlistFailure.Unknown, loaded = true) }
        null
    }

    companion object {
        fun factory(gateway: WatchlistGateway): ViewModelProvider.Factory = viewModelFactory {
            initializer { WatchlistViewModel(gateway) }
        }
    }
}
