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
    @State private var isShowingRiders = false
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
                live.setTrack(route.flatMap(RouteTrack.init))
            }
        }
        .crashCheck(live)
        .sensoryFeedback(.warning, trigger: live.signals.first?.id)
        .sensoryFeedback(.success, trigger: live.outgoing.last { $0.state == .sent }?.id) {
            $1 != nil
        }
        .sheet(isPresented: $isAskingHelp) { HelpSheet { live.send(.help) } }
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
        .sheet(isPresented: $isShowingRiders) { GroupList(live: live) { show($0) } }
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
                    MapPolyline(coordinates: route.line).stroke(Color.accentColor.opacity(0.85), lineWidth: 6)
                }
                StopMarkers(stops: live.ride?.details?.stops ?? [])
                UserAnnotation()
                ForEach(others) { location in
                    Annotation(
                        live.name(of: location.userId), coordinate: location.point.coordinate
                    ) {
                        RiderMarker(
                            rider: location.userId, photo: live.photo(of: location.userId),
                            name: live.name(of: location.userId),
                            heading: location.heading, isLeader: location.userId == live.leader,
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
            // Keeps riders and places from hiding behind the buttons.
            .safeAreaPadding(.trailing, 64)
            .overlay(alignment: .bottomTrailing) { mapButtons.padding(12) }
            .safeAreaInset(edge: .top) { notices(at: time.date) }
            .safeAreaInset(edge: .bottom) { controls(at: time.date) }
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
                    .foregroundStyle(signal.kind == .help ? Theme.help : .primary)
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
                    Button("Show on map") { show(point) }
                }
                if signal.kind == .help, live.ride?.summary.hostId == session.profile?.id {
                    Button("Emergency contacts") { contactsOf = signal }
                }
            }
            .buttonStyle(.pill(.glass, height: 46))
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

    private func show(_ point: Point) {
        camera = .region(
            MKCoordinateRegion(
                center: point.coordinate, latitudinalMeters: 800, longitudinalMeters: 800))
    }

    private func controls(at now: Date) -> some View {
        VStack(spacing: 12) {
            RouteStrip(live: live, now: now) { isShowingRiders = true }
            WalkieView(live: live)
            // Large, because riders wear gloves.
            HStack(spacing: 12) {
                signalButton(.fuel) { live.send(.fuel) }
                signalButton(.stop) { live.send(.stop) }
                signalButton(.help) { isAskingHelp = true }
            }
        }
        .padding()
        .frame(maxWidth: .infinity)
        .background {
            Glow(base: Theme.panel)
                .clipShape(.rect(topLeadingRadius: 32, topTrailingRadius: 32))
                .ignoresSafeArea(edges: .bottom)
        }
    }

    private var mapButtons: some View {
        VStack(spacing: 10) {
            Button("Show the whole group", systemImage: "viewfinder") { camera = .automatic }
            Button("Nearby", systemImage: "wrench.and.screwdriver") { isLookingNearby = true }
            if live.canRegroup {
                Button("Regroup", systemImage: "mappin.and.ellipse") { isChoosingRegroup = true }
            }
        }
        .labelStyle(.iconOnly)
        .buttonStyle(MapButtonStyle())
    }

    private func signalButton(_ kind: SignalKind, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: kind.symbol).font(.title)
                Text(kind.label).font(.headline)
            }
            .frame(maxWidth: .infinity, minHeight: 92)
            .foregroundStyle(
                kind == .help ? AnyShapeStyle(.white) : AnyShapeStyle(Theme.onSolid))
            .background(
                kind == .help ? AnyShapeStyle(Theme.help) : AnyShapeStyle(Theme.solid),
                in: .rect(cornerRadius: 26))
        }
        .buttonStyle(.plain)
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

private struct MapButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.title3.weight(.semibold))
            .frame(width: 52, height: 52)
            .background(Theme.panel.opacity(0.94), in: .circle)
            .contentShape(.circle)
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

private struct RiderMarker: View {
    let rider: UUID
    let photo: UUID?
    let name: String
    let heading: Int?
    let isLeader: Bool
    let isOld: Bool

    var body: some View {
        RiderPicture(rider: rider, photo: photo, size: 46)
            .grayscale(isOld ? 1 : 0)
            .overlay { Circle().stroke(.white, lineWidth: 3) }
            .overlay {
                if let heading, !isOld {
                    Image(systemName: "arrowtriangle.up.fill")
                        .font(.caption)
                        .foregroundStyle(Color.accentColor)
                        .offset(y: -33)
                        .rotationEffect(.degrees(Double(heading)))
                }
            }
            .overlay(alignment: .bottomTrailing) {
                if isLeader {
                    Image(systemName: "star.fill")
                        .font(.caption2)
                        .foregroundStyle(Theme.onGradient)
                        .frame(width: 22, height: 22)
                        .background(Theme.gradient, in: .circle)
                        .overlay { Circle().stroke(.white, lineWidth: 2) }
                        .offset(x: 5, y: 5)
                }
            }
            .opacity(isOld ? 0.7 : 1)
            .accessibilityElement()
            .accessibilityLabel(
                name + (isLeader ? ", leads the ride" : "") + (isOld ? ", no signal" : ""))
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
        padding(14).background(Theme.panel.opacity(0.94), in: .rect(cornerRadius: 22))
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
            GlassList {
                ForEach(contacts ?? []) { contact in
                    if let url = URL(string: "tel:\(contact.phone)") {
                        Link(destination: url) {
                            LabeledContent(contact.name, value: contact.phone)
                        }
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
