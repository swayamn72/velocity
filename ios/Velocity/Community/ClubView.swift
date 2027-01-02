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
    @State private var isPlanning = false
    @State private var question: Question?
    @State private var error: (any Error)?

    var body: some View {
        PhotoPage(
            picture: club?.scenery, title: club?.name ?? "Club",
            tags: [club?.area].compactMap(\.self), detail: club?.size
        ) {
            if let club {
                if let about = club.about {
                    Text(about).padding(.horizontal, 6).padding(.vertical, 4)
                }
                Row(.crown, "Owner", club.ownerName ?? "Deleted rider").box()
                switch club.myStatus {
                case .approved: inside(club)
                case .requested: Text("The owner will answer soon.").note()
                case .removed, .declined:
                    Text("The owner said no to your request for this club.").note()
                case .left, nil: EmptyView()
                }
            } else if error == nil {
                Waiting()
            }
        } actions: {
            if club?.myStatus == .approved {
                RoundButton(icon: .more, name: "More", floats: true) { question = more }
            }
        } footer: {
            footer
        }
        .sheet(isPresented: $isEditing) { ClubForm(editing: club) { self.club = $0 } }
        .fullScreenCover(isPresented: $isPlanning) {
            PlanView(club: club) { session.rideToOpen = $0.summary.id } onCode: { _ in }
        }
        .sheet(item: $showing) { RiderView(id: $0.userId, leave: .close) }
        .ask($question)
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private var isOwner: Bool { club != nil && club?.ownerId == session.profile?.id }

    @ViewBuilder
    private func inside(_ club: Club) -> some View {
        let waiting = members.filter { $0.status == .requested }
        if !waiting.isEmpty {
            SectionTitle("Waiting to join")
            ForEach(waiting) { rider in
                VStack(spacing: 12) {
                    Row(rider.displayName) {
                        RiderPicture(rider: rider.userId, photo: rider.photoId)
                    }
                    HStack(spacing: 10) {
                        AsyncButton { try await set(.removed, rider) } label: { Text("Decline") }
                            .buttonStyle(.go(.quiet))
                        AsyncButton { try await set(.approved, rider) } label: { Text("Approve") }
                            .buttonStyle(.go())
                    }
                }
                .box()
            }
        }
        SectionTitle("Rides")
        if rides.isEmpty { Text("No rides planned.").note() }
        ForEach(rides) { ride in
            NavigationLink(value: RideView.Source.ride(ride.id)) { RideRow(ride: ride) }
                .buttonStyle(.press)
        }
        SectionTitle(club.size)
        ForEach(members.filter { $0.status == .approved }) { rider in
            Button {
                if isOwner, rider.userId != club.ownerId {
                    question = options(for: rider)
                } else {
                    showing = rider
                }
            } label: {
                Row(rider.displayName, rider.userId == club.ownerId ? "Owner" : nil) {
                    RiderPicture(rider: rider.userId, photo: rider.photoId)
                } end: {
                    Forward()
                }
                .box(padding: 10)
            }
            .buttonStyle(.press)
        }
    }

    @ViewBuilder
    private var footer: some View {
        switch club?.myStatus {
        case .approved:
            Button("Plan a club ride") { isPlanning = true }.buttonStyle(.go())
        case .requested:
            AsyncButton {
                try await session.api.leaveClub(id)
                await load()
            } label: {
                Text("Take back request")
            }
            .buttonStyle(.go(.quiet))
        case .left, nil:
            if club != nil {
                AsyncButton { self.club = try await session.api.joinClub(id) } label: {
                    Text("Ask to join")
                }
                .buttonStyle(.go())
            }
        case .removed, .declined:
            EmptyView()
        }
    }

    private var more: Question {
        var choices: [Question.Choice] = []
        if isOwner {
            choices.append(.open("Edit club", .pencil) { isEditing = true })
            choices.append(
                .open("Delete club", .trash) {
                    question = Question(
                        title: "Delete this club?",
                        text: "This can't be undone. Its rides stay.",
                        choices: [
                            .work("Delete club") {
                                try await session.api.deleteClub(id)
                                dismiss()
                            }
                        ])
                })
        } else {
            choices.append(
                .open("Leave club", .logOut) {
                    question = Question(
                        title: "Leave this club?", text: "You can ask to join again.",
                        choices: [
                            .work("Leave club") {
                                try await session.api.leaveClub(id)
                                dismiss()
                            }
                        ])
                })
        }
        return Question(title: club?.name ?? "Club", choices: choices)
    }

    private func options(for rider: ClubMember) -> Question {
        Question(
            title: rider.displayName,
            choices: [
                .open("View profile", .user) { showing = rider },
                .work("Remove from club", .minus, kind: .quiet) { try await set(.removed, rider) },
            ])
    }

    private func set(_ status: MemberStatus, _ rider: ClubMember) async throws {
        club = try await session.api.setClubStatus(status, of: rider.userId, in: id)
        members = try await session.api.clubMembers(id)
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
