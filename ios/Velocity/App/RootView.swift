import SwiftUI

/// Decides which part of the app to show.
struct RootView: View {
    @Environment(Session.self) private var session

    var body: some View {
        switch session.state {
        case .loading:
            ProgressView()
        case .offline:
            ContentUnavailableView {
                Label("Can't connect", systemImage: "wifi.slash")
            } description: {
                Text("Check your internet connection.")
            } actions: {
                Button("Try again") { Task { await session.start() } }
                    .buttonStyle(.borderedProminent)
            }
        case .loggedOut:
            LoginView()
        case .loggedIn(let profile):
            if profile.isComplete {
                MainView()
            } else {
                SetupView(name: profile.name ?? "")
            }
        }
    }
}

struct MainView: View {
    @Environment(Session.self) private var session

    var body: some View {
        TabView {
            HomeView()
                .tabItem { Label("Rides", systemImage: "map") }
            FindView()
                .tabItem { Label("Find", systemImage: "magnifyingglass") }
            CommunityView()
                .tabItem { Label("Community", systemImage: "person.3") }
            ProfileView()
                .tabItem { Label("Profile", systemImage: "person") }
        }
        .crashCheck(session.live)
    }
}
