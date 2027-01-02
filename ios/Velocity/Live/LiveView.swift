import SwiftUI

/// The screen for the road: the next turn, the group on the map, and large buttons to talk
/// and to ask for fuel, a stop or help.
struct LiveView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let live: LiveRide

    /// What the map shows until the rider moves it.
    private enum Look { case me, group, free }

    @State private var look = Look.me
    @State private var focus = MapFocus.country
    @State private var focusCount = 0
    @State private var question: Question?
    @State private var contactsOf: Signal?
    @State private var isChoosingRegroup = false
    @State private var isLookingNearby = false
    @State private var isShowingRiders = false
    @State private var error: (any Error)?

    var body: some View {
        Group {
            if case .over(let reason) = live.state {
                goodbye(reason)
            } else {
                // Redraws now and then, so that old locations fade.
                TimelineView(.periodic(from: .now, by: 15)) { time in
                    page(at: time.date).onChange(of: time.date) { live.checkGroup() }
                }
            }
        }
        .crashCheck(live)
        .sensoryFeedback(.warning, trigger: live.signals.first?.id)
        .sensoryFeedback(.success, trigger: live.outgoing.last { $0.state == .sent }?.id) {
            $1 != nil
        }
        .fullScreenCover(isPresented: $isChoosingRegroup) {
            PlacePicker(title: "Regroup at", near: live.ride?.details?.regroup?.point ?? live.myPoint) {
                setRegroup($0)
            }
        }
        .sheet(isPresented: $isShowingRiders) { GroupList(live: live) { show($0) } }
        .fullScreenCover(isPresented: $isLookingNearby) { NearbyView(leave: .close) }
        .sheet(item: $contactsOf) {
            EmergencyContactsView(
                riderId: $0.userId, name: live.name(of: $0.userId), rideId: live.rideId)
        }
        .ask($question)
        .errorAlert($error)
        .onChange(of: live.myPoint, initial: true) { follow() }
        .onChange(of: live.locations.isEmpty) { follow() }
        // The screen must not go dark while the rider reads the next turn.
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }

    private var details: Ride.Details? { live.ride?.details }
    private var isHost: Bool { live.ride?.summary.hostId == session.profile?.id }

    private func page(at now: Date) -> some View {
        MapPage(map: map(at: now), freeMap: 150) {
            VStack(spacing: 10) {
                if let help = live.myHelp {
                    HelpBanner(state: help.state)
                } else if let guide = live.guide {
                    TurnCard(guide: guide, speaker: live.speaker)
                }
                notices(at: now)
            }
        } content: {
            if let help = live.myHelp {
                MyHelpCard(live: live, help: help)
            } else {
                controls(at: now)
            }
        }
        .leftMapButton(
            RoundButton(icon: .down, name: "Close the map", size: 52, floats: true) { dismiss() }
        )
        .mapButtons {
            RoundButton(
                icon: look == .me ? .users : .locate,
                name: look == .me ? "Show the whole group" : "Show where I am", size: 52,
                floats: true
            ) {
                look = look == .me ? .group : .me
                focusCount += 1
                follow()
            }
        }
    }

    // MARK: - Map

    private var others: [LiveLocation] {
        live.locations.values
            .filter { $0.userId != session.profile?.id }
            .sorted { $0.userId.uuidString < $1.userId.uuidString }
    }

    private func follow() {
        switch look {
        case .free:
            break
        case .me:
            if let me = live.myPoint {
                focus = .follow(me, heading: live.myHeading)
            } else {
                showGroup()
            }
        case .group:
            showGroup()
        }
    }

    private func showGroup() {
        let riders = live.locations.values.filter { !$0.isOld(at: .now) }.map(\.point)
        let places = riders + [live.myPoint].compactMap(\.self)
        focus = .places(places.isEmpty ? details?.route ?? [] : places)
    }

    private func show(_ point: Point) {
        look = .free
        focus = .place(point, zoom: 15)
        focusCount += 1
    }

    private func map(at now: Date) -> VelocityMap {
        VelocityMap(
            focus: focus, focusCount: focusCount, markers: markers(at: now),
            line: (live.guide?.route ?? live.route)?.line ?? [],
            onDrag: { look = .free })
    }

    private func markers(at now: Date) -> [MapMarker] {
        var markers = Self.places(of: details)
        if let regroup = details?.regroup {
            markers.append(
                MapMarker(
                    id: "regroup", point: regroup.point, anchor: .bottom,
                    name: "Regroup at \(regroup.name)", order: 2
                ) { Bubble(icon: .users, text: "Regroup") })
        }
        for location in others {
            let isOld = location.isOld(at: now)
            let name = live.name(of: location.userId)
            let needsHelp = live.signals.contains {
                $0.userId == location.userId && $0.kind == .help
            }
            let isLeader = location.userId == live.leader
            markers.append(
                MapMarker(
                    id: "rider-\(location.userId)", point: location.point,
                    name: name + (isLeader ? ", leads the ride" : "")
                        + (needsHelp ? ", needs help" : "") + (isOld ? ", no signal" : ""),
                    order: needsHelp ? 6 : 4
                ) {
                    RiderMarker(
                        rider: location.userId, photo: live.photo(of: location.userId),
                        name: name, isLeader: isLeader, isOld: isOld, needsHelp: needsHelp)
                })
        }
        if let me = live.myPoint, let myId = session.profile?.id {
            markers.append(
                MapMarker(id: "me", point: me, name: "You", order: 5) {
                    RiderMarker(
                        rider: myId, photo: session.profile?.photoId, name: "You",
                        isLeader: myId == live.leader, isOld: false,
                        needsHelp: live.myHelp != nil)
                })
        }
        return markers
    }

    /// The stops and the destination.
    static func places(of details: Ride.Details?) -> [MapMarker] {
        guard let details else { return [] }
        let stops = (details.stops ?? []).enumerated().map { index, stop in
            MapMarker(
                id: "stop-\(index)", point: stop.point, name: "Stop: \(stop.name)"
            ) { StopDot() }
        }
        return stops + [
            MapMarker(
                id: "end", point: details.end.point, anchor: .bottom,
                name: "Destination: \(details.end.name)", order: 1
            ) { Bubble(icon: .flag, text: details.end.name) }
        ]
    }

    // MARK: - What is happening

    @ViewBuilder
    private func notices(at now: Date) -> some View {
        switch live.state {
        case .connecting: Row(.radio, "Connecting…").floating()
        case .reconnecting: Row(.offline, "No connection. Trying again…").floating()
        default: EmptyView()
        }
        if !live.isLocationAllowed {
            Row(.pin, "The group can't see you", "Allow location in Settings.").floating()
        }
        ForEach(live.outgoing.filter { $0.kind != .help }) { signal in
            Row(signal.kind.icon, signal.message) {
                Button(signal.state == .sending ? "Cancel" : "OK") { live.cancel(signal) }
                    .buttonStyle(.words)
            }
            .floating()
        }
        ForEach(live.visibleSignals(at: now).prefix(2)) { signal in
            SignalCard(
                signal: signal, name: live.name(of: signal.userId),
                away: live.gap(to: signal.userId)?.text,
                point: live.locations[signal.userId]?.point ?? signal.point,
                onShow: show,
                onContacts: signal.kind == .help && isHost ? { contactsOf = signal } : nil,
                onHide: { live.dismiss(signal) })
        }
        if let regroup = details?.regroup { regroupRow(regroup) }
    }

    private func regroupRow(_ place: Place) -> some View {
        Row(.users, "Regroup at \(place.name)") {
            if live.canRegroup {
                Button("Clear") { setRegroup(nil) }.buttonStyle(.words)
            } else if let way = GoogleMaps.way(through: [place.point]) {
                Link("Way there", destination: way).buttonStyle(.words)
            }
        }
        .floating()
    }

    private func setRegroup(_ place: Place?) {
        Task {
            do { try await live.setRegroup(place) } catch { self.error = error }
        }
    }

    // MARK: - Card

    @ViewBuilder
    private func controls(at now: Date) -> some View {
        HStack(spacing: 10) {
            let news = groupNews(at: now)
            Button { isShowingRiders = true } label: {
                Row(news.text, live.guide?.nextStop(at: now)) {
                    if let rider = news.rider ?? session.profile?.id {
                        RiderPicture(rider: rider, photo: live.photo(of: rider), size: 48)
                    }
                }
                .frame(minHeight: 48)
            }
            .buttonStyle(.press)
            .accessibilityHint("Shows how far away everyone is")
            .accessibilityIdentifier("group")
            RoundButton(icon: .more, name: "More") { question = more }
        }
        WalkieView(live: live)
        // Large, because riders wear gloves.
        HStack(spacing: 9) {
            signalButton(.fuel) { live.send(.fuel) }
            signalButton(.stop) { live.send(.stop) }
            signalButton(.help) { question = askForHelp }
        }
    }

    /// The rider it is about is shown next to it.
    private struct News {
        let text: String
        var rider: UUID?
    }

    /// The one thing about the group that matters most now.
    private func groupNews(at now: Date) -> News {
        let me = session.profile?.id
        if let alone = live.separated.max(by: { $0.value < $1.value }) {
            let distance = alone.value.asDistance
            return News(
                text: alone.key == me
                    ? "You're \(distance) from the group"
                    : "\(live.name(of: alone.key)) is \(distance) from the group",
                rider: alone.key)
        }
        let current = others.filter { !$0.isOld(at: now) }
        var last: (rider: UUID, meters: Double)?
        for rider in current {
            if case .behind(let meters)? = live.gap(to: rider.userId), meters > (last?.meters ?? 0) {
                last = (rider.userId, meters)
            }
        }
        if let last {
            return News(
                text: "\(live.name(of: last.rider)) is \(last.meters.asDistance) behind",
                rider: last.rider)
        }
        guard let first = current.first else {
            return others.isEmpty
                ? News(text: "Only you are on the map")
                : News(text: "The others have no signal", rider: others.first?.userId)
        }
        return News(
            text: current.count == 1
                ? "1 rider is with you" : "\(current.count) riders are with you",
            rider: first.userId)
    }

    private func signalButton(_ kind: SignalKind, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Symbol(kind.icon, size: 29)
                Text(kind.label).text(.strong)
            }
            .frame(maxWidth: .infinity, minHeight: 82)
            .foregroundStyle(kind == .help ? AnyShapeStyle(.white) : AnyShapeStyle(Theme.ink))
            .background(
                kind == .help ? AnyShapeStyle(Theme.help) : AnyShapeStyle(Theme.box),
                in: .rect(cornerRadius: 24))
        }
        .buttonStyle(.press)
    }

    // MARK: - Questions

    private var more: Question {
        var choices: [Question.Choice] = [
            .open("Fuel, food and repair nearby", .fuel) { isLookingNearby = true }
        ]
        if live.canRegroup {
            choices.append(.open("Choose where to regroup", .users) { isChoosingRegroup = true })
        }
        if let details, let way = GoogleMaps.way(through: details.route.suffix(live.guide?.stopsLeft ?? 1)) {
            choices.append(
                .open("See traffic in Google Maps", .navigation) { UIApplication.shared.open(way) })
        }
        choices.append(.open("Stop sharing my location", .pin) { question = stopSharing })
        if isHost { choices.append(.open("End the ride", .flag) { question = endRide }) }
        return Question(title: "On the road", choices: choices, cancel: "Back to the map")
    }

    private var stopSharing: Question {
        Question(
            title: "Stop sharing your location?",
            text: "You also won't get signals from the group. You stay in the ride.",
            choices: [
                .open("Stop sharing", kind: .main) {
                    live.stop()
                    dismiss()
                }
            ])
    }

    private var endRide: Question {
        Question(
            title: "End the ride for everyone?",
            text: "Nobody shares their location after that.",
            choices: [
                .work("End ride") { _ = try await session.api.change(live.rideId, .end) }
            ])
    }

    /// Asks once more, because a wrong tap would worry the whole group.
    private var askForHelp: Question {
        Question(
            title: "Ask the group for help?",
            text: "Everyone in the ride is told where you are, "
                + "and the host can see your emergency contacts.",
            choices: [
                .open("Send help", .help, kind: .help) {
                    live.send(.help)
                    look = .group
                    follow()
                }
            ])
    }

    private func goodbye(_ reason: LiveRide.Reason) -> some View {
        let title = switch reason {
        case .ended: "The ride has ended"
        case .removed: "You're no longer in this ride"
        case .openedElsewhere: "The live map was opened again"
        case .stopped: "You stopped sharing"
        }
        return Page(live.ride?.summary.title ?? "Ride", leave: .close) {
            Nothing(icon: .flag, title: title, text: "Your location is no longer shared.") {
                Button("Back to the ride") { dismiss() }.buttonStyle(.go())
            }
        }
    }
}

extension SignalKind {
    var icon: Icon {
        switch self {
        case .fuel: .fuel
        case .stop: .pause
        case .help: .help
        }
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
}
