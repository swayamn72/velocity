import SwiftUI

/// At the top, while this rider needs help.
struct HelpBanner: View {
    let state: LiveRide.Outgoing.State

    var body: some View {
        HStack(spacing: 14) {
            Symbol(.help, size: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).text(.number)
                Text(detail).text(.small)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 18)
        .padding(.vertical, 16)
        .background(Theme.help, in: .rect(cornerRadius: 30))
        .lifted()
        .accessibilityElement(children: .combine)
    }

    private var title: String {
        switch state {
        case .sending: "Asking for help…"
        case .sent: "Help is asked for"
        case .failed: "The group wasn't told"
        }
    }

    private var detail: String {
        switch state {
        case .sending: "Keep Velocity open. It tries until it works."
        case .sent: "The whole group can see where you are."
        case .failed: "Please call someone."
        }
    }
}

/// What a rider who asked for help can do next.
struct MyHelpCard: View {
    @Environment(Session.self) private var session
    let live: LiveRide
    let help: LiveRide.Outgoing
    @State private var hospital: NearbyPlace?

    var body: some View {
        if let (rider, meters) = nearest {
            Row("\(live.name(of: rider)) is closest", "\(meters.asDistance) from you") {
                RiderPicture(rider: rider, photo: live.photo(of: rider), size: 46)
            }
            .box()
        }
        if let hospital {
            Row(
                .hospital, "Nearest hospital",
                "\(hospital.name), \(hospital.distanceM.asDistance)"
            ) {
                if let way = GoogleMaps.way(through: [hospital.place.point]) {
                    Link(destination: way) { RoundIcon(icon: .navigation) }
                        .accessibilityLabel("Way to the hospital")
                }
            }
            .box(padding: 12)
        }
        WalkieView(live: live)
        if let call = URL(string: "tel:112") {
            Link(destination: call) {
                HStack {
                    Symbol(.phone, size: 22)
                    Text("Call 112")
                }
            }
            .buttonStyle(.go(.help))
        }
        AsyncButton { try await live.takeBack(help) } label: { Text("I'm OK now") }
            .buttonStyle(.go(.quiet))
            .task {
                guard let me = live.myPoint else { return }
                hospital = try? await session.api.nearby(.hospital, to: me).first
            }
    }

    private var nearest: (UUID, Double)? {
        guard let me = live.myPoint else { return nil }
        return live.locations.values
            .filter { $0.userId != session.profile?.id && !$0.isOld(at: .now) }
            .map { ($0.userId, $0.point.meters(to: me)) }
            .min { $0.1 < $1.1 }
    }
}

/// Another rider needs fuel, a stop or help.
struct SignalCard: View {
    let signal: Signal
    let name: String
    /// Such as "1.4 km behind you".
    let away: String?
    let point: Point?
    let onShow: (Point) -> Void
    /// Only for the host.
    let onContacts: (() -> Void)?
    let onHide: () -> Void

    var body: some View {
        let isHelp = signal.kind == .help
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Symbol(signal.kind.icon)
                    .foregroundStyle(
                        isHelp ? AnyShapeStyle(Theme.help) : AnyShapeStyle(Theme.onMain))
                    .frame(width: 48, height: 48)
                    .background(
                        isHelp ? AnyShapeStyle(.white) : AnyShapeStyle(Theme.main), in: .circle)
                VStack(alignment: .leading, spacing: 2) {
                    Text(signal.kind.message(from: name)).text(.strong)
                    Text(facts).text(.small)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
                Button(action: onHide) { Symbol(.close, size: 20).frame(width: 44, height: 44) }
                    .buttonStyle(.press)
                    .accessibilityLabel("Dismiss")
            }
            if isHelp {
                HStack(spacing: 8) {
                    if let point {
                        action("Show") { onShow(point) }
                        if let way = GoogleMaps.way(through: [point]) {
                            action("Way there") { UIApplication.shared.open(way) }
                        }
                    }
                    if let onContacts { action("Contacts", onContacts) }
                }
            }
        }
        .foregroundStyle(isHelp ? AnyShapeStyle(.white) : AnyShapeStyle(Theme.ink))
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(
            isHelp ? AnyShapeStyle(Theme.help) : AnyShapeStyle(Theme.card),
            in: .rect(cornerRadius: 26))
        .lifted()
    }

    private var facts: String {
        let time = signal.createdAt.formatted(.relative(presentation: .named))
        return away.map { "\($0), \(time)" } ?? time
    }

    private func action(_ name: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(name).text(.strong)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, minHeight: 46)
                .background(.white.opacity(0.2), in: .capsule)
        }
        .buttonStyle(.press)
    }
}

/// The people to call for a rider who asked for help. Only the host can see them.
struct EmergencyContactsView: View {
    @Environment(Session.self) private var session
    let riderId: UUID
    let name: String
    let rideId: UUID

    @State private var contacts: [Contact]?
    @State private var error: (any Error)?

    var body: some View {
        Page("Contacts of \(name)", leave: .close) {
            if let contacts {
                if contacts.isEmpty {
                    Nothing(.phone, "No contacts", "\(name) hasn't added anyone to call.")
                }
                ForEach(contacts) { contact in
                    if let url = URL(string: "tel:\(contact.phone)") {
                        Link(destination: url) { Row(.phone, contact.name, contact.phone).box() }
                            .buttonStyle(.press)
                    }
                }
            } else {
                Waiting()
            }
        }
        .task {
            do {
                contacts = try await session.api.emergencyContacts(of: riderId, in: rideId)
            } catch {
                self.error = error
            }
        }
        .errorAlert($error)
    }
}
