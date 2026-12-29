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
    @State private var suspending: RiderReport?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            if let reports {
                Section("Open reports") {
                    if reports.isEmpty {
                        Text("Nothing to review.").foregroundStyle(.secondary)
                    }
                    ForEach(reports) { row($0) }
                }
                if !suspended.isEmpty {
                    Section("Suspended") {
                        ForEach(suspended) { rider in
                            HStack {
                                Text(rider.name ?? "No name")
                                Spacer()
                                AsyncButton {
                                    try await session.api.liftSuspension(rider.userId)
                                    await load()
                                } label: {
                                    Text("Let back in")
                                }
                                .buttonStyle(.bordered)
                            }
                        }
                    }
                }
            }
        }
        .overlay { if reports == nil, error == nil { ProgressView() } }
        .navigationTitle("Reports")
        .confirmationDialog(
            "Suspend this rider?",
            isPresented: Binding(get: { suspending != nil }, set: { if !$0 { suspending = nil } }),
            titleVisibility: .visible, presenting: suspending
        ) { report in
            Button("Suspend", role: .destructive) { Task { await suspend(report) } }
        } message: { _ in
            Text("They are logged out and can't log in again. Rides they host are cancelled.")
        }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func row(_ report: RiderReport) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(report.reportedName ?? "No name").font(.headline)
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
                .overlay(alignment: .leading) { Capsule().fill(.secondary).frame(width: 3) }
            }
            Text(details(report)).font(.footnote).foregroundStyle(.secondary)
            HStack {
                AsyncButton {
                    try await session.api.close(report.id, suspend: false)
                    await load()
                } label: {
                    Text("No action")
                }
                .buttonStyle(.bordered)
                if report.hasPost == true {
                    AsyncButton {
                        try await session.api.close(report.id, suspend: false, deletePost: true)
                        await load()
                    } label: {
                        Text("Delete post")
                    }
                    .buttonStyle(.bordered)
                }
                Button("Suspend", role: .destructive) { suspending = report }
                    .buttonStyle(.bordered)
            }
        }
    }

    private func details(_ report: RiderReport) -> String {
        var parts = [
            "From \(report.reporterName ?? "a deleted rider")",
            report.createdAt.formatted(date: .abbreviated, time: .shortened),
        ]
        if let ride = report.rideTitle { parts.append(ride) }
        if report.reporters > 1 { parts.append("reported by \(report.reporters) riders") }
        return parts.joined(separator: " · ")
    }

    private func suspend(_ report: RiderReport) async {
        do {
            try await session.api.close(report.id, suspend: true)
            await load()
        } catch {
            self.error = error
        }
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
