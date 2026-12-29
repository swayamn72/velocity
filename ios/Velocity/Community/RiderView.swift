import SwiftUI

/// Another rider's public profile, shown as a sheet.
struct RiderView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let id: UUID

    @State private var rider: Rider?
    @State private var error: (any Error)?

    var body: some View {
        NavigationStack {
            GlassList {
                if let rider {
                    Section {
                        HStack(spacing: 16) {
                            RiderPicture(rider: rider.id, photo: rider.photoId, size: 84)
                            VStack(alignment: .leading) {
                                Text("\(rider.rides) rides").font(.title2.bold())
                                Text("\(rider.hosted) hosted").foregroundStyle(.secondary)
                            }
                        }
                        .cardRow()
                        Stats(items: [
                            ("Followers", "\(rider.followers)"), ("Following", "\(rider.following)"),
                        ])
                        .glassCard()
                        .cardRow()
                    }
                    if !rider.bikes.isEmpty {
                        Section("Bikes") {
                            ForEach(rider.bikes) { Text("\($0.make) \($0.model)") }
                        }
                    }
                    if rider.id != session.profile?.id {
                        Section {
                            AsyncButton {
                                try await session.api.setFollowing(!rider.iFollow, rider.id)
                                self.rider = try await session.api.rider(id)
                            } label: {
                                Text(rider.iFollow ? "Unfollow" : "Follow")
                            }
                            .buttonStyle(.pill(rider.iFollow ? .glass : .gradient))
                            .cardRow()
                        } footer: {
                            Text("Following shows you their upcoming public rides. "
                                + "They can see that you follow them.")
                        }
                    }
                }
            }
            .overlay {
                if rider == nil {
                    if error == nil {
                        ProgressView()
                    } else {
                        ContentUnavailableView(
                            "Can't show this rider", systemImage: "person.slash")
                    }
                }
            }
            .navigationTitle(rider?.name ?? "Rider")
            .toolbar { Button("Done") { dismiss() } }
            .task { await load() }
            .errorAlert($error)
        }
    }

    private func load() async {
        do {
            rider = try await session.api.rider(id)
        } catch {
            self.error = error
        }
    }
}

/// Riders I follow, or who follow me.
struct RiderListView: View {
    enum Kind: String {
        case following = "Following", followers = "Followers"
    }

    @Environment(Session.self) private var session
    let kind: Kind

    @State private var riders: [RiderName]?
    @State private var showing: RiderName?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            ForEach(riders ?? []) { rider in
                Button { showing = rider } label: {
                    HStack(spacing: 14) {
                        RiderPicture(rider: rider.userId, photo: rider.photoId)
                        Text(rider.displayName)
                    }
                }
                .foregroundStyle(.primary)
            }
        }
        .overlay {
            if let riders, riders.isEmpty {
                ContentUnavailableView("Nobody yet", systemImage: "person.2")
            }
        }
        .navigationTitle(kind.rawValue)
        .sheet(item: $showing, onDismiss: { Task { await load() } }) { RiderView(id: $0.userId) }
        .task { await load() }
        .errorAlert($error)
    }

    private func load() async {
        do {
            riders = kind == .following
                ? try await session.api.following() : try await session.api.followers()
        } catch {
            self.error = error
        }
    }
}
