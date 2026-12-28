import UIKit
import UserNotifications

/// Tells the rider about a signal when Velocity is not on the screen. The phone makes these
/// alerts itself, so they only work while it is connected to the live ride.
enum SignalAlerts {
    static func askPermission() {
        Task {
            _ = try? await UNUserNotificationCenter.current()
                .requestAuthorization(options: [.alert, .sound])
        }
    }

    static func show(_ signal: Signal, from name: String) {
        guard UIApplication.shared.applicationState != .active else { return }
        let content = UNMutableNotificationContent()
        content.title = signal.kind.message(from: name)
        content.sound = .default
        let request = UNNotificationRequest(
            identifier: signal.id.uuidString, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }
}

extension SignalKind {
    func message(from name: String) -> String {
        switch self {
        case .fuel: "\(name) needs fuel"
        case .stop: "\(name) wants to stop"
        case .help: "\(name) needs help"
        }
    }

    var label: String {
        switch self {
        case .fuel: "Fuel"
        case .stop: "Stop"
        case .help: "Help"
        }
    }

    var symbol: String {
        switch self {
        case .fuel: "fuelpump.fill"
        case .stop: "pause.fill"
        case .help: "exclamationmark.triangle.fill"
        }
    }
}
