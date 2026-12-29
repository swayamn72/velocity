import SwiftUI

/// The rides this rider is in or has asked to join.
struct HomeView: View {
    @Environment(Session.self) private var session
    @State private var rides: [RideSummary]?
    @State private var invites: [RideSummary] = []
    @State private var error: (any Error)?
    @State private var path: [RideView.Source] = []
    @State private var isCreating = false
    @State private var isEnteringCode = false
    @State private var isScanning = false
    @State private var typedCode = ""

    private struct BadCode: LocalizedError {
        var errorDescription: String? { "An invite code has 10 letters and numbers." }
    }

    var body: some View {
        NavigationStack(path: $path) {
            GlassList {
                Section {
                    WeekStrip(rides: rides ?? []).cardRow()
                    if let next {
                        Button { path.append(.ride(next.id)) } label: { NextRideCard(ride: next) }
                            .buttonStyle(.plain)
                            .cardRow()
                    }
                    HStack(spacing: 12) {
                        Button("New ride", systemImage: "plus") { isCreating = true }
                            .buttonStyle(.pill(.solid))
                        Menu {
                            Button("Scan a QR code", systemImage: "qrcode.viewfinder") {
                                isScanning = true
                            }
                            Button("Type a code", systemImage: "keyboard") {
                                isEnteringCode = true
                            }
                        } label: {
                            Label("Join", systemImage: "qrcode")
                        }
                        .menuStyle(.button)
                        .buttonStyle(.pill(.glass))
                    }
                    .cardRow()
                    if let rides, rides.isEmpty {
                        ContentUnavailableView(
                            "No rides yet", systemImage: "map",
                            description: Text("Create a ride, or join one with an invite code.")
                        )
                        .cardRow()
                    } else if rides == nil, error == nil {
                        ProgressView().frame(maxWidth: .infinity).cardRow()
                    }
                }
                section("Invitations", invites)
                Section { TotalsCard().cardRow() }
                section("Also live", others.filter { $0.status == .live })
                section("Upcoming", others.filter { $0.status == .scheduled }.reversed())
                section("Past", others.filter(\.isOver))
            }
            .navigationTitle(greeting)
            .navigationDestination(for: RideView.Source.self) { RideView(source: $0) }
            .sheet(isPresented: $isCreating) {
                RideFormView {
                    path.append(.ride($0.summary.id))
                    // So the host hears it when someone asks to join.
                    Task { await Notifications.ask() }
                }
            }
            .sheet(isPresented: $isScanning) { InviteScanner { path.append(.invite($0)) } }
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
            .onChange(of: session.inviteToOpen, initial: true) {
                guard let code = session.inviteToOpen else { return }
                session.inviteToOpen = nil
                path = [.invite(code)]
            }
            // Also runs after coming back from a ride.
            .task { await load() }
            .errorAlert($error)
        }
    }

    private var greeting: String {
        let name = session.profile?.name?.split(separator: " ").first
        return name.map { "Hi, \($0)" } ?? "My rides"
    }

    /// A live ride, or else the first one that this rider is really in.
    private var next: RideSummary? {
        let mine = (rides ?? []).filter { $0.myStatus == .approved }
        return mine.first { $0.status == .live }
            ?? mine.filter { $0.status == .scheduled }.min { $0.startsAt < $1.startsAt }
    }

    private var others: [RideSummary] { (rides ?? []).filter { $0.id != next?.id } }

    @ViewBuilder
    private func section(_ title: String, _ rides: [RideSummary]) -> some View {
        if !rides.isEmpty {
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
            let new = try await session.api.myRides()
            rides = new
            await RideReminders.schedule(new)
            invites = try await session.api.myInvites()
        } catch {
            self.error = error
        }
    }
}
