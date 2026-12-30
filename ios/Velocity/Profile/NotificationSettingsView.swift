import SwiftUI
import UserNotifications

/// Kept by the backend, so it is the same on all of the rider's phones.
struct NotificationSettings: Codable, Equatable {
    /// Fuel and stop.
    var signals: Bool
    /// Requests, answers and invitations for rides.
    var requests: Bool
    var followers: Bool
    /// Likes and comments.
    var posts: Bool
}

extension APIClient {
    func notificationSettings() async throws -> NotificationSettings {
        try await get("/me/notifications")
    }

    func save(_ settings: NotificationSettings) async throws -> NotificationSettings {
        try await send("PUT", "/me/notifications", settings)
    }
}

struct NotificationSettingsView: View {
    @Environment(Session.self) private var session
    @Environment(\.openURL) private var openURL
    @State private var settings: NotificationSettings?
    @State private var permission: UNAuthorizationStatus?
    @AppStorage(RideReminders.settingKey) private var reminders = true
    @State private var error: (any Error)?

    var body: some View {
        Page("Notifications") {
            if permission == .notDetermined || permission == .denied {
                Text("Your iPhone doesn't show notifications from Velocity yet.")
                    .foregroundStyle(Theme.dim)
                Button("Turn on notifications") { Task { await turnOn() } }.buttonStyle(.go())
            }
            if settings != nil {
                SectionTitle("On a ride")
                Row(.help, "Help") { Text("Always on").note() }.box()
                toggle("Fuel and stop", \.signals)
                Text("You always hear when a rider needs help, and when your ride starts or "
                    + "is cancelled.").note()
                SectionTitle("Before a ride")
                Toggle("Ride reminders", isOn: $reminders).box()
                Text("A day and an hour before. This switch is only for this iPhone.").note()
                toggle("Requests and invitations", \.requests)
                SectionTitle("Your crew")
                toggle("New followers", \.followers)
                toggle("Likes and comments", \.posts)
            } else if error == nil {
                Waiting()
            }
        }
        .toggleStyle(.velocity)
        .task { await load() }
        .onChange(of: reminders) { Task { await updateReminders() } }
        .errorAlert($error)
    }

    private func toggle(
        _ title: String, _ setting: WritableKeyPath<NotificationSettings, Bool>
    ) -> some View {
        Toggle(
            title,
            isOn: Binding(
                get: { settings?[keyPath: setting] ?? false },
                set: { isOn in
                    guard let old = settings else { return }
                    var new = old
                    new[keyPath: setting] = isOn
                    settings = new
                    Task { await save(new, insteadOf: old) }
                }))
        .box()
    }

    /// The switch goes back if the backend can't be reached.
    private func save(_ new: NotificationSettings, insteadOf old: NotificationSettings) async {
        do {
            _ = try await session.api.save(new)
        } catch {
            if settings == new { settings = old }
            self.error = error
        }
    }

    private func updateReminders() async {
        if reminders {
            if let rides = try? await session.api.myRides() { await RideReminders.schedule(rides) }
        } else {
            await RideReminders.clear()
        }
    }

    /// iOS asks only once. After a no, it can only be changed in the iPhone's settings.
    private func turnOn() async {
        if permission == .denied {
            if let url = URL(string: UIApplication.openNotificationSettingsURLString) {
                openURL(url)
            }
        } else {
            await Notifications.ask()
            await checkPermission()
        }
    }

    private func checkPermission() async {
        permission = await UNUserNotificationCenter.current().notificationSettings()
            .authorizationStatus
    }

    private func load() async {
        await checkPermission()
        do {
            settings = try await session.api.notificationSettings()
        } catch is CancellationError {
        } catch {
            self.error = error
        }
    }
}
