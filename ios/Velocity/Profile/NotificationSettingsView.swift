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
        GlassList {
            if permission == .notDetermined || permission == .denied {
                Section {
                    Button("Turn on notifications") { Task { await turnOn() } }
                        .buttonStyle(.pill(.gradient))
                        .cardRow()
                } footer: {
                    Text("Your iPhone doesn't show notifications from Velocity yet.")
                }
            }
            if settings != nil {
                Section {
                    LabeledContent("Help", value: "Always on")
                    toggle("Fuel and stop", \.signals)
                } header: {
                    Text("On a ride")
                } footer: {
                    Text("You always hear when a rider needs help, and when your ride starts or "
                        + "is cancelled.")
                }
                Section {
                    Toggle("Ride reminders", isOn: $reminders)
                    toggle("Requests and invitations", \.requests)
                } header: {
                    Text("Before a ride")
                } footer: {
                    Text("Reminders come a day and an hour before. This switch is only for this "
                        + "iPhone.")
                }
                Section("Community") {
                    toggle("New followers", \.followers)
                    toggle("Likes and comments", \.posts)
                }
            }
        }
        .overlay { if settings == nil, error == nil { ProgressView() } }
        .navigationTitle("Notifications")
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
