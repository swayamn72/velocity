import SwiftUI

/// The riders in a ride, with what this rider can do about each of them.
struct MemberList: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let ride: RideSummary
    let members: [Member]
    let onChange: (Ride) -> Void

    @State private var showing: Member?
    @State private var reading: Member?
    @State private var reporting: Member?
    @State private var blocking: Member?
    @State private var error: (any Error)?

    var body: some View {
        Section {
            ForEach(members) { member in
                HStack(spacing: 14) {
                    RiderPicture(rider: member.userId, photo: member.photoId)
                    VStack(alignment: .leading) {
                        Text(member.displayName).font(.headline)
                        if let bike = member.bike {
                            Text(bike).font(.subheadline).foregroundStyle(.secondary)
                        }
                        if let meters = member.distanceM {
                            Text(meters.asDistance)
                                .font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    Spacer()
                    if member.inClosedChannel == true {
                        Image(systemName: "lock.fill")
                            .foregroundStyle(.secondary)
                            .accessibilityLabel("In the closed channel")
                    }
                    if let label = member.role.label {
                        Text(label).foregroundStyle(.secondary)
                    }
                    if member.userId != session.profile?.id {
                        menu(for: member)
                    }
                }
            }
        } header: {
            Text("Riders")
        } footer: {
            if ride.hostId == session.profile?.id, !ride.isOver {
                Text("The closed channel is a second walkie-talkie channel. Only you and the "
                    + "riders you add can hear it.")
            }
        }
        .sheet(item: $showing) { RiderView(id: $0.userId) }
        .sheet(item: $reading) { member in
            NavigationStack {
                GlassList {
                    if let answers = member.answers { JoinAnswersView(answers: answers) }
                }
                .navigationTitle(member.displayName)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { Button("Done") { reading = nil } }
            }
            .presentationDetents([.medium, .large])
        }
        .sheet(item: $reporting) { ReportForm(rider: $0.userId, name: $0.displayName, ride: ride.id) }
        .confirmationDialog(
            "Block \(blocking?.displayName ?? "")?",
            isPresented: Binding(get: { blocking != nil }, set: { if !$0 { blocking = nil } }),
            titleVisibility: .visible, presenting: blocking
        ) { member in
            Button("Block", role: .destructive) {
                attempt {
                    try await session.api.block(member.userId)
                    // If the blocked rider hosts this ride, I'm out of it now.
                    if member.role == .host {
                        dismiss()
                    } else {
                        onChange(try await session.api.ride(ride.id))
                    }
                }
            }
        } message: { _ in
            Text("You won't see each other's rides. If one of you hosts a ride the other is in, "
                + "that rider is taken out of it.")
        }
        .errorAlert($error)
    }

    private func menu(for member: Member) -> some View {
        Menu {
            if ride.hostId == session.profile?.id, !ride.isOver {
                ForEach([Role.lead, .sweep, .rider], id: \.self) { role in
                    if role != member.role {
                        Button("Make \(role.label ?? "normal rider")") {
                            attempt {
                                onChange(
                                    try await session.api.setRole(
                                        role, of: member.userId, in: ride.id))
                            }
                        }
                    }
                }
                let isIn = member.inClosedChannel == true
                Button(isIn ? "Take out of closed channel" : "Add to closed channel") {
                    attempt {
                        onChange(
                            try await session.api.setClosedChannel(
                                !isIn, of: member.userId, in: ride.id))
                    }
                }
                Button("Remove from ride", role: .destructive) {
                    attempt {
                        onChange(
                            try await session.api.setStatus(
                                .removed, of: member.userId, in: ride.id))
                    }
                }
            }
            Button("View profile") { showing = member }
            if member.answers != nil {
                Button("View join answers") { reading = member }
            }
            Button("Report") { reporting = member }
            Button("Block", role: .destructive) { blocking = member }
        } label: {
            Image(systemName: "ellipsis")
                .frame(width: 44, height: 32)
                .contentShape(.rect)
        }
        .accessibilityLabel("Options for \(member.displayName)")
    }

    private func attempt(_ action: @escaping () async throws -> Void) {
        Task {
            do { try await action() } catch { self.error = error }
        }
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
}
