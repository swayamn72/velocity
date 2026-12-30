import SwiftUI

/// Another rider's public profile.
struct RiderView: View {
    @Environment(Session.self) private var session
    let id: UUID
    var leave = Leave.back

    @State private var rider: Rider?
    @State private var error: (any Error)?

    var body: some View {
        Page(rider?.name ?? "Rider", leave: leave) {
            if let rider {
                HStack(spacing: 16) {
                    RiderPicture(rider: rider.id, photo: rider.photoId, size: 92)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(rider.name ?? "Deleted rider").text(.big)
                            .lineLimit(1)
                            .minimumScaleFactor(0.5)
                        if let username = rider.username {
                            Text("@\(username)").foregroundStyle(Theme.dim)
                        }
                    }
                }
                Stats(items: [
                    ("Rides", "\(rider.rides)"), ("Hosted", "\(rider.hosted)"),
                    ("Followers", "\(rider.followers)"),
                ])
                ForEach(rider.bikes) { Row(.motorbike, "\($0.make) \($0.model)").box() }
                if rider.id != session.profile?.id {
                    Text("Following shows you their upcoming rides. They can see that you follow "
                        + "them.").note()
                }
            } else if error == nil {
                Waiting()
            } else {
                Nothing(.user, "Can't show this rider", "Please try again later.")
            }
        } footer: {
            if let rider, rider.id != session.profile?.id {
                AsyncButton {
                    try await session.api.setFollowing(!rider.iFollow, rider.id)
                    self.rider = try await session.api.rider(id)
                } label: {
                    Text(rider.iFollow ? "Unfollow" : "Follow")
                }
                .buttonStyle(.go(rider.iFollow ? .quiet : .main))
            }
        }
        .task {
            do { rider = try await session.api.rider(id) } catch { self.error = error }
        }
        .errorAlert($error)
    }
}

/// Riders who follow me.
struct FollowersView: View {
    @Environment(Session.self) private var session

    @State private var riders: [RiderName]?
    @State private var showing: RiderName?
    @State private var error: (any Error)?

    var body: some View {
        Page("Your followers") {
            if let riders {
                ForEach(riders) { rider in
                    Button { showing = rider } label: { RiderRow(rider: rider) { Forward() } }
                        .buttonStyle(.press)
                }
                if riders.isEmpty {
                    Nothing(.users, "Nobody yet", "Riders who follow you show up here.")
                }
            } else if error == nil {
                Waiting()
            }
        }
        .sheet(item: $showing) { RiderView(id: $0.userId, leave: .close) }
        .task {
            do { riders = try await session.api.followers() } catch { self.error = error }
        }
        .errorAlert($error)
    }
}
