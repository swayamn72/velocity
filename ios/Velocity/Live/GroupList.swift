import SwiftUI

/// The whole route as a line, with everyone on it, like the track map of a race. Tapping it
/// opens the list of riders.
struct RouteStrip: View {
    @Environment(Session.self) private var session
    let live: LiveRide
    let now: Date
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 10) {
                HStack {
                    Text("Riders").font(.headline)
                    Spacer()
                    if let arrival = live.arrival(of: myId, at: now) {
                        Text("You arrive about \(arrival, format: .dateTime.hour().minute())")
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                    Image(systemName: "chevron.up").font(.footnote.bold()).foregroundStyle(.secondary)
                }
                if let track = live.track { line(track) }
            }
            .padding(14)
            .background(Theme.glass, in: .rect(cornerRadius: 22))
            .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(.primary.opacity(0.12)) }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Riders")
        .accessibilityHint("Shows how far away everyone is")
        .accessibilityAddTraits(.isButton)
    }

    private var myId: UUID? { session.profile?.id }

    private func line(_ track: RouteTrack) -> some View {
        GeometryReader { space in
            let size = 30.0
            let width = max(0, space.size.width - size)
            let middle = space.size.height / 2
            Capsule().fill(.primary.opacity(0.16))
                .frame(width: width, height: 6)
                .position(x: space.size.width / 2, y: middle)
            // This rider comes last, so that they are never hidden behind another.
            ForEach(live.progress.keys.sorted { a, b in
                a != myId && (b == myId || a.uuidString < b.uuidString)
            }, id: \.self) { rider in
                let isOld = live.locations[rider]?.isOld(at: now) ?? true
                Helmet(rider: rider, size: rider == myId ? size : size - 4)
                    .grayscale(isOld ? 1 : 0)
                    .overlay {
                        Circle().strokeBorder(
                            rider == myId ? Color.accentColor : .white,
                            lineWidth: rider == myId ? 3 : 2)
                    }
                    .position(
                        x: size / 2 + width * (live.progress[rider] ?? 0) / track.meters, y: middle)
            }
        }
        .frame(height: 30)
    }
}

/// How far everyone is from this rider, with the front of the group first.
struct GroupList: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let live: LiveRide
    let onShow: (Point) -> Void

    var body: some View {
        NavigationStack {
            TimelineView(.periodic(from: .now, by: 5)) { time in
                GlassList {
                    Section {
                        ForEach(riders) { row($0, at: time.date) }
                    } footer: {
                        Text(live.track == nil
                            ? "Distances are in a straight line."
                            : "Arrival times follow the planned route, without breaks.")
                    }
                    if let text = shareText(at: time.date) {
                        ShareLink("Share my arrival time", item: text)
                            .buttonStyle(.pill(.glass))
                            .cardRow()
                    }
                }
            }
            .navigationTitle("Riders")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
        .presentationDetents([.medium, .large])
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
            HStack(spacing: 14) {
                Helmet(rider: rider.userId)
                VStack(alignment: .leading) {
                    Text(rider.userId == myId ? "You" : rider.displayName).font(.headline)
                    if let role = rider.role.label {
                        Text(role).font(.subheadline).foregroundStyle(.secondary)
                    }
                    Text(status(of: rider.userId, at: now))
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                if let arrival = live.arrival(of: rider.userId, at: now) {
                    VStack(alignment: .trailing) {
                        Text(arrival, format: .dateTime.hour().minute()).font(.headline)
                        Text("Arrives").font(.footnote).foregroundStyle(.secondary)
                    }
                }
            }
            .accessibilityElement(children: .combine)
        }
        .foregroundStyle(.primary)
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
