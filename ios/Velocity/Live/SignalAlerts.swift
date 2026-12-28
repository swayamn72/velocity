import UIKit
import UserNotifications

/// Tells the rider what happens in the live ride when Velocity is not on the screen. The phone
/// makes these alerts itself. For a signal the backend also sends one, with the same ID, and
/// iOS shows only one of the two.
enum SignalAlerts {
    static func show(_ text: String, id: String) {
        guard UIApplication.shared.applicationState != .active else { return }
        let content = UNMutableNotificationContent()
        content.title = text
        content.sound = .default
        UNUserNotificationCenter.current()
            .add(UNNotificationRequest(identifier: id, content: content, trigger: nil))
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
