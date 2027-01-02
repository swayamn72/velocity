import SwiftUI

/// Another rider's public profile.
struct RiderView: View {
    @Environment(Session.self) private var session
    let id: UUID
    var leave = Leave.back

    @State private var rider: Rider?
    @State private var error: (any Error)?

    var body: some View {
        Page("Rider", leave: leave) {
            if let rider {
                Passport(
                    rider: rider.id, photo: rider.photoId, name: rider.name ?? "Deleted rider",
                    details: [rider.username.map { "@\($0)" }].compactMap(\.self),
                    numbers: [
                        ("\(rider.rides)", rider.rides == 1 ? "ride" : "rides"),
                        ("\(rider.hosted)", "hosted"),
                        ("\(rider.followers)", rider.followers == 1 ? "follower" : "followers"),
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
