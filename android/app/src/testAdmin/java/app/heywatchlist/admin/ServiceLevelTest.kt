package app.heywatchlist.admin

import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.heywatchlist_core.MonitoredService
import uniffi.heywatchlist_core.ServiceHealth
import uniffi.heywatchlist_core.ServiceState
import uniffi.heywatchlist_core.SourceFailure

class ServiceLevelTest {
    private val passed = ConnectionTest.Passed()
    private val refused = ConnectionTest.SourceFailed(SourceFailure.AUTH_FAILED)

    private fun health(state: ServiceState) = ServiceHealth(MonitoredService.PLEX, state, since = null, checkedAt = null)

    @Test
    fun `le test qui vient d'être fait passe avant la surveillance du serveur`() {
        assertEquals(ServiceLevel.Ok, serviceLevel(true, passed, health(ServiceState.DOWN)))
        assertEquals(ServiceLevel.Down, serviceLevel(true, ConnectionTest.Failed(AdminFailure.PlexAuthFailed), health(ServiceState.OK)))
        assertEquals(ServiceLevel.Checking, serviceLevel(true, ConnectionTest.Running, health(ServiceState.OK)))
        assertEquals(ServiceLevel.Down, serviceLevel(true, null, health(ServiceState.DOWN)))
        assertEquals(ServiceLevel.Unknown, serviceLevel(true, null, null))
    }

    @Test
    fun `un service pas réglé n'a pas d'état`() {
        assertEquals(ServiceLevel.Off, serviceLevel(false, null, health(ServiceState.DOWN)))
        assertEquals(ServiceLevel.Off, sourcesLevel(emptyList(), health(ServiceState.OK)))
    }

    @Test
    fun `pour les sources, le pire du téléphone et du serveur l'emporte`() {
        assertEquals(ServiceLevel.Ok, sourcesLevel(listOf(passed, passed), health(ServiceState.OK)))
        assertEquals(ServiceLevel.Partial, sourcesLevel(listOf(passed, refused), health(ServiceState.OK)))
        assertEquals(ServiceLevel.Partial, sourcesLevel(listOf(passed), health(ServiceState.WARNING)))
        assertEquals(ServiceLevel.Down, sourcesLevel(listOf(passed), health(ServiceState.DOWN)))
        assertEquals(ServiceLevel.Down, sourcesLevel(listOf(refused, refused), health(ServiceState.OK)))
        assertEquals(ServiceLevel.Unknown, sourcesLevel(listOf(null), null))
    }
}
