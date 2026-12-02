package app.heywatchlist.ui.account

import app.heywatchlist.R
import app.heywatchlist.core.Access
import app.heywatchlist.core.AccountFailure
import app.heywatchlist.core.AccountFailureException
import app.heywatchlist.core.AccountGateway
import app.heywatchlist.core.IdentityCredential
import app.heywatchlist.core.Profile
import app.heywatchlist.core.ServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** États du compte, sans bibliothèque native (cœur simulé). */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val camille = Profile(firstName = "Camille", isAdmin = false)
    private val credential = IdentityCredential(idToken = "jeton", nonce = "nonce", givenName = "Camille")
    private val google: GoogleCredentialRequester = { _, _ -> credential }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class FakeGateway(
        var stored: Profile? = null,
        var refreshed: () -> Profile = { throw AccountFailureException(AccountFailure.Network) },
        var signInAnswer: () -> Profile = { Profile(firstName = "Camille", isAdmin = false, access = Access.Refused) },
        var deleteAnswer: () -> Unit = {},
        var demoAnswer: (String) -> Profile = { Profile(firstName = "Démo", isAdmin = false) },
        var clientId: String? = "web.apps.googleusercontent.com",
        var posters: () -> List<String> = { emptyList() },
        var consentAnswer: (Boolean) -> Profile = { granted ->
            Profile(firstName = "Camille", isAdmin = false, plexLinked = true, aiConsent = granted)
        },
        var service: () -> ServiceInfo = { ServiceInfo() },
    ) : AccountGateway {
        val consents = mutableListOf<Boolean>()
        var signedOut = false
        var posterCalls = 0

        override suspend fun coreVersion() = "0.2.0"
        override suspend fun currentUser() = stored
        override suspend fun refreshProfile() = refreshed()
        override suspend fun googleWebClientId() = clientId
        override suspend fun welcomePosters(): List<String> {
            posterCalls++
            return posters()
        }
        override suspend fun serviceInfo() = service()
        override suspend fun newNonce() = "nonce"
        override suspend fun signIn(credential: IdentityCredential): Profile = signInAnswer()
        override suspend fun signInWithDemoCode(code: String): Profile = demoAnswer(code)
        override suspend fun signOut() {
            signedOut = true
        }
        override suspend fun deleteAccount() = deleteAnswer()
        override suspend fun setAiConsent(granted: Boolean): Profile {
            consents += granted
            return consentAnswer(granted)
        }
    }

    @Test
    fun startsSignedOutWithoutAStoredSession() = runTest(dispatcher) {
        val viewModel = AccountViewModel(FakeGateway())
        assertEquals(AccountUiState.Starting, viewModel.uiState.value)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedOut(), viewModel.uiState.value)
    }

    @Test
    fun welcomePostersAreReadOnceAndAFailureIsRetried() = runTest(dispatcher) {
        var fail = true
        val gateway = FakeGateway(posters = {
            if (fail) throw AccountFailureException(AccountFailure.Network) else listOf("https://image.invalid/a.jpg")
        })
        val viewModel = AccountViewModel(gateway)
        viewModel.loadWelcomePosters()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), viewModel.welcomePosters.value)

        fail = false
        viewModel.loadWelcomePosters()
        advanceUntilIdle()
        viewModel.loadWelcomePosters()
        advanceUntilIdle()
        assertEquals(listOf("https://image.invalid/a.jpg"), viewModel.welcomePosters.value)
        assertEquals(2, gateway.posterCalls)
    }

    @Test
    fun resumesAStoredSessionEvenOffline() = runTest(dispatcher) {
        val viewModel = AccountViewModel(FakeGateway(stored = camille))
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(camille, "0.2.0"), viewModel.uiState.value)
    }

    @Test
    fun anExpiredSessionGoesBackToWelcome() = runTest(dispatcher) {
        val gateway = FakeGateway(stored = camille, refreshed = { throw AccountFailureException(AccountFailure.SignedOut) })
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedOut(errorRes = R.string.error_signed_out), viewModel.uiState.value)
    }

    @Test
    fun aSessionExpiredWhileReadingTheCatalogGoesBackToWelcome() = runTest(dispatcher) {
        val expired = MutableSharedFlow<Unit>()
        val viewModel = AccountViewModel(FakeGateway(stored = camille), expired)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(camille, "0.2.0"), viewModel.uiState.value)

        expired.emit(Unit)
        advanceUntilIdle()

        assertEquals(AccountUiState.SignedOut(errorRes = R.string.error_signed_out), viewModel.uiState.value)
    }

    @Test
    fun severalExpiredReadsChangeNothingMore() = runTest(dispatcher) {
        val expired = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        val viewModel = AccountViewModel(FakeGateway(stored = camille), expired)
        advanceUntilIdle()

        repeat(5) { expired.tryEmit(Unit) }
        advanceUntilIdle()

        assertEquals(AccountUiState.SignedOut(errorRes = R.string.error_signed_out), viewModel.uiState.value)
    }

    @Test
    fun aSuspendedAccountGetsBackInOnceUnblocked() = runTest(dispatcher) {
        val suspended = camille.copy(access = Access.Refused)
        val gateway = FakeGateway()
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()

        viewModel.signInWithGoogle(google)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(suspended, "0.2.0"), viewModel.uiState.value)

        gateway.refreshed = { camille }
        viewModel.checkAccess()
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(camille, "0.2.0"), viewModel.uiState.value)
    }

    @Test
    fun aFailedCheckStaysSuspendedAndExplains() = runTest(dispatcher) {
        val suspended = camille.copy(access = Access.Refused)
        val viewModel = AccountViewModel(FakeGateway(stored = suspended))
        advanceUntilIdle()
        viewModel.checkAccess()
        advanceUntilIdle()
        assertEquals(
            AccountUiState.SignedIn(suspended, "0.2.0", errorRes = R.string.error_network),
            viewModel.uiState.value,
        )
    }

    @Test
    fun theServerSaysWhenToUpdateAndWhomToContact() = runTest(dispatcher) {
        val gateway = FakeGateway()
        val viewModel = AccountViewModel(gateway)
        // Rien d'imposé tant que le serveur n'a pas répondu.
        assertEquals(ServiceInfo(), viewModel.service.value)
        gateway.service = { ServiceInfo(updateRequired = true, contactEmail = "contact@example.org") }
        viewModel.readService()
        advanceUntilIdle()
        assertEquals(ServiceInfo(updateRequired = true, contactEmail = "contact@example.org"), viewModel.service.value)

        // Relu à chaque arrivée dans l'app, même sans compte.
        gateway.service = { ServiceInfo() }
        viewModel.readService()
        advanceUntilIdle()
        assertEquals(ServiceInfo(), viewModel.service.value)
    }

    @Test
    fun closingTheGoogleWindowSaysSo() = runTest(dispatcher) {
        val viewModel = AccountViewModel(FakeGateway())
        advanceUntilIdle()
        viewModel.signInWithGoogle { _, _ -> throw AccountFailureException(AccountFailure.Cancelled) }
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedOut(errorRes = R.string.error_cancelled), viewModel.uiState.value)
    }

    @Test
    fun theDemoCodeOpensTheDemoAccount() = runTest(dispatcher) {
        val codes = mutableListOf<String>()
        val viewModel = AccountViewModel(
            FakeGateway(demoAnswer = { code -> codes += code; Profile(firstName = "Démo", isAdmin = false) }),
        )
        advanceUntilIdle()
        viewModel.signInWithDemoCode("CODE-1234")
        advanceUntilIdle()
        assertEquals(listOf("CODE-1234"), codes)
        assertEquals(
            AccountUiState.SignedIn(Profile(firstName = "Démo", isAdmin = false), "0.2.0"),
            viewModel.uiState.value,
        )
    }

    @Test
    fun aRefusedDemoCodeIsExplained() = runTest(dispatcher) {
        val viewModel = AccountViewModel(
            FakeGateway(demoAnswer = { throw AccountFailureException(AccountFailure.DemoCodeRefused) }),
        )
        advanceUntilIdle()
        viewModel.signInWithDemoCode("FAUX")
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedOut(errorRes = R.string.error_demo_code), viewModel.uiState.value)
    }

    @Test
    fun googleNotConfiguredOnTheServerIsExplained() = runTest(dispatcher) {
        val viewModel = AccountViewModel(FakeGateway(clientId = null))
        advanceUntilIdle()
        viewModel.signInWithGoogle(google)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedOut(errorRes = R.string.error_provider_unavailable), viewModel.uiState.value)
    }

    @Test
    fun signOutReturnsToWelcome() = runTest(dispatcher) {
        val gateway = FakeGateway(stored = camille)
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()
        viewModel.signOut()
        advanceUntilIdle()
        assertTrue(gateway.signedOut)
        assertEquals(AccountUiState.SignedOut(), viewModel.uiState.value)
    }

    @Test
    fun deletionAsksForConfirmationFirst() = runTest(dispatcher) {
        val viewModel = AccountViewModel(FakeGateway(stored = camille))
        advanceUntilIdle()
        viewModel.requestDeletion()
        assertEquals(AccountUiState.SignedIn(camille, "0.2.0", confirmingDeletion = true), viewModel.uiState.value)
        viewModel.cancelDeletion()
        assertEquals(AccountUiState.SignedIn(camille, "0.2.0"), viewModel.uiState.value)

        viewModel.requestDeletion()
        viewModel.confirmDeletion()
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedOut(), viewModel.uiState.value)
    }

    @Test
    fun aFailedDeletionKeepsTheAccountAndExplains() = runTest(dispatcher) {
        val gateway = FakeGateway(stored = camille, deleteAnswer = { throw AccountFailureException(AccountFailure.Network) })
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()
        viewModel.requestDeletion()
        viewModel.confirmDeletion()
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(camille, "0.2.0", errorRes = R.string.error_network), viewModel.uiState.value)
    }

    @Test
    fun aiConsentIsSentAndTheProfileFollows() = runTest(dispatcher) {
        val linked = camille.copy(plexLinked = true)
        val gateway = FakeGateway(stored = linked)
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()

        viewModel.setAiConsent(true)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(linked.copy(aiConsent = true), "0.2.0"), viewModel.uiState.value)

        viewModel.setAiConsent(false)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(linked, "0.2.0"), viewModel.uiState.value)
        assertEquals(listOf(true, false), gateway.consents)
    }

    @Test
    fun aFailedAiConsentKeepsTheProfileAndExplains() = runTest(dispatcher) {
        val linked = camille.copy(plexLinked = true)
        val gateway = FakeGateway(stored = linked, consentAnswer = { throw AccountFailureException(AccountFailure.Network) })
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()
        viewModel.setAiConsent(true)
        advanceUntilIdle()
        assertEquals(AccountUiState.SignedIn(linked, "0.2.0", errorRes = R.string.error_network), viewModel.uiState.value)
    }

    @Test
    fun aReturnToTheAppRereadsTheProfile() = runTest(dispatcher) {
        var linked = false
        val gateway = FakeGateway(stored = camille, refreshed = { camille.copy(plexLinked = linked, plexAccountName = "cam".takeIf { linked }) })
        val viewModel = AccountViewModel(gateway)
        advanceUntilIdle()
        assertEquals(false, (viewModel.uiState.value as AccountUiState.SignedIn).profile.plexLinked)

        // L'administrateur relie le compte à Plex pendant que l'app est en arrière-plan.
        linked = true
        viewModel.refreshProfile()
        advanceUntilIdle()
        val profile = (viewModel.uiState.value as AccountUiState.SignedIn).profile
        assertTrue(profile.plexLinked && !profile.aiConsentAnswered)
        assertEquals("cam", profile.plexAccountName)
    }
}
