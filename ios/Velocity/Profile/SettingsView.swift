import SwiftUI

/// Light or dark. At first the app follows the phone.
enum Look: String, CaseIterable {
    case automatic = "Automatic", light = "Light", dark = "Dark"

    static let settingKey = "look"

    var scheme: ColorScheme? {
        switch self {
        case .automatic: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

struct SettingsView: View {
    @Environment(Session.self) private var session
    @AppStorage(Look.settingKey) private var look = Look.automatic
    @AppStorage(CrashDetector.settingKey) private var crashDetection = false
    @State private var question: Question?

    var body: some View {
        Page("Settings") {
            ChipPicker(selection: $look, choices: Look.allCases) { $0.rawValue }.named("Look")
            Toggle("Crash detection", isOn: $crashDetection).toggleStyle(.velocity).box()
            Text("During a live ride, asks if you're OK after a hard hit and a sudden stop. "
                + "If you don't answer in 30 seconds, the group is asked for help. "
                + "It's experimental and can miss a crash. It doesn't call emergency services.")
                .note()
            NavigationLink { NotificationSettingsView() } label: {
                Row(opening: .bell, "Notifications").box()
            }
            NavigationLink { BlockedRidersView() } label: {
                Row(opening: .block, "Blocked riders").box()
            }
            if session.profile?.isModerator == true {
                NavigationLink { ModerationView() } label: {
                    Row(opening: .shield, "Review reports").box()
                }
            }
            Button { question = logOut } label: { Row(.logOut, "Log out").box() }
            Button { question = delete } label: { Row(.trash, "Delete account").box() }
            VStack(alignment: .leading, spacing: 6) {
                if let email = session.profile?.email { Text("Logged in as \(email)") }
                Text("Map by OpenFreeMap and OpenMapTiles, with data from © OpenStreetMap "
                    + "contributors. Places and roads powered by Geoapify.")
            }
            .note()
            .padding(.top, 8)
        }
        .buttonStyle(.press)
        .ask($question)
    }

    private var logOut: Question {
        Question(
            title: "Log out?",
            choices: [.open("Log out", kind: .main) { Task { await session.logOut() } }])
    }

    private var delete: Question {
        Question(
            title: "Delete your account?",
            text: "Your details are removed and rides you host are cancelled. "
                + "This can't be undone.",
            choices: [.work("Delete account") { try await session.deleteAccount() }],
            cancel: "Keep it")
    }
}
