package app.heywatchlist.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uniffi.heywatchlist_core.AllowedEmail
import uniffi.heywatchlist_core.Member
import uniffi.heywatchlist_core.PlexAccount

data class AccessUiState(
    val members: List<Member> = emptyList(),
    /** Recherche par prénom ou adresse ; vide : tous les comptes. */
    val query: String = "",
    val emails: List<AllowedEmail> = emptyList(),
    val loading: Boolean = true,
    val failure: AdminFailure? = null,
    /** Comptes et adresses dont une action est en cours. */
    val busy: Set<String> = emptySet(),
    val adding: Boolean = false,
    /** Après l'ajout d'une adresse : comptes libres associés du même coup. */
    val approvedByEmail: Int? = null,
    val actionFailure: AdminFailure? = null,
    /** Comptes du serveur Plex, lus à l'ouverture du choix ; `null` : pas encore lus. */
    val plexAccounts: List<PlexAccount>? = null,
    val plexFailure: AdminFailure? = null,
)

/**
 * Accès des comptes : comptes associés (mode Plex), à relier à leur compte
 * Plex ; comptes libres, à associer ; blocage d'un compte (abus) ; adresses
 * associées d'avance (proches).
 */
class AccessViewModel(private val gateway: AdminGateway) : ViewModel() {
    private val _uiState = MutableStateFlow(AccessUiState())
    val uiState: StateFlow<AccessUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    private var loadJob: Job? = null

    fun refresh() = load(debounce = false)

    /** Recherche : relue après une courte pause dans la frappe, pas à chaque lettre. */
    fun search(query: String) {
        if (query == _uiState.value.query) return
        _uiState.update { it.copy(query = query) }
        load(debounce = true)
    }

    private fun load(debounce: Boolean) {
        loadJob?.cancel()
        _uiState.update { it.copy(loading = true, failure = null) }
        loadJob = viewModelScope.launch {
            if (debounce) delay(SEARCH_PAUSE_MILLIS)
            val query = _uiState.value.query.trim()
            attemptAdmin { gateway.members(query) to gateway.allowedEmails() }
                .onSuccess { (members, emails) ->
                    _uiState.update { it.copy(members = members, emails = emails, loading = false) }
                }
                .onFailure { error -> _uiState.update { it.copy(loading = false, failure = error.adminFailure) } }
        }
    }

    /** Débloque ([granted]) ou bloque ce compte. */
    fun decide(member: Member, granted: Boolean) = act(member.id) { gateway.decide(member.id, granted) }

    /** Associe ([on]) ce compte à Plex : sa watchlist devient des demandes ; ou le dissocie. */
    fun setPlexMode(member: Member, on: Boolean) = act(member.id) { gateway.setPlexMode(member.id, on) }

    /** Lit les comptes du serveur Plex, pour le choix du compte d'un invité. */
    fun loadPlexAccounts() {
        _uiState.update { it.copy(plexAccounts = null, plexFailure = null) }
        viewModelScope.launch {
            attemptAdmin { gateway.plexAccounts() }
                .onSuccess { accounts -> _uiState.update { it.copy(plexAccounts = accounts) } }
                .onFailure { error -> _uiState.update { it.copy(plexFailure = error.adminFailure) } }
        }
    }

    /** Relie ce compte à un compte Plex ; `null` : retire le lien. */
    fun setPlexAccount(member: Member, account: PlexAccount?) = act(member.id) { gateway.setPlexAccount(member.id, account) }

    fun removeEmail(email: AllowedEmail) = act(email.email) { gateway.removeAllowedEmail(email.email) }

    fun addEmail(email: String) {
        val trimmed = email.trim()
        if (trimmed.isEmpty() || _uiState.value.adding) return
        _uiState.update { it.copy(adding = true, actionFailure = null, approvedByEmail = null) }
        viewModelScope.launch {
            attemptAdmin { gateway.allowEmail(trimmed) }
                .onSuccess { approved -> _uiState.update { it.copy(adding = false, approvedByEmail = approved) } }
                .onFailure { error -> _uiState.update { it.copy(adding = false, actionFailure = error.adminFailure) } }
            refresh()
        }
    }

    private fun act(key: String, action: suspend () -> Unit) {
        if (key in _uiState.value.busy) return
        _uiState.update { it.copy(busy = it.busy + key, actionFailure = null) }
        viewModelScope.launch {
            val failure = attemptAdmin { action() }.exceptionOrNull()?.adminFailure
            _uiState.update { it.copy(busy = it.busy - key, actionFailure = failure) }
            refresh()
        }
    }

    companion object {
        private const val SEARCH_PAUSE_MILLIS = 300L

        fun factory(gateway: AdminGateway): ViewModelProvider.Factory = viewModelFactory {
            initializer { AccessViewModel(gateway) }
        }
    }
}
