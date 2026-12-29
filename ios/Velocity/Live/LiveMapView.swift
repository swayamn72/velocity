import MapKit
import SwiftUI

/// The group on the map, with buttons for fuel, stop and help.
struct LiveMapView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let live: LiveRide

    /// Automatic keeps everyone in view until the rider moves the map.
    @State private var camera = MapCameraPosition.automatic
    @State private var isAskingHelp = false
    @State private var isStopping = false
    @State private var contactsOf: Signal?
    @State private var isChoosingRegroup = false
    @State private var isLookingNearby = false
    @State private var route: Route?
    @State private var error: (any Error)?

    var body: some View {
        NavigationStack {
            Group {
                if case .over(let reason) = live.state { goodbye(reason) } else { map }
            }
            .navigationTitle(live.ride?.summary.title ?? "Live map")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
                if !live.isOver {
                    ToolbarItem(placement: .primaryAction) {
                        Button("Stop sharing") { isStopping = true }
                    }
                }
            }
        }
        .task(id: live.ride?.details?.route) {
            if let points = live.ride?.details?.route {
                route = await RouteFinder.route(through: points)
            }
        }
        .crashCheck(live)
        .sensoryFeedback(.warning, trigger: live.signals.first?.id)
        .sensoryFeedback(.success, trigger: live.outgoing.last { $0.state == .sent }?.id) {
            $1 != nil
        }
        .confirmationDialog(
            "Ask the group for help?", isPresented: $isAskingHelp, titleVisibility: .visible
        ) {
            Button("Send help", role: .destructive) { live.send(.help) }
        } message: {
            Text("Everyone in the ride is told where you are, "
                + "and the host can see your emergency contacts.")
        }
        .confirmationDialog(
            "Stop sharing your location?", isPresented: $isStopping, titleVisibility: .visible
        ) {
            Button("Stop sharing", role: .destructive) {
                live.stop()
                dismiss()
            }
        } message: {
            Text("You also won't get signals from the group. You stay in the ride.")
        }
        .sheet(isPresented: $isChoosingRegroup) {
            PlacePicker(title: "Regroup at", near: live.ride?.details?.regroup) { place in
                setRegroup(place)
            }
        }
        .sheet(isPresented: $isLookingNearby) {
            NavigationStack {
                NearbyView().toolbar { Button("Done") { isLookingNearby = false } }
            }
        }
        .errorAlert($error)
        .sheet(item: $contactsOf) {
            EmergencyContactsView(
                riderId: $0.userId, name: live.name(of: $0.userId), rideId: live.rideId)
        }
    }

    private var map: some View {
        // Redraws now and then, so that old locations fade.
        TimelineView(.periodic(from: .now, by: 15)) { time in
            Map(position: $camera) {
                if let route {
                    MapPolyline(coordinates: route.line).stroke(.blue.opacity(0.7), lineWidth: 5)
                }
                StopMarkers(stops: live.ride?.details?.stops ?? [])
                UserAnnotation()
                ForEach(others) { location in
                    Annotation(
                        live.name(of: location.userId), coordinate: location.point.coordinate
                    ) {
                        RiderMarker(
                            name: live.name(of: location.userId), heading: location.heading,
                            isOld: location.isOld(at: time.date))
                    }
                }
                if let regroup = live.ride?.details?.regroup {
                    Marker(
                        "Regroup", systemImage: "person.3.fill",
                        coordinate: regroup.point.coordinate
                    )
                    .tint(.green)
                }
                if let end = live.ride?.details?.end {
                    Marker(
                        "Destination", systemImage: "flag.checkered",
                        coordinate: end.point.coordinate)
                }
            }
            .safeAreaInset(edge: .top) { notices(at: time.date) }
            .safeAreaInset(edge: .bottom) { controls }
            .onChange(of: time.date) { live.checkGroup() }
        }
    }

    private var others: [LiveLocation] {
        live.locations.values
            .filter { $0.userId != session.profile?.id }
            .sorted { $0.userId.uuidString < $1.userId.uuidString }
    }

    private func notices(at now: Date) -> some View {
        VStack(spacing: 8) {
            switch live.state {
            case .connecting: Notice("Connecting…", "antenna.radiowaves.left.and.right")
            case .reconnecting: Notice("No connection. Trying again…", "wifi.slash")
            default: EmptyView()
            }
            if !live.isLocationAllowed {
                Notice("The group can't see you. Allow location in Settings.", "location.slash")
            }
            ForEach(live.outgoing) { signal in
                HStack {
                    Label(signal.message, systemImage: signal.symbol)
                    Spacer()
                    Button(signal.state == .sending ? "Cancel" : "OK") { live.cancel(signal) }
                }
                .noticeStyle()
            }
            ForEach(live.visibleSignals(at: now).prefix(3)) { row(for: $0) }
            ForEach(live.separated.sorted { $0.value > $1.value }.prefix(2), id: \.key) { rider in
                separatedRow(rider.key, meters: rider.value)
            }
            if let regroup = live.ride?.details?.regroup { regroupRow(regroup) }
        }
        .padding(.horizontal)
    }

    private func row(for signal: Signal) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Image(systemName: signal.kind.symbol)
                    .foregroundStyle(signal.kind == .help ? .red : .primary)
                VStack(alignment: .leading) {
                    Text(signal.kind.message(from: live.name(of: signal.userId))).bold()
                    Text(signal.createdAt, format: .relative(presentation: .named))
                        .font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Button("Dismiss", systemImage: "xmark") { live.dismiss(signal) }
                    .labelStyle(.iconOnly)
                    .frame(width: 44, height: 44)
            }
            HStack {
                // Where the rider is now, or else where they asked for help.
                if let point = live.locations[signal.userId]?.point ?? signal.point {
                    Button("Show on map") {
                        camera = .region(
                            MKCoordinateRegion(
                                center: point.coordinate,
                                latitudinalMeters: 800, longitudinalMeters: 800))
                    }
                }
                if signal.kind == .help, live.ride?.summary.hostId == session.profile?.id {
                    Button("Emergency contacts") { contactsOf = signal }
                }
            }
            .buttonStyle(.bordered)
        }
        .noticeStyle()
    }

    private func separatedRow(_ rider: UUID, meters: Double) -> some View {
        let distance = meters.asDistance
        let text = rider == session.profile?.id
            ? "You're \(distance) from the group"
            : "\(live.name(of: rider)) is \(distance) from the group"
        return Notice(text, "arrow.left.and.right")
    }

    private func regroupRow(_ place: Place) -> some View {
        HStack {
            Label("Regroup at \(place.name)", systemImage: "person.3.fill")
            Spacer()
            if live.canRegroup {
                Button("Clear") { setRegroup(nil) }
            } else {
                Button("Directions") { place.openDirections() }
            }
        }
        .noticeStyle()
    }

    private func setRegroup(_ place: Place?) {
        Task {
            do { try await live.setRegroup(place) } catch { self.error = error }
        }
    }

    private var controls: some View {
        VStack(spacing: 12) {
            HStack {
                Button("Group", systemImage: "person.3") { camera = .automatic }
                Button("Nearby", systemImage: "wrench.and.screwdriver") {
                    isLookingNearby = true
                }
                if live.canRegroup {
                    Button("Regroup", systemImage: "mappin.and.ellipse") {
                        isChoosingRegroup = true
                    }
                }
            }
            .buttonStyle(.bordered)
            // Large, because riders wear gloves.
            HStack(spacing: 12) {
                signalButton(.fuel) { live.send(.fuel) }
                signalButton(.stop) { live.send(.stop) }
                signalButton(.help) { isAskingHelp = true }.tint(.red)
            }
        }
        .padding()
        .frame(maxWidth: .infinity)
        .background(.background)
    }

    private func signalButton(_ kind: SignalKind, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: kind.symbol).font(.title2)
                Text(kind.label).font(.headline)
            }
            .frame(maxWidth: .infinity, minHeight: 64)
        }
        .buttonStyle(.borderedProminent)
    }

    private func goodbye(_ reason: LiveRide.Reason) -> some View {
        let title = switch reason {
        case .ended: "The ride has ended"
        case .removed: "You're no longer in this ride"
        case .openedElsewhere: "The live map was opened again"
        case .stopped: "You stopped sharing"
        }
        return ContentUnavailableView(
            title, systemImage: "location.slash",
            description: Text("Your location is no longer shared."))
    }
}

