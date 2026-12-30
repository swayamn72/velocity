import SwiftUI

/// The host decides who gets in.
struct RequestsView: View {
    @Environment(Session.self) private var session
    let rideId: UUID

    @State private var waiting: [Member]?
    @State private var error: (any Error)?

    var body: some View {
        Page("Who wants to join") {
            if let waiting {
                ForEach(waiting) { request($0) }
                if waiting.isEmpty {
                    Nothing(.check, "Nobody is waiting", "New requests show up here.")
                }
            } else if error == nil {
                Waiting()
            }
        }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func request(_ rider: Member) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            Row(rider.displayName, rider.bike.map { "Rides a \($0)" }) {
                RiderPicture(rider: rider.userId, photo: rider.photoId, size: 54)
            }
            if let answers = rider.answers { JoinAnswersView(answers: answers) }
            HStack(spacing: 10) {
                answer("Decline", .declined, rider).buttonStyle(.go(.quiet))
                answer("Approve", .approved, rider).buttonStyle(.go())
            }
        }
        .box(padding: 16)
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
