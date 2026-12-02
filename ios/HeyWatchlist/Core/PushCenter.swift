import UIKit
import UserNotifications

/// Notifications « Disponible sur Plex » sur iPhone, par APNs (sans Firebase).
///
/// Le système donne un jeton d'appareil ; le cœur l'enregistre auprès du
/// serveur pour la session en cours. Le texte des notifications n'est pas
/// envoyé par le serveur : il envoie une clé (`loc-key`) que le système
/// traduit avec `Localizable.xcstrings`.
@MainActor
final class PushCenter: NSObject, UNUserNotificationCenterDelegate {
    static let shared = PushCenter()

    private var source: CoreAccountSource?

    /// Au lancement : le compte partagé, et l'affichage des notifications
    /// reçues pendant que l'app est ouverte.
    func configure(source: CoreAccountSource) {
        self.source = source
        UNUserNotificationCenter.current().delegate = self
    }

    /// Une fois connecté : demande la permission (une seule fois, le système
    /// retient la réponse), puis le jeton. Le jeton est enregistré même sans
    /// permission : l'autoriser plus tard dans Réglages suffit alors.
    func start() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
        UIApplication.shared.registerForRemoteNotifications()
    }

    /// Jeton reçu d'APNs (via `AppDelegate`), à chaque lancement.
    func didRegister(deviceToken: Data) {
        let token = deviceToken.map { String(format: "%02x", $0) }.joined()
        Task { await register(token) }
    }

    private func register(_ token: String) async {
        guard let source else { return }
        do {
            let account = try await source.account()
            try await account.registerPushDevice(platform: .ios, token: token)
        } catch {
            // Sans réseau : réessayé au prochain lancement.
        }
    }

    /// Ce que le téléphone permet aujourd'hui, relu à chaque appel : la
    /// personne peut changer d'avis dans les Réglages de l'iPhone.
    func status() async -> PushStatus {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        switch settings.authorizationStatus {
        case .authorized, .provisional, .ephemeral: return .allowed
        case .notDetermined: return .notAsked
        case .denied: return .denied
        @unknown default: return .denied
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }
}

/// Permission d'afficher des notifications.
enum PushStatus: Equatable, Sendable {
    /// Autorisées.
    case allowed
    /// Jamais demandée : le système n'a pas encore posé la question.
    case notAsked
    /// Refusées (ou coupées depuis) dans les Réglages de l'iPhone.
    case denied
}

/// Reçoit le jeton APNs, que SwiftUI ne donne pas autrement.
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        PushCenter.shared.didRegister(deviceToken: deviceToken)
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: any Error) {
        // Simulateur, ou capacité absente du profil : pas de notification.
    }
}
