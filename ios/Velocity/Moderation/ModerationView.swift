import SwiftUI

/// Reports from riders, for moderators only. The backend refuses everyone else.
struct RiderReport: Decodable, Equatable, Identifiable {
    let id: UUID
    let reason: String
    let createdAt: Date
    let reporterName: String?
    let reportedId: UUID
    let reportedName: String?
    let rideTitle: String?
    /// If the report is about a post.
    var hasPost: Bool?
    var postText: String?
    var postPhotoId: UUID?
    /// How many different riders ever reported this one.
    let reporters: Int
}

struct SuspendedRider: Decodable, Equatable, Identifiable {
    let userId: UUID
    let name: String?
    let suspendedAt: Date

    var id: UUID { userId }
}

extension APIClient {
    func reports() async throws -> [RiderReport] { try await get("/moderation/reports") }
    func suspensions() async throws -> [SuspendedRider] { try await get("/moderation/suspensions") }

    func close(_ report: UUID, suspend: Bool, deletePost: Bool = false) async throws {
        try await run(
            "POST", "/moderation/reports/\(report)/close",
            body: ["suspend": suspend, "delete_post": deletePost])
    }

    func liftSuspension(_ rider: UUID) async throws {
        try await delete("/moderation/suspensions/\(rider)")
    }
}

struct ModerationView: View {
    @Environment(Session.self) private var session
    @State private var reports: [RiderReport]?
    @State private var suspended: [SuspendedRider] = []
    @State private var question: Question?
    @State private var error: (any Error)?

    var body: some View {
        Page("Reports") {
            if let reports {
                if reports.isEmpty { Nothing(.check, "Nothing to review", "All reports are closed.") }
                ForEach(reports) { row($0) }
                if !suspended.isEmpty { SectionTitle("Suspended") }
                ForEach(suspended) { rider in
                    Row(rider.name ?? "No name") {
                        Helmet(rider: rider.userId, size: 40)
                    } end: {
                        AsyncButton {
                            try await session.api.liftSuspension(rider.userId)
                            await load()
                        } label: {
                            Text("Let back in")
                        }
                        .buttonStyle(.words)
                    }
                    .box(padding: 10)
                }
            } else if error == nil {
                Waiting()
            }
        }
        .ask($question)
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func row(_ report: RiderReport) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(report.reportedName ?? "No name").text(.strong)
            Text(report.reason)
            if report.hasPost == true {
                VStack(alignment: .leading, spacing: 8) {
                    if let text = report.postText { Text(text) }
                    if let photo = report.postPhotoId {
                        RemotePhoto(id: photo)
                            .frame(height: 180)
                            .clipShape(.rect(cornerRadius: 14))
                            .accessibilityLabel("Photo in the reported post")
                    }
                }
                .padding(.leading, 12)
                .overlay(alignment: .leading) { Capsule().fill(Theme.accent).frame(width: 3) }
            }
            Text(details(report)).note()
            Button("Decide") { question = decide(report) }.buttonStyle(.go(.quiet))
        }
        .box()
    }

    private func decide(_ report: RiderReport) -> Question {
        var choices: [Question.Choice] = [
            .work("No action", kind: .quiet) {
                try await session.api.close(report.id, suspend: false)
                await load()
            }
        ]
        if report.hasPost == true {
            choices.append(
                .work("Delete post", .trash, kind: .quiet) {
                    try await session.api.close(report.id, suspend: false, deletePost: true)
                    await load()
                })
        }
        choices.append(.open("Suspend this rider", .block) { question = suspend(report) })
        return Question(title: "Report about \(report.reportedName ?? "a rider")", choices: choices)
    }

    private func suspend(_ report: RiderReport) -> Question {
        Question(
            title: "Suspend this rider?",
            text: "They are logged out and can't log in again. Rides they host are cancelled.",
            choices: [
                .work("Suspend") {
                    try await session.api.close(report.id, suspend: true)
                    await load()
                }
            ])
    }

    private func details(_ report: RiderReport) -> String {
        var parts = [
            "From \(report.reporterName ?? "a deleted rider")",
            report.createdAt.formatted(date: .abbreviated, time: .shortened),
        ]
        if let ride = report.rideTitle { parts.append(ride) }
        if report.reporters > 1 { parts.append("reported by \(report.reporters) riders") }
        return parts.joined(separator: ", ")
    }

    private func load() async {
        do {
            async let reports = session.api.reports()
            async let suspended = session.api.suspensions()
            (self.reports, self.suspended) = try await (reports, suspended)
        } catch {
            self.error = error
        }
    }
}
