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
                    .changesServerWhenHeld()
            } description: {
                Text("Check your internet connection.")
            } actions: {
                Button("Try again") { Task { await session.start() } }
                    .buttonStyle(.pill(.solid, isWide: false))
            }
            .background { Glow().ignoresSafeArea() }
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
    @State private var tab = Tab.rides

    private enum Tab { case rides, find, community, profile }

    var body: some View {
        TabView(selection: $tab) {
            HomeView()
                .tabItem { Label("Rides", systemImage: "map") }
                .tag(Tab.rides)
            FindView()
                .tabItem { Label("Find", systemImage: "magnifyingglass") }
                .tag(Tab.find)
            CommunityView()
                .tabItem { Label("Community", systemImage: "person.3") }
                .tag(Tab.community)
            ProfileView()
                .tabItem { Label("Profile", systemImage: "person") }
                .tag(Tab.profile)
        }
        .crashCheck(session.live)
        .task { await Notifications.registerIfAllowed() }
        // The dates may have been set on another phone.
        .task {
            guard let reminders = try? await session.api.reminders() else { return }
            await ReminderAlerts.schedule(reminders, bikes: session.profile?.bikes ?? [])
        }
        .onChange(of: session.rideToOpen, initial: true) {
            if session.rideToOpen != nil { tab = .rides }
        }
        .onChange(of: session.postToOpen, initial: true) {
            if session.postToOpen != nil { tab = .community }
        }
        .sheet(
            isPresented: Binding(
                get: { session.riderToOpen != nil }, set: { if !$0 { session.riderToOpen = nil } })
        ) {
            if let rider = session.riderToOpen { RiderView(id: rider) }
        }
        .onChange(of: session.inviteToOpen, initial: true) {
            if session.inviteToOpen != nil { tab = .rides }
        }
    }
}
