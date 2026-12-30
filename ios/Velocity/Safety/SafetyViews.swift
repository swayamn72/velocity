import SwiftUI

struct ReportForm: View {
    @Environment(Session.self) private var session
    let rider: UUID
    let name: String
    var ride: UUID?
    var post: UUID?
    /// What they wrote. It is added to the report, so a moderator can read it.
    var quote: String?
    @State private var reason = ""

    var body: some View {
        FormSheet(
            title: "Report \(name)",
            canSave: !reason.isBlank && reason.count <= 450
        ) {
            try await session.api.report(
                rider, ride: ride, post: post,
                reason: quote.map { "\(reason)\n\nThey wrote: \($0)" } ?? reason)
        } fields: {
            TextField("What happened?", text: $reason, axis: .vertical).lineLimit(4...10).field()
            Text("\(name) won't be told about your report.").note()
        }
    }
}

struct BlockedRidersView: View {
    @Environment(Session.self) private var session
    @State private var riders: [BlockedRider]?
    @State private var error: (any Error)?

    var body: some View {
        Page("Blocked riders") {
            if let riders {
                ForEach(riders) { rider in
                    Row(rider.name ?? "Deleted rider") {
                        Helmet(rider: rider.userId, size: 40)
                    } end: {
                        AsyncButton {
                            try await session.api.unblock(rider.userId)
                            self.riders?.removeAll { $0.id == rider.id }
                        } label: {
                            Text("Unblock")
                        }
                        .buttonStyle(.words)
                    }
                    .box(padding: 10)
                }
                if riders.isEmpty {
                    Nothing(.shield, "Nobody is blocked", "You can block riders on their posts and in rides.")
                }
            } else if error == nil {
                Waiting()
            }
        }
        .task {
            do { riders = try await session.api.blockedRiders() } catch { self.error = error }
        }
        .errorAlert($error)
    }
}
