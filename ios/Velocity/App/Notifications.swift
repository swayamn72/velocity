import UIKit
import UserNotifications

/// Notifications from the backend. iOS reports to this object, which `VelocityApp` connects
/// to the session.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    var session: Session?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    /// Apple's address for this phone. It can change, so it is sent at every start.
    func application(
        _ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken token: Data
    ) {
        let text = token.map { String(format: "%02x", $0) }.joined()
        Task { try? await session?.api.savePushToken(text) }
    }

    /// The rider tapped a notification.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler done: @escaping () -> Void
    ) {
        let ride = response.notification.request.content.userInfo["ride_id"] as? String
        session?.rideToOpen = ride.flatMap(UUID.init(uuidString:))
        done()
    }
}

enum Notifications {
    /// Asks once. iOS remembers the answer, and later calls show nothing.
    static func ask() async {
        #if DEBUG
        if Demo.isOn { return }
        #endif
        let isAllowed = try? await UNUserNotificationCenter.current()
            .requestAuthorization(options: [.alert, .sound])
        if isAllowed == true { UIApplication.shared.registerForRemoteNotifications() }
    }

    /// For riders who allowed it before.
    static func registerIfAllowed() async {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        if settings.authorizationStatus == .authorized {
            UIApplication.shared.registerForRemoteNotifications()
        }
    }
}

extension APIClient {
    func savePushToken(_ token: String) async throws {
        try await run("PUT", "/me/push-token", body: ["push_token": token])
    }
}