private extension LiveRide.Outgoing {
    var message: String {
        switch state {
        case .sending: "Sending \(kind.label)…"
        case .sent: "\(kind.label) sent to the group"
        case .failed: "\(kind.label) wasn't sent"
        }
    }

    var symbol: String {
        switch state {
        case .sending: "arrow.up.circle"
        case .sent: "checkmark.circle.fill"
        case .failed: "exclamationmark.circle"
        }
    }
}

private struct RiderMarker: View {
    let name: String
    let heading: Int?
    let isOld: Bool

    var body: some View {
        Text(name.prefix(1).uppercased())
            .font(.headline)
            .foregroundStyle(.white)
            .frame(width: 36, height: 36)
            .background(isOld ? Color.gray : .blue, in: .circle)
            .overlay { Circle().stroke(.white, lineWidth: 2) }
            .overlay {
                if let heading, !isOld {
                    Image(systemName: "arrowtriangle.up.fill")
                        .font(.caption)
                        .foregroundStyle(.blue)
                        .offset(y: -26)
                        .rotationEffect(.degrees(Double(heading)))
                }
            }
            .opacity(isOld ? 0.7 : 1)
            .accessibilityLabel(isOld ? "\(name), no signal" : name)
    }
}

private struct Notice: View {
    let text: String
    let symbol: String

    init(_ text: String, _ symbol: String) {
        self.text = text
        self.symbol = symbol
    }

    var body: some View {
        Label(text, systemImage: symbol)
            .frame(maxWidth: .infinity, alignment: .leading)
            .noticeStyle()
    }
}

private extension View {
    func noticeStyle() -> some View {
        padding(12).background(.background, in: .rect(cornerRadius: 12))
    }
}

struct EmergencyContactsView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let riderId: UUID
    let name: String
    let rideId: UUID

    @State private var contacts: [Contact]?
    @State private var error: (any Error)?

    var body: some View {
        NavigationStack {
            List(contacts ?? []) { contact in
                if let url = URL(string: "tel:\(contact.phone)") {
                    Link(destination: url) {
                        LabeledContent(contact.name, value: contact.phone)
                    }
                }
            }
            .overlay {
                if let contacts, contacts.isEmpty {
                    ContentUnavailableView(
                        "\(name) hasn't added any contacts", systemImage: "person.slash")
                }
            }
            .navigationTitle("Contacts of \(name)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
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
}
