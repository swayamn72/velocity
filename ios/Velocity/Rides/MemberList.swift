import SwiftUI

/// The riders in a ride, with what this rider can do about each of them.
struct RidersView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let ride: RideSummary
    @State var members: [Member]
    let onChange: (Ride) -> Void

    @State private var question: Question?
    @State private var showing: Member?
    @State private var reading: Member?
    @State private var reporting: Member?

    private var isHost: Bool { ride.hostId == session.profile?.id }

    var body: some View {
        Page("Riders") {
            ForEach(members) { member in
                if member.userId == session.profile?.id {
                    row(member).box()
                } else {
                    Button { question = options(for: member) } label: { row(member).box() }
                        .buttonStyle(.press)
                        .accessibilityHint("Shows what you can do")
                }
            }
            if isHost, !ride.isOver {
                Text("The closed channel is a second walkie-talkie channel. Only you and the "
                    + "riders you add can hear it.").note()
            }
        }
        .ask($question)
        .sheet(item: $showing) { RiderView(id: $0.userId, leave: .close) }
        .sheet(item: $reading) { member in
            Page(member.displayName, leave: .close) {
                if let answers = member.answers { JoinAnswersView(answers: answers).box() }
            }
        }
        .sheet(item: $reporting) {
            ReportForm(rider: $0.userId, name: $0.displayName, ride: ride.id)
        }
    }

    private func row(_ member: Member) -> some View {
        let isMe = member.userId == session.profile?.id
        let facts = [member.role.label, member.bike, member.distanceM?.asDistance]
            .compactMap(\.self).joined(separator: ", ")
        return Row(isMe ? "You" : member.displayName, facts.isEmpty ? nil : facts) {
            RiderPicture(rider: member.userId, photo: member.photoId)
        } end: {
            if member.inClosedChannel == true {
                Symbol(.lock, size: 20).accessibilityLabel("In the closed channel")
            }
            if !isMe { Symbol(.more, size: 20).foregroundStyle(Theme.dim) }
        }
    }

    // MARK: - Options

    private func options(for member: Member) -> Question {
        var choices: [Question.Choice] = [.open("View profile", .user) { showing = member }]
        if member.answers != nil {
            choices.append(.open("View join answers", .info) { reading = member })
        }
        if isHost, !ride.isOver {
            for role in [Role.lead, .sweep, .rider] where role != member.role {
                choices.append(
                    .work("Make \(role.label?.lowercased() ?? "normal rider")", role.icon, kind: .quiet) {
                        change(
                            try await session.api.setRole(role, of: member.userId, in: ride.id))
                    })
            }
            let isIn = member.inClosedChannel == true
            choices.append(
                .work(
                    isIn ? "Take out of closed channel" : "Add to closed channel", .lock,
                    kind: .quiet
                ) {
                    change(
                        try await session.api.setClosedChannel(
                            !isIn, of: member.userId, in: ride.id))
                })
            choices.append(.open("Remove from ride", .minus) { question = remove(member) })
        }
        choices.append(.open("Report", .flag) { reporting = member })
        choices.append(.open("Block", .block) { question = block(member) })
        return Question(title: member.displayName, choices: choices)
    }

    private func remove(_ member: Member) -> Question {
        Question(
            title: "Remove \(member.displayName)?",
            text: "They can't see the ride or the group any more.",
            choices: [
                .work("Remove") {
                    change(
                        try await session.api.setStatus(.removed, of: member.userId, in: ride.id))
                }
            ])
    }

    private func block(_ member: Member) -> Question {
        Question(
            title: "Block \(member.displayName)?",
            text: "You won't see each other's rides. If one of you hosts a ride the other is in, "
                + "that rider is taken out of it.",
            choices: [
                .work("Block") {
                    try await session.api.block(member.userId)
                    // If the blocked rider hosts this ride, I'm out of it now.
                    if member.role == .host {
                        dismiss()
                    } else {
                        change(try await session.api.ride(ride.id))
                    }
                }
            ])
    }

    private func change(_ ride: Ride) {
        if let new = ride.details?.members { members = new }
        onChange(ride)
    }
}

extension Role {
    /// Ordinary riders don't get a label.
    var label: String? {
        switch self {
        case .host: "Host"
        case .lead: "Lead"
        case .sweep: "Sweep"
        case .rider: nil
        }
    }

    var icon: Icon {
        switch self {
        case .host: .crown
        case .lead: .star
        case .sweep: .shield
        case .rider: .user
        }
    }
}
