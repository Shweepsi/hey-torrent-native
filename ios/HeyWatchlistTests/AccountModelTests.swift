import Foundation
import Testing

@testable import HeyWatchlist

@MainActor
struct AccountModelTests {
    @Test func startsSignedOutWithoutAStoredSession() async {
        let model = AccountModel(client: FakeAccountClient())
        #expect(model.state == .starting)
        await model.start()
        #expect(model.state == .signedOut(.init()))
        #expect(model.appleNonce == AppleNonce(raw: "brut", sha256: "condense"))
    }

    @Test func welcomePostersAreReadOnceAndAFailureIsRetried() async throws {
        let client = FakeAccountClient()
        let model = AccountModel(client: client)
        await model.loadWelcomePosters()
        #expect(model.welcomePosters.isEmpty)

        let poster = try #require(URL(string: "https://image.invalid/a.jpg"))
        await client.set(posters: .success([poster]))
        await model.loadWelcomePosters()
        await model.loadWelcomePosters()
        #expect(model.welcomePosters == [poster])
        #expect(await client.postersReads == 2)
    }

    @Test func resumesAStoredSessionEvenOffline() async {
        let model = AccountModel(client: FakeAccountClient(stored: .camille))
        await model.start()
        #expect(model.state == .signedIn(.init(profile: .camille, coreVersion: "0.2.0")))
    }

    @Test func refreshUpdatesTheFirstName() async {
        let client = FakeAccountClient(stored: .camille)
        let renamed = Profile(firstName: "Cam", isAdmin: false, hasApple: true)
        await client.set(refresh: .success(renamed))
        let model = AccountModel(client: client)
        await model.start()
        #expect(model.state == .signedIn(.init(profile: renamed, coreVersion: "0.2.0")))
    }

    @Test func anExpiredSessionGoesBackToWelcome() async {
        let client = FakeAccountClient(stored: .camille)
        await client.set(refresh: .failure(.signedOut))
        let model = AccountModel(client: client)
        await model.start()
        #expect(model.state == .signedOut(.init(failure: .signedOut)))
    }

    @Test func aNewAppleAccountGetsInRightAway() async {
        let client = FakeAccountClient()
        let model = AccountModel(client: client)
        await model.start()
        await model.completeApple(idToken: "jeton-apple", givenName: "Camille")
        #expect(model.state == .signedIn(.init(profile: .camille, coreVersion: "0.2.0")))
    }

    @Test func aSuspendedAccountGetsBackInOnceUnblocked() async {
        let client = FakeAccountClient(stored: .camilleSuspended)
        let model = AccountModel(client: client)
        await model.start()
        #expect(model.state == .signedIn(.init(profile: .camilleSuspended, coreVersion: "0.2.0")))

        await client.set(refresh: .success(.camille))
        await model.checkAccess()
        #expect(model.state == .signedIn(.init(profile: .camille, coreVersion: "0.2.0")))
    }

    @Test func aFailedCheckKeepsTheSuspensionAndExplains() async {
        let model = AccountModel(client: FakeAccountClient(stored: .camilleSuspended))
        await model.start()
        await model.checkAccess()
        #expect(model.state == .signedIn(.init(profile: .camilleSuspended, coreVersion: "0.2.0", failure: .network)))
    }

    @Test func nothingIsImposedUntilTheServerAnswers() async {
        let client = FakeAccountClient()
        let model = AccountModel(client: client)
        #expect(model.service == ServiceStatus())
        #expect(!model.service.updateRequired)

        await client.set(service: ServiceStatus(updateRequired: true, contactEmail: "contact@example.invalid"))
        await model.readService()
        #expect(model.service.updateRequired)
        #expect(model.service.contactEmail == "contact@example.invalid")
    }

    @Test func closingTheGoogleWindowShowsNoError() async {
        let model = AccountModel(client: FakeAccountClient())
        await model.start()
        await model.signInWithGoogle { _, _ in throw AccountFailure.cancelled }
        #expect(model.state == .signedOut(.init()))
    }

    @Test func googleNotConfiguredOnTheServerIsExplained() async {
        let client = FakeAccountClient()
        await client.set(googleIosClient: false)
        let model = AccountModel(client: client)
        await model.start()
        await model.signInWithGoogle(authenticate: fakeWebAuthentication)
        #expect(model.state == .signedOut(.init(failure: .providerUnavailable)))
    }

    @Test func theDemoCodeOpensTheDemoAccount() async {
        let client = FakeAccountClient()
        let model = AccountModel(client: client)
        await model.start()
        await model.signIn(demoCode: "CODE-1234")
        #expect(await client.demoCodes == ["CODE-1234"])
        #expect(model.state == .signedIn(.init(profile: .demo, coreVersion: "0.2.0")))
    }

    @Test func aRefusedDemoCodeIsExplained() async {
        let client = FakeAccountClient()
        await client.set(demo: .failure(.demoCodeRefused))
        let model = AccountModel(client: client)
        await model.start()
        await model.signIn(demoCode: "FAUX")
        #expect(model.state == .signedOut(.init(failure: .demoCodeRefused)))
    }

    @Test func signOutReturnsToWelcome() async {
        let client = FakeAccountClient(stored: .camille)
        let model = AccountModel(client: client)
        await model.start()
        await model.signOut()
        #expect(await client.signedOut)
        #expect(model.state == .signedOut(.init()))
    }

    @Test func anExpiredSessionSeenByTheCatalogGoesBackToWelcome() async {
        let model = AccountModel(client: FakeAccountClient(stored: .camille))
        await model.start()
        await model.sessionExpired()
        #expect(model.state == .signedOut(.init(failure: .signedOut)))
    }

    @Test func anExpiredSessionIsIgnoredWhenAlreadySignedOut() async {
        let model = AccountModel(client: FakeAccountClient())
        await model.start()
        await model.sessionExpired()
        #expect(model.state == .signedOut(.init()))
    }

    @Test func deletionSendsTheAppleCode() async {
        let client = FakeAccountClient(stored: .camille)
        let model = AccountModel(client: client)
        await model.start()
        await model.deleteAccount(appleAuthorizationCode: "code-apple")
        #expect(await client.deletedWithCode == .some("code-apple"))
        #expect(model.state == .signedOut(.init()))
    }

    @Test func aFailedDeletionKeepsTheAccountAndExplains() async {
        let client = FakeAccountClient(stored: .camille)
        await client.set(delete: .failure(.network))
        let model = AccountModel(client: client)
        await model.start()
        await model.deleteAccount(appleAuthorizationCode: nil)
        #expect(model.state == .signedIn(.init(profile: .camille, coreVersion: "0.2.0", failure: .network)))
    }

    @Test func consentIsSentAndTheProfileFollows() async {
        let linked = Profile(firstName: "Camille", isAdmin: false, hasApple: true, plexLinked: true)
        var agreed = linked
        agreed.aiConsent = true
        let client = FakeAccountClient(stored: linked)
        await client.set(consent: .success(agreed))
        let model = AccountModel(client: client)
        await model.start()
        await model.setAiConsent(true)
        #expect(await client.consents == [true])
        #expect(model.state == .signedIn(.init(profile: agreed, coreVersion: "0.2.0")))
    }

    @Test func aFailedConsentKeepsTheProfileAndExplains() async {
        let client = FakeAccountClient(stored: .camille)
        let model = AccountModel(client: client)
        await model.start()
        await model.setAiConsent(true)
        #expect(model.state == .signedIn(.init(profile: .camille, coreVersion: "0.2.0", failure: .network)))
    }
}
