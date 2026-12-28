import SwiftUI

/// The host decides who gets in.
struct RequestsView: View {
    @Environment(Session.self) private var session
    let rideId: UUID

    @State private var waiting: [Member]?
    @State private var error: (any Error)?

    var body: some View {
        List(waiting ?? []) { rider in
            VStack(alignment: .leading, spacing: 8) {
                Text(rider.displayName).font(.headline)
                if let bike = rider.bike {
                    Text(bike).foregroundStyle(.secondary)
                }
                HStack {
                    answer("Approve", .approved, rider).buttonStyle(.borderedProminent)
                    answer("Decline", .declined, rider).buttonStyle(.bordered)
                }
            }
            .padding(.vertical, 4)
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
