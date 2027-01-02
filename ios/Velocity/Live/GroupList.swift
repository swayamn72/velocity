import SwiftUI

/// How far everyone is from this rider, with the front of the group first.
struct GroupList: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let live: LiveRide
    let onShow: (Point) -> Void

    var body: some View {
        TimelineView(.periodic(from: .now, by: 5)) { time in
            Page("Riders", leave: .close) {
                if let track = live.track {
                    GroupLine(live: live, track: track, now: time.date).box(padding: 12)
                }
                ForEach(riders) { row($0, at: time.date) }
                Text(live.track == nil
                    ? "Distances are in a straight line."
                    : "Arrival times follow the planned route, without breaks.").note()
            } footer: {
                if let text = shareText(at: time.date) {
                    ShareLink(item: text) { Text("Share my arrival time") }
                        .buttonStyle(.go(.quiet))
                }
            }
        }
    }

    private var myId: UUID? { session.profile?.id }

    /// Riders on the route from front to back, and then the others.
    private var riders: [Member] {
        (live.ride?.details?.members ?? []).sorted { a, b in
            let first = live.progress[a.userId] ?? -1
            let second = live.progress[b.userId] ?? -1
            return first == second ? a.userId.uuidString < b.userId.uuidString : first > second
        }
    }

    private func row(_ rider: Member, at now: Date) -> some View {
        Button {
            if let point = live.locations[rider.userId]?.point {
                onShow(point)
                dismiss()
            }
        } label: {
            Row(
                rider.userId == myId ? "You" : rider.displayName,
                [rider.role.label, status(of: rider.userId, at: now)].compactMap(\.self)
                    .joined(separator: ", ")
            ) {
                RiderPicture(rider: rider.userId, photo: rider.photoId)
            } end: {
                if let arrival = live.arrival(of: rider.userId, at: now) {
                    VStack(alignment: .trailing) {
                        Text(arrival, format: .dateTime.hour().minute()).text(.strong)
                        Text("Arrives").note()
                    }
                }
            }
            .box(padding: 13)
        }
        .buttonStyle(.press)
        .disabled(live.locations[rider.userId] == nil)
    }

    private func status(of rider: UUID, at now: Date) -> String {
        guard let location = live.locations[rider] else { return "Not sharing a location" }
        if location.isOld(at: now) {
            let time = location.receivedAt.formatted(.relative(presentation: .named))
            return "No signal, last seen \(time)"
        }
        if rider == myId { return "Sharing your location" }
        return live.gap(to: rider)?.text ?? "On the map"
    }

    private func shareText(at now: Date) -> String? {
        guard let arrival = live.arrival(of: myId, at: now), let end = live.ride?.details?.end
        else { return nil }
        let time = arrival.formatted(.dateTime.hour().minute())
        return "I'm on my motorbike and should reach \(end.area ?? end.name) at about \(time), "
            + "without breaks."
    }
}
