package app.heywatchlist.admin

import app.heywatchlist.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import uniffi.heywatchlist_core.AccessStatus
import uniffi.heywatchlist_core.DownloadState
import uniffi.heywatchlist_core.MediaType
import uniffi.heywatchlist_core.Member
import uniffi.heywatchlist_core.PlexAccount
import uniffi.heywatchlist_core.RequestFilter
import uniffi.heywatchlist_core.RequestProblem
import uniffi.heywatchlist_core.RequestStatus

@OptIn(ExperimentalCoroutinesApi::class)
class AdminListsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `une demande refusée sort de l'accueil`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { requestsResult = Result.success(listOf(request("r1"), request("r2"))) }
        val model = RequestsViewModel(gateway)
        advanceUntilIdle()
        assertEquals(listOf("requests:${RequestFilter.Open}"), gateway.calls)

        model.replace(request("r1", RequestStatus.REFUSED))
        assertEquals(listOf("r2"), model.uiState.value.requests.map { it.id })
    }

    @Test
    fun `l'accueil met les problèmes puis les versions à valider en tête, le reste après`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply {
            requestsResult = Result.success(
                listOf(
                    request("trouvée", candidateTitle = "Titre.1080p"),
                    request("partie", RequestStatus.IN_PROGRESS),
                    request("bloquée", RequestStatus.IN_PROGRESS).copy(problem = RequestProblem.STUCK),
                ),
            )
            statsResult = Result.success(sampleStats())
        }
        val model = RequestsViewModel(gateway)
        advanceUntilIdle()
        val state = model.uiState.value
        assertEquals(listOf("bloquée", "trouvée"), state.toDo.map { it.id })
        assertEquals(listOf("partie"), state.soon.map { it.id })
        // 5 demandes attendent, dont celle déjà dans « À faire ».
        assertEquals(4, state.waiting)
    }

    @Test
    fun `sans statistiques, l'accueil s'affiche sans le nombre en attente`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { requestsResult = Result.success(listOf(request("r1"))) }
        val model = RequestsViewModel(gateway)
        advanceUntilIdle()
        assertNull(model.uiState.value.failure)
        assertNull(model.uiState.value.waiting)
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
    fun `changer de catégorie lit la liste de qBittorrent puis déplace`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { downloadsResult = Result.success(listOf(download())) }
        val model = DownloadsViewModel(gateway)
        advanceUntilIdle()
        model.reveal("h1")
        model.askMove(model.uiState.value.downloads.first())
        advanceUntilIdle()
        assertNull(model.uiState.value.revealed)
        assertEquals(listOf("Animation", "films", "series"), model.uiState.value.categories)

        // La catégorie actuelle ne déclenche rien.
        model.move("films")
        advanceUntilIdle()
        assertNull(model.uiState.value.moving)
        model.askMove(model.uiState.value.downloads.first())
        advanceUntilIdle()
        model.move("Animation")
        advanceUntilIdle()

        assertEquals(listOf("downloads", "categories", "categories", "category:h1:Animation", "downloads"), gateway.calls)
        assertNull(model.uiState.value.moving)
        assertEquals(emptySet<String>(), model.uiState.value.busy)
    }

    @Test
    fun `catégories illisibles, l'échec est montré dans le choix`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply {
            downloadsResult = Result.success(listOf(download()))
            categoriesResult = failure(AdminFailure.QbitUnreachable)
        }
        val model = DownloadsViewModel(gateway)
        advanceUntilIdle()
        model.askMove(model.uiState.value.downloads.first())
        advanceUntilIdle()

        assertEquals(AdminFailure.QbitUnreachable, model.uiState.value.categoriesFailure)
        assertNull(model.uiState.value.categories)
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
                download("fini-ancien", DownloadState.COMPLETED).copy(completedAt = 1L),
                download("pause", DownloadState.PAUSED),
                download("fini-recent", DownloadState.COMPLETED).copy(completedAt = 2L),
                download("actif", DownloadState.DOWNLOADING),
                download("erreur", DownloadState.ERROR),
            ),
        )
        // Ce qui demande une action d'abord.
        assertEquals(listOf("erreur", "actif", "pause"), state.inProgress.map { it.hash })
        assertEquals(listOf("fini-recent", "fini-ancien"), state.completed.map { it.hash })
    }

    @Test
    fun `les terminés se rangent par jour de fin`() {
        val zone = ZoneId.of("Europe/Paris")
        val today = LocalDate.of(2026, 12, 2)
        fun finished(hash: String, day: LocalDate, hour: Int = 12) =
            download(hash, DownloadState.COMPLETED).copy(completedAt = day.atTime(hour, 0).atZone(zone).toEpochSecond())
        val groups = groupCompleted(
            listOf(
                finished("ancien", today.minusDays(7)),
                finished("matin", today, hour = 0),
                finished("hier", today.minusDays(1)),
                finished("soir", today, hour = 23),
                finished("semaine", today.minusDays(6)),
            ),
            today,
            zone,
        )
        assertEquals(listOf(DownloadPeriod.Today, DownloadPeriod.ThisWeek, DownloadPeriod.Older), groups.map { it.period })
        assertEquals(listOf("soir", "matin"), groups[0].downloads.map { it.hash })
        assertEquals(listOf("hier", "semaine"), groups[1].downloads.map { it.hash })
        assertEquals(listOf("ancien"), groups[2].downloads.map { it.hash })
        assertEquals(9_000_000_000L, groups[0].totalBytes)
    }

    @Test
    fun `un groupe ancien se montre en aperçu jusqu'à ce qu'on le déplie`() {
        val many = List(GROUP_PREVIEW + 5) { download("h$it", DownloadState.COMPLETED) }
        val older = DownloadGroup(DownloadPeriod.Older, many)
        assertEquals(GROUP_PREVIEW, older.visible(expanded = false).size)
        assertEquals(many.size, older.visible(expanded = true).size)
        assertEquals(many.size, DownloadGroup(DownloadPeriod.Today, many).visible(expanded = false).size)
    }

    @Test
    fun `la recherche ignore accents et casse, le filtre sépare films et séries`() {
        val film = download("film", DownloadState.COMPLETED).copy(title = "Le Comte de Monte-Cristo")
        val serie = download("serie", DownloadState.COMPLETED)
            .copy(title = "Slow Horses", name = "Slow.Horses.S05E06.1080p", mediaType = MediaType.TV)
        val inconnu = download("inconnu", DownloadState.COMPLETED).copy(title = "Concert", mediaType = null)
        val state = DownloadsUiState(downloads = listOf(film, serie, inconnu))

        assertEquals(listOf("film"), state.copy(query = "comte").completed.map { it.hash })
        assertEquals(listOf("serie"), state.copy(query = "s05e06").completed.map { it.hash })
        assertEquals(listOf("serie"), state.copy(kind = DownloadKind.Series).completed.map { it.hash })
        assertEquals(listOf("film"), state.copy(kind = DownloadKind.Movies).completed.map { it.hash })
        assertEquals(3, state.copy(query = "  ").completed.size)
        assertEquals(listOf("film"), state.copy(query = "MONTÉ").completed.map { it.hash })
    }

    @Test
    fun `une suppression réussie retire la ligne et annonce la place libérée`() = runTest(main.dispatcher) {
        val gateway = FakeAdminGateway().apply { downloadsResult = Result.success(listOf(download(state = DownloadState.COMPLETED))) }
        val model = DownloadsViewModel(gateway)
        advanceUntilIdle()
        model.reveal("h1")
        model.askDelete(model.uiState.value.downloads.first())
        assertNull(model.uiState.value.revealed)
        gateway.downloadsResult = Result.success(emptyList())
        model.delete(deleteFiles = true)
        advanceUntilIdle()

        assertEquals(DeleteNotice("Le Voyage de Chihiro", 4_500_000_000L), model.uiState.value.notice)
        assertEquals(emptyList<String>(), model.uiState.value.downloads.map { it.hash })
        model.dismissNotice()
        assertNull(model.uiState.value.notice)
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
