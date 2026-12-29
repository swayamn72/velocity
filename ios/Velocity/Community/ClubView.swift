import SwiftUI

struct ClubView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let id: UUID

    @State private var club: Club?
    @State private var rides: [RideSummary] = []
    @State private var members: [ClubMember] = []
    @State private var showing: ClubMember?
    @State private var isEditing = false
    @State private var isLeaving = false
    @State private var isPlanning = false
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            if let club {
                Section {
                    Scenery(club: club)
                        .frame(height: 170)
                        .clipShape(.rect(cornerRadius: 26))
                        .cardRow()
                }
                Section {
                    if let about = club.about { Text(about) }
                    if let area = club.area { LabeledContent("Area", value: area) }
                    LabeledContent("Owner", value: club.ownerName ?? "Deleted rider")
                    LabeledContent("Members", value: "\(club.memberCount)")
                }
                if club.myStatus == .approved {
                    Section("Rides") {
                        ForEach(rides) { ride in
                            NavigationLink(value: RideView.Source.ride(ride.id)) {
                                RideRow(ride: ride)
                            }
                        }
                        Button("Plan a club ride") { isPlanning = true }
                    }
                    let waiting = members.filter { $0.status == .requested }
                    if !waiting.isEmpty {
                        Section("Waiting to join") { ForEach(waiting) { requestRow($0) } }
                    }
                    Section("Members") {
                        ForEach(members.filter { $0.status == .approved }) { memberRow($0, club) }
                    }
                }
                actions(club)
            }
        }
        .overlay { if club == nil, error == nil { ProgressView() } }
        .navigationTitle(club?.name ?? "Club")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { if isOwner { Button("Edit") { isEditing = true } } }
        .sheet(isPresented: $isEditing) { ClubForm(editing: club) { self.club = $0 } }
        .sheet(isPresented: $isPlanning, onDismiss: { Task { await load() } }) {
            RideFormView(club: club) { _ in }
        }
        .sheet(item: $showing) { RiderView(id: $0.userId) }
        .confirmationDialog(
            isOwner ? "Delete this club?" : "Leave this club?", isPresented: $isLeaving,
            titleVisibility: .visible
        ) {
            Button(isOwner ? "Delete club" : "Leave club", role: .destructive) {
                Task { await leave() }
            }
        } message: {
            Text(isOwner ? "This can't be undone. Its rides stay." : "You can ask to join again.")
        }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private var isOwner: Bool { club != nil && club?.ownerId == session.profile?.id }

    private func requestRow(_ rider: ClubMember) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 14) {
                RiderPicture(rider: rider.userId, photo: rider.photoId)
                Text(rider.displayName).font(.headline)
            }
            HStack(spacing: 12) {
                AsyncButton { try await set(.approved, rider) } label: { Text("Approve") }
                    .buttonStyle(.pill(.gradient))
                AsyncButton { try await set(.removed, rider) } label: { Text("Decline") }
                    .buttonStyle(.pill(.glass))
            }
        }
    }

    private func memberRow(_ rider: ClubMember, _ club: Club) -> some View {
        Button { showing = rider } label: {
            HStack(spacing: 14) {
                RiderPicture(rider: rider.userId, photo: rider.photoId)
                LabeledContent(
                    rider.displayName, value: rider.userId == club.ownerId ? "Owner" : "")
            }
        }
        .foregroundStyle(.primary)
        .swipeActions {
            if isOwner, rider.userId != club.ownerId {
                Button("Remove", role: .destructive) {
                    Task {
                        do { try await set(.removed, rider) } catch { self.error = error }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func actions(_ club: Club) -> some View {
        Section {
            switch club.myStatus {
            case .approved:
                Button(isOwner ? "Delete club" : "Leave club", role: .destructive) {
                    isLeaving = true
                }
            case .requested:
                Text("Waiting for the owner to answer")
                AsyncButton(role: .destructive) {
                    try await session.api.leaveClub(id)
                    await load()
                } label: {
                    Text("Take back request")
                }
            case .removed, .declined:
                Text("The owner said no to your request for this club.")
            case .left, nil:
                AsyncButton { self.club = try await session.api.joinClub(id) } label: {
                    Text("Ask to join")
                }
                .buttonStyle(.pill(.gradient))
                .cardRow()
            }
        }
    }

    private func set(_ status: MemberStatus, _ rider: ClubMember) async throws {
        club = try await session.api.setClubStatus(status, of: rider.userId, in: id)
        members = try await session.api.clubMembers(id)
    }

    private func leave() async {
        do {
            if isOwner {
                try await session.api.deleteClub(id)
            } else {
                try await session.api.leaveClub(id)
            }
            dismiss()
        } catch {
            self.error = error
        }
    }

    private func load() async {
        do {
            let club = try await session.api.club(id)
            self.club = club
            guard club.myStatus == .approved else { return }
            async let rides = session.api.clubRides(id)
            async let members = session.api.clubMembers(id)
            (self.rides, self.members) = try await (rides, members)
        } catch {
            self.error = error
        }
    }
}
