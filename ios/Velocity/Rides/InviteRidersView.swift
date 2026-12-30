import SwiftUI

/// Someone the host invited, who hasn't joined yet.
struct RideInvite: Decodable, Equatable, Identifiable {
    enum Status: String, Decodable { case open, declined }

    let userId: UUID
    let name: String?
    var username: String?
    var photoId: UUID?
    let status: Status

    var id: UUID { userId }
    var rider: RiderName {
        RiderName(userId: userId, name: name, username: username, photoId: photoId)
    }
}

extension APIClient {
    /// Rides I'm invited to.
    func myInvites() async throws -> [RideSummary] { try await get("/me/invites") }
    func declineInvite(to ride: UUID) async throws { try await delete("/me/invites/\(ride)") }

    func invites(to ride: UUID) async throws -> [RideInvite] {
        try await get("/rides/\(ride)/invites")
    }

    func invite(_ rider: UUID, to ride: UUID) async throws {
        try await run("POST", "/rides/\(ride)/invites", body: ["user_id": rider])
    }

    func withdrawInvite(of rider: UUID, to ride: UUID) async throws {
        try await delete("/rides/\(ride)/invites/\(rider)")
    }
}

/// The host picks riders. They are in as soon as they say yes.
struct InviteRidersView: View {
    @Environment(Session.self) private var session
    let rideId: UUID
    /// Riders who are already in.
    let members: Set<UUID>

    @State private var invites: [RideInvite]?
    @State private var following: [RiderName] = []
    @State private var query = ""
    @State private var found: [RiderName]?
    @State private var question: Question?
    @State private var error: (any Error)?

    var body: some View {
        Page("Invite riders", leave: .close) {
            SearchField(name: "Name or @username", text: $query) { await search() }
            if let found {
                if found.isEmpty { Text("No riders with this name.").note() }
                ForEach(found) { row($0) }
            } else if let invites {
                if !invites.isEmpty {
                    SectionTitle("Invited")
                    ForEach(invites) { row($0.rider) }
                }
                SectionTitle("Riders you follow")
                if others.isEmpty { Text("Search for a name or @username.").note() }
                ForEach(others) { row($0) }
                Text("Riders you invite are in as soon as they say yes. You don't have to "
                    + "approve them again.").note()
            } else if error == nil {
                Waiting()
            }
        }
        .onChange(of: query) { if query.isEmpty { found = nil } }
        .task { await load() }
        .refreshable { await load() }
        .ask($question)
        .errorAlert($error)
    }

    private var others: [RiderName] {
        following.filter { rider in !(invites ?? []).contains { $0.userId == rider.userId } }
    }

    private func row(_ rider: RiderName) -> some View {
        RiderRow(rider: rider) {
            if members.contains(rider.userId) {
                Text("Joined").note()
            } else {
                switch invites?.first(where: { $0.userId == rider.userId })?.status {
                case .open:
                    Button("Invited") { question = takeBack(rider) }.buttonStyle(.words)
                case .declined:
                    Text("Can't come").note()
                case nil:
                    AsyncButton {
                        try await session.api.invite(rider.userId, to: rideId)
                        invites = try await session.api.invites(to: rideId)
                    } label: {
                        Text("Invite")
                    }
                    .buttonStyle(.chip(isOn: true))
                    .accessibilityLabel("Invite \(rider.displayName)")
                }
            }
        }
    }

    private func takeBack(_ rider: RiderName) -> Question {
        Question(
            title: "Take back the invitation?",
            text: "\(rider.displayName) can't join with it any more.",
            choices: [
                .work("Take it back") {
                    try await session.api.withdrawInvite(of: rider.userId, to: rideId)
                    invites = try await session.api.invites(to: rideId)
                }
            ])
    }

    private func load() async {
        do {
            async let newInvites = session.api.invites(to: rideId)
            async let newFollowing = session.api.following()
            (invites, following) = try await (newInvites, newFollowing)
        } catch is CancellationError {
        } catch {
            self.error = error
        }
    }

    private func search() async {
        do {
            found = try await session.api.findRiders(query)
        } catch {
            self.error = error
        }
    }
}
