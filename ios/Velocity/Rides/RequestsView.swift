import SwiftUI

/// The host decides who gets in.
struct RequestsView: View {
    @Environment(Session.self) private var session
    let rideId: UUID

    @State private var waiting: [Member]?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            ForEach(waiting ?? []) { rider in
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 14) {
                        RiderPicture(rider: rider.userId, photo: rider.photoId, size: 58)
                        VStack(alignment: .leading) {
                            Text(rider.displayName).font(.title3.bold())
                            if let bike = rider.bike { Text(bike).foregroundStyle(.secondary) }
                        }
                    }
                    if let answers = rider.answers { JoinAnswersView(answers: answers) }
                    HStack(spacing: 12) {
                        answer("Approve", .approved, rider).buttonStyle(.pill(.gradient))
                        answer("Decline", .declined, rider).buttonStyle(.pill(.glass))
                    }
                }
                .glassCard()
                .cardRow()
            }
        }
        .overlay {
            if let waiting, waiting.isEmpty {
                ContentUnavailableView("Nobody is waiting", systemImage: "person.badge.clock")
            } else if waiting == nil, error == nil {
                ProgressView()
            }
        }
        .navigationTitle("Requests")
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func answer(_ label: String, _ status: MemberStatus, _ rider: Member) -> some View {
        AsyncButton {
            _ = try await session.api.setStatus(status, of: rider.userId, in: rideId)
            waiting?.removeAll { $0.id == rider.id }
        } label: {
            Text(label)
        }
    }

    private func load() async {
        do {
            waiting = try await session.api.requests(for: rideId)
        } catch {
            self.error = error
        }
    }
}
