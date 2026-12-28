import SwiftUI

/// The rides this rider is in or has asked to join.
struct HomeView: View {
    @Environment(Session.self) private var session
    @State private var rides: [RideSummary]?
    @State private var error: (any Error)?
    @State private var path: [RideView.Source] = []
    @State private var isCreating = false
    @State private var isEnteringCode = false
    @State private var typedCode = ""

    private struct BadCode: LocalizedError {
        var errorDescription: String? { "An invite code has 10 letters and numbers." }
    }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                section("Live now", rides?.filter { $0.status == .live })
                section("Upcoming", rides?.filter { $0.status == .scheduled }.reversed())
                section("Past", rides?.filter(\.isOver))
            }
            .overlay {
                if let rides, rides.isEmpty {
                    ContentUnavailableView(
                        "No rides yet", systemImage: "map",
                        description: Text("Create a ride, or join one with an invite code."))
                } else if rides == nil, error == nil {
                    ProgressView()
                }
            }
            .navigationTitle("My rides")
            .navigationDestination(for: RideView.Source.self) { RideView(source: $0) }
            .toolbar {
                Menu("Add", systemImage: "plus") {
                    Button("New ride", systemImage: "map") { isCreating = true }
                    Button("Join with a code", systemImage: "number") { isEnteringCode = true }
                }
            }
            .sheet(isPresented: $isCreating) {
                RideFormView {
                    path.append(.ride($0.summary.id))
                    // So the host hears it when someone asks to join.
                    Task { await Notifications.ask() }
                }
            }
            .alert("Join with a code", isPresented: $isEnteringCode) {
                TextField("Invite code", text: $typedCode)
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                Button("Cancel", role: .cancel) { typedCode = "" }
                Button("Find ride") { openInvite() }
            }
            .refreshable { await load() }
            .onChange(of: session.rideToOpen, initial: true) {
                guard let ride = session.rideToOpen else { return }
                session.rideToOpen = nil
                path = [.ride(ride)]
            }
            // Also runs after coming back from a ride.
            .task { await load() }
            .errorAlert($error)
        }
    }

    @ViewBuilder
    private func section(_ title: String, _ rides: [RideSummary]?) -> some View {
        if let rides, !rides.isEmpty {
            Section(title) {
                ForEach(rides) { ride in
                    NavigationLink(value: RideView.Source.ride(ride.id)) { RideRow(ride: ride) }
                }
            }
        }
    }

    private func openInvite() {
        if let code = InviteCode(typedCode) {
            path.append(.invite(code))
        } else {
            error = BadCode()
        }
        typedCode = ""
    }

    private func load() async {
        do {
            rides = try await session.api.myRides()
        } catch {
            self.error = error
        }
    }
}
