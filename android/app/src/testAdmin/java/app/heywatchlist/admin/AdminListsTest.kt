package app.heywatchlist.admin

import app.heywatchlist.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import uniffi.heywatchlist_core.AccessStatus
import uniffi.heywatchlist_core.DownloadState
import uniffi.heywatchlist_core.Member
import uniffi.heywatchlist_core.PlexAccount
import uniffi.heywatchlist_core.RequestFilter
import uniffi.heywatchlist_core.RequestStatus

@OptIn(ExperimentalCoroutinesApi::class)
class AdminListsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `une demande refusée sort de la liste « à traiter »`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { requestsResult = Result.success(listOf(request("r1"), request("r2"))) }
        val model = RequestsViewModel(gateway)
        advanceUntilIdle()
        assertEquals(listOf("requests:${RequestFilter.Open}"), gateway.calls)

        model.replace(request("r1", RequestStatus.REFUSED))
        assertEquals(listOf("r2"), model.uiState.value.requests.map { it.id })
    }

    @Test
    fun `dans « toutes », une demande modifiée reste à sa place`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { requestsResult = Result.success(listOf(request("r1"), request("r2"))) }
        val model = RequestsViewModel(gateway)
        model.setFilter(RequestsFilter.All)
        advanceUntilIdle()

        model.replace(request("r1", RequestStatus.REFUSED))
        val list = model.uiState.value.requests
        assertEquals(listOf("r1", "r2"), list.map { it.id })
        assertEquals(RequestStatus.REFUSED, list.first().status)
    }

    @Test
    fun `un échec de lecture des demandes s'affiche`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { requestsResult = failure(AdminFailure.Forbidden) }
        val model = RequestsViewModel(gateway)
        advanceUntilIdle()

        assertEquals(AdminFailure.Forbidden, model.uiState.value.failure)
    }

    @Test
    fun `supprimer un téléchargement demande confirmation puis relit la liste`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { downloadsResult = Result.success(listOf(download())) }
        val model = DownloadsViewModel(gateway)
        advanceUntilIdle()
        model.askDelete(model.uiState.value.downloads.first())
        model.delete(deleteFiles = true)
        advanceUntilIdle()

        assertEquals(listOf("downloads", "delete:h1:true", "downloads"), gateway.calls)
        assertNull(model.uiState.value.deleting)
        assertEquals(emptySet<String>(), model.uiState.value.busy)
    }

    @Test
    fun `un téléchargement en pause se reprend`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { downloadsResult = Result.success(listOf(download(state = DownloadState.PAUSED))) }
        val model = DownloadsViewModel(gateway)
        advanceUntilIdle()
        val paused = model.uiState.value.downloads.first()
        assertEquals(false, paused.state.isActive())
        model.resume(paused)
        advanceUntilIdle()

        assertEquals(listOf("downloads", "resume:h1", "downloads"), gateway.calls)
    }

    @Test
    fun `le suivi range les téléchargements en cours puis terminés`() {
        val state = DownloadsUiState(
            downloads = listOf(
                download("fini-ancien", DownloadState.COMPLETED).copy(addedAt = 1L),
                download("pause", DownloadState.PAUSED),
                download("fini-recent", DownloadState.COMPLETED).copy(addedAt = 2L),
                download("actif", DownloadState.DOWNLOADING),
                download("erreur", DownloadState.ERROR),
            ),
        )
        // Ce qui demande une action d'abord.
        assertEquals(listOf("erreur", "actif", "pause"), state.inProgress.map { it.hash })
        assertEquals(listOf("fini-recent", "fini-ancien"), state.completed.map { it.hash })
    }

    @Test
    fun `débloquer puis associer un compte relit la liste`() = runTest(main.dispatcher) {
        val lina = Member(
            id = "m1",
            displayName = "Lina",
            email = "lina@example.com",
            access = AccessStatus.REFUSED,
            isAdmin = false,
            plexMode = false,
            createdAt = 1_800_000_000L,
            statusChangedAt = null,
        )
        val gateway = FakeAdminGateway().apply { membersResult = listOf(lina) }
        val model = AccessViewModel(gateway)
        advanceUntilIdle()
        assertEquals(listOf(lina), model.uiState.value.members)

        model.decide(lina, granted = true)
        advanceUntilIdle()
        assertEquals(listOf("members", "emails", "decide:m1:true", "members", "emails"), gateway.calls)
        gateway.calls.clear()
        model.setPlexMode(lina, on = true)
        advanceUntilIdle()
        assertEquals(listOf("plexMode:m1:true", "members", "emails"), gateway.calls)
        assertEquals(emptySet<String>(), model.uiState.value.busy)
    }

    @Test
    fun `relier un compte Plex lit les comptes du serveur puis relit la liste`() = runTest(main.dispatcher) {
        val lina = Member(
            id = "m1",
            displayName = "Lina",
            email = null,
            access = AccessStatus.ACTIVE,
            isAdmin = false,
            createdAt = 1_800_000_000L,
            statusChangedAt = null,
        )
        val account = PlexAccount(id = 7u, name = "lina-plex")
        val gateway = FakeAdminGateway().apply {
            membersResult = listOf(lina)
            plexAccountsResult = { listOf(account) }
        }
        val model = AccessViewModel(gateway)
        advanceUntilIdle()
        assertEquals(null, model.uiState.value.plexAccounts)

        model.loadPlexAccounts()
        advanceUntilIdle()
        assertEquals(listOf(account), model.uiState.value.plexAccounts)

        model.setPlexAccount(lina, account)
        model.setPlexAccount(lina, null)
        advanceUntilIdle()
        assertEquals(
            listOf("members", "emails", "plexAccounts", "plex:m1:7", "members", "emails"),
            gateway.calls,
        )
    }

    @Test
    fun `Plex injoignable est dit dans le choix du compte`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { plexAccountsResult = { throw AdminFailureException(AdminFailure.PlexUnreachable) } }
        val model = AccessViewModel(gateway)
        advanceUntilIdle()
        model.loadPlexAccounts()
        advanceUntilIdle()
        assertEquals(AdminFailure.PlexUnreachable, model.uiState.value.plexFailure)
    }

    @Test
    fun `une adresse acceptée d'avance dit combien de demandes elle a acceptées`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway()
        val model = AccessViewModel(gateway)
        advanceUntilIdle()

        model.addEmail("  demo@example.com ")
        advanceUntilIdle()
        assertEquals(1, model.uiState.value.approvedByEmail)
        assertEquals("allow:demo@example.com", gateway.calls[2])
    }
}
