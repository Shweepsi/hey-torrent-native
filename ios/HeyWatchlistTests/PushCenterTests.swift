import Testing

@testable import HeyWatchlist

@MainActor
struct PushCenterTests {
    /// La ligne « Notifications » des Réglages ne sert à rien tant que l'état n'est
    /// pas lu : le système doit répondre. Sur un simulateur neuf, rien n'est demandé.
    @Test(.timeLimit(.minutes(1)))
    func aFreshInstallHasNotBeenAskedYet() async {
        #expect(await PushCenter.shared.status() == .notAsked)
    }
}
