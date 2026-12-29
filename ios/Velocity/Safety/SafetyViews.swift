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
            Section {
                TextField("What happened?", text: $reason, axis: .vertical).lineLimit(4...10)
            } footer: {
                Text("\(name) won't be told about your report.")
            }
        }
    }
}

struct BlockedRidersView: View {
    @Environment(Session.self) private var session
    @State private var riders: [BlockedRider]?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            ForEach(riders ?? []) { rider in
                HStack {
                    Text(rider.name ?? "Deleted rider")
                    Spacer()
                    AsyncButton {
                        try await session.api.unblock(rider.userId)
                        riders?.removeAll { $0.id == rider.id }
                    } label: {
                        Text("Unblock")
                    }
                    .buttonStyle(.bordered)
                }
            }
        }
        .overlay {
            if let riders, riders.isEmpty {
                ContentUnavailableView("Nobody is blocked", systemImage: "person.slash")
            }
        }
        .navigationTitle("Blocked riders")
        .task {
            do { riders = try await session.api.blockedRiders() } catch { self.error = error }
        }
        .errorAlert($error)
    }
}
