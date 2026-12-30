import SwiftUI

/// Decides which part of the app to show.
struct RootView: View {
    @Environment(Session.self) private var session

    var body: some View {
        switch session.state {
        case .loading:
            Waiting().frame(maxHeight: .infinity).background { Backdrop() }
        case .offline:
            offline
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

    private var offline: some View {
        VStack {
            Spacer()
            Nothing(
                icon: .offline, title: "Can't connect", text: "Check your internet connection."
            ) {
                Button("Try again") { Task { await session.start() } }.buttonStyle(.go())
            }
            .changesServerWhenHeld()
            .padding(20)
            .cardSurface()
            .padding(10)
        }
        .ignoresSafeArea(.container, edges: .bottom)
        .background { Backdrop() }
        .velocityLook()
    }
}

/// The four tabs, and the steps to plan a ride on top of them.
struct MainView: View {
    @Environment(Session.self) private var session
    @State private var tabs = Tabs()

    var body: some View {
        // Each tab draws its own `TabBar`, at the bottom of its card.
        TabView(selection: $tabs.selected) {
            HomeView().tag(Tabs.Tab.ride)
            ExploreView().tag(Tabs.Tab.explore)
            CommunityView().tag(Tabs.Tab.crew)
            GarageView().tag(Tabs.Tab.garage)
        }
        .crashCheck(session.live)
        .fullScreenCover(isPresented: $tabs.isPlanning) {
            PlanView {
                session.rideToOpen = $0.summary.id
            } onCode: {
                session.inviteToOpen = $0
            }
        }
        .sheet(
            isPresented: Binding(
                get: { session.riderToOpen != nil }, set: { if !$0 { session.riderToOpen = nil } })
        ) {
            if let rider = session.riderToOpen { RiderView(id: rider, leave: .close) }
        }
        .environment(tabs)
        .task { await Notifications.registerIfAllowed() }
        // The dates may have been set on another phone.
        .task {
            guard let reminders = try? await session.api.reminders() else { return }
            await ReminderAlerts.schedule(reminders, bikes: session.profile?.bikes ?? [])
        }
        .onChange(of: session.rideToOpen, initial: true) {
            if session.rideToOpen != nil { tabs.selected = .ride }
        }
        .onChange(of: session.inviteToOpen, initial: true) {
            if session.inviteToOpen != nil { tabs.selected = .ride }
        }
        .onChange(of: session.postToOpen, initial: true) {
            if session.postToOpen != nil { tabs.selected = .crew }
        }
    }
}
