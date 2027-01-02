import SwiftUI

/// One ride. What it shows depends on whether this rider is the host, is in the ride,
/// or is still outside.
struct RideView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    let source: Source

    @State private var ride: Ride?
    @State private var route: Route?
    @State private var sheet: Sheet?
    @State private var question: Question?
    @State private var isMapOpen = false
    @State private var live: LiveRide?
    @State private var error: (any Error)?

    /// How the rider got here.
    enum Source: Hashable {
        case ride(UUID)
        case invite(InviteCode)
    }

    private enum Sheet: String, Identifiable {
        case edit, recap, qrCode, invite, costs
        var id: Self { self }
    }

    var body: some View {
        PhotoPage(
            picture: ride?.summary.scenery, title: ride?.summary.title ?? "Ride", tags: tags,
            detail: ride.map {
                "Hosted by \(isHost ? "you" : $0.summary.hostName ?? "a deleted rider")"
            }
        ) {
            if let ride {
                if let details = ride.details {
                    inside(ride.summary, details)
                } else {
                    outside(ride.summary)
                }
            } else if error == nil {
                Waiting()
            } else {
                Nothing(icon: .offline, title: "Can't show this ride", text: "Please try again.") {
                    Button("Try again") { Task { await load() } }.buttonStyle(.go(.quiet))
                }
            }
        } actions: {
            if inviteCode != nil {
                RoundButton(icon: .share, name: "Share invite", floats: true) { sheet = .qrCode }
            }
            if let more {
                RoundButton(icon: .more, name: "More", floats: true) { question = more }
            }
        } footer: {
            if let ride { buttons(ride.summary, ride.details) }
        }
        .sheet(item: $sheet) { sheet in
            if let ride, let details = ride.details {
                switch sheet {
                case .edit:
                    EditRideView(ride: ride.summary, details: details) { change($0) }
                case .recap:
                    RecapView(ride: ride.summary, myDistance: myDistance)
                case .qrCode:
                    if let inviteCode { InviteQR(ride: ride.summary, code: inviteCode) }
                case .invite:
                    InviteRidersView(
                        rideId: ride.summary.id, members: Set(details.members.map(\.userId)))
                case .costs:
                    CostsView(ride: ride.summary, members: details.members)
                }
            }
        }
        .fullScreenCover(isPresented: $isMapOpen) { RoadMap(map: map) }
        .fullScreenCover(item: $live, onDismiss: { Task { await load() } }) { LiveView(live: $0) }
        .ask($question)
        .errorAlert($error)
        .task { await load() }
        .onChange(of: phase) { if phase == .active { Task { await load() } } }
    }

    private var tags: [String] {
        guard let ride = ride?.summary else { return [] }
        return [ride.statusLabel, ride.isOver ? nil : ride.startsAt.asRideDate()].compactMap(\.self)
    }

    private var isHost: Bool { ride?.summary.hostId == session.profile?.id }
    private var inviteCode: InviteCode? {
        guard let ride, !ride.summary.isOver else { return nil }
        return ride.details?.inviteCode.flatMap(InviteCode.init)
    }
    private var myDistance: Int? {
        ride?.details?.members.first { $0.userId == session.profile?.id }?.distanceM
    }

    // MARK: - Map

    private var map: VelocityMap {
        let line = route?.line ?? []
        let places = ride?.details?.route ?? [ride?.summary.roughEnd].compactMap(\.self)
        return VelocityMap(
            focus: places.isEmpty
                ? .country
                : places.count == 1
                    ? .place(places[0], zoom: 8.5) : .places(line.isEmpty ? places : line),
            markers: ride.map(Self.markers) ?? [], line: line)
    }

    /// The start, the stops and the destination. Riders who aren't in the ride only see
    /// roughly where it goes.
    static func markers(of ride: Ride) -> [MapMarker] {
        if let details = ride.details {
            return [
                MapMarker(
                    id: "start", point: details.start.point, anchor: .bottom,
                    name: "Start: \(details.start.name)", order: 1
                ) { Bubble(icon: .pin, text: details.start.name) }
            ] + LiveView.places(of: details)
        }
        guard let end = ride.summary.roughEnd else { return [] }
        let name = ride.summary.endArea ?? ride.summary.title
        return [
            MapMarker(id: "end", point: end, anchor: .bottom, name: "Goes to \(name)") {
                Bubble(icon: .flag, text: name)
            }
        ]
    }

    /// The road of the ride. Tapping it opens the large map.
    private var road: some View {
        VStack(alignment: .leading, spacing: 6) {
            map.covered(top: 56, bottom: 8)
                // The page scrolls, also where the map is.
                .allowsHitTesting(false)
                .accessibilityHidden(true)
                .overlay {
                    Button { isMapOpen = true } label: { Color.clear.contentShape(.rect) }
                        .accessibilityLabel("Open the map")
                }
                .frame(height: 210)
                .clipShape(.rect(cornerRadius: 26))
            if route != nil { MapCredit().padding(.leading, 6) }
        }
    }

    // MARK: - For riders in the ride

    @ViewBuilder
    private func inside(_ ride: RideSummary, _ details: Ride.Details) -> some View {
        if let count = details.requestCount, count > 0, !ride.isOver {
            NavigationLink { RequestsView(rideId: ride.id) } label: {
                Row(opening: .addRider, HomeView.joinText(count)).box()
            }
            .buttonStyle(.press)
        }
        if ride.status == .ended {
            RideResults(ride: ride, members: details.members, myDistance: myDistance)
        } else {
            numbers(ride)
        }
        places(ride, details)
        road
        NavigationLink {
            RidersView(ride: ride, members: details.members) { change($0) }
        } label: {
            Row(
                ride.isOver ? ride.riders : "\(ride.riderCount) of \(ride.maxRiders) in",
                ride.isOver ? nil : ride.placesLeft.asSentence
            ) {
                EmptyView()
            } end: {
                HelmetStack(members: details.members)
                Forward()
            }
            .box(padding: 13)
        }
        .buttonStyle(.press)
        .accessibilityIdentifier("riders")
        if let requirements = ride.requirements, !ride.isOver {
            Row(.motorbike, "Good for", requirements).box()
        }
    }

    private func numbers(_ ride: RideSummary) -> some View {
        var facts = [Fact]()
        if let meters = route?.meters.asDistance ?? ride.roadKm.map({ ($0 * 1000).asDistance }) {
            facts.append(Fact(.route, meters))
        }
        if let route {
            facts.append(Fact(.clock, route.seconds.asRideTime))
        } else {
            facts.append(Fact(.users, ride.placesLeft))
        }
        facts.append(Fact(.gauge, (ride.pace ?? .relaxed).name))
        return Tiles(facts: facts)
    }

    /// The exact places. Tapping one opens the way there.
    private func places(_ ride: RideSummary, _ details: Ride.Details) -> some View {
        let stops = details.stops ?? []
        return VStack(alignment: .leading, spacing: 0) {
            place(
                .pin, details.start, "Meet here",
                ride.startsAt.formatted(date: .omitted, time: .shortened))
            ForEach(Array(stops.enumerated()), id: \.offset) { index, stop in
                Line()
                place(.coffee, stop, "Stop", arrival(ride, leg: index))
            }
            Line()
            place(.flag, details.end, "Destination", arrival(ride, leg: stops.count))
            if route != nil, !ride.isOver {
                Line()
                Text("The times are without breaks.").note()
                    .padding(.horizontal, 12)
                    .padding(.vertical, 11)
            }
        }
        .box(padding: 4)
    }

    private func place(_ icon: Icon, _ place: Place, _ kind: String, _ time: String?) -> some View {
        Button {
            if let way = GoogleMaps.way(through: [place.point]) { UIApplication.shared.open(way) }
        } label: {
            HStack(spacing: 14) {
                Symbol(icon, size: 22)
                Text(place.name).font(.hanken("Medium", 16, .body))
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if let time {
                    Text(time).text(.strong)
                } else {
                    Symbol(.navigation, size: 18).foregroundStyle(Theme.dim)
                }
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 54)
        }
        .buttonStyle(.press)
        .accessibilityValue(kind)
        .accessibilityHint("Shows the way in Google Maps")
    }

    /// When the group gets to the end of a part of the road.
    private func arrival(_ ride: RideSummary, leg: Int) -> String? {
        guard let route, leg < route.legs.count, !ride.isOver else { return nil }
        let seconds = route.legs.prefix(leg + 1).reduce(0) { $0 + $1.seconds }
        return (ride.startedAt ?? ride.startsAt).addingTimeInterval(seconds)
            .formatted(date: .omitted, time: .shortened)
    }

    // MARK: - For riders who aren't in it

    @ViewBuilder
    private func outside(_ ride: RideSummary) -> some View {
        numbers(ride)
        Row(
            ride.hostName ?? "Deleted rider",
            ["Host", ride.areas, ride.clubName].compactMap(\.self).joined(separator: ", ")
        ) {
            Helmet(rider: ride.hostId)
        }
        .box(padding: 13)
        if let requirements = ride.requirements {
            Row(.motorbike, "Good for", requirements).box()
        }
        if ride.roughEnd != nil { road }
        Text(explanation(ride)).note().padding(.horizontal, 6)
    }

    private func explanation(_ ride: RideSummary) -> String {
        switch ride.myStatus {
        case .declined, .removed: "The host said no to your request for this ride."
        case .requested: "The host will answer soon. You'll get a notification."
        default:
            ride.invited == true
                ? "After joining, you'll see the exact places and the riders."
                : "If the host approves, you'll see the exact places and the riders."
        }
    }

    // MARK: - Buttons

    @ViewBuilder
    private func buttons(_ ride: RideSummary, _ details: Ride.Details?) -> some View {
        if details != nil {
            switch ride.status {
            case .live:
                VStack(spacing: 8) {
                    Button("Open live map") { live = session.goLive(ride.id) }.buttonStyle(.go())
                    Text("Shares your location with this group, also when the screen is off, until "
                        + "the ride ends or you stop sharing.")
                        .note().multilineTextAlignment(.center)
                }
            case .scheduled:
                if isHost {
                    HStack(spacing: 9) {
                        Button("Invite riders") { sheet = .invite }.buttonStyle(.go(.quiet))
                        Button("Start ride") { question = start }.buttonStyle(.go())
                    }
                }
            case .ended:
                HStack(spacing: 9) {
                    Button("Split the costs") { sheet = .costs }.buttonStyle(.go(.quiet))
                    Button("Share your ride") { sheet = .recap }.buttonStyle(.go())
                }
            case .cancelled:
                EmptyView()
            }
        } else if !ride.isOver {
            switch ride.myStatus {
            case .requested:
                AsyncButton { try await leave() } label: { Text("Take back request") }
                    .buttonStyle(.go(.quiet))
            case .declined, .removed:
                EmptyView()
            default:
                JoinButtons(ride: ride, code: code) { change($0) } onDecline: { dismiss() }
            }
        }
    }

    /// Everything that isn't needed often.
    private var more: Question? {
        guard let ride = ride?.summary, self.ride?.details != nil else { return nil }
        var choices: [Question.Choice] = []
        if isHost, ride.status == .scheduled {
            choices.append(.open("Edit ride", .pencil) { sheet = .edit })
        }
        if ride.status == .scheduled || ride.status == .live {
            if isHost, ride.status == .live {
                choices.append(.open("Invite riders", .addRider) { sheet = .invite })
            }
            choices.append(.open("Split the costs", .money) { sheet = .costs })
        }
        if isHost, ride.status == .scheduled {
            choices.append(.open("Cancel ride", .trash) { question = cancel })
        } else if isHost, ride.status == .live {
            choices.append(.open("End ride", .flag) { question = end })
        } else if !isHost, !ride.isOver {
            choices.append(.open("Leave ride", .logOut) { question = leaving })
        }
        return choices.isEmpty ? nil : Question(title: ride.title, choices: choices, cancel: "Close")
    }

    private var start: Question {
        Question(
            title: "Start the ride?",
            text: "Everyone gets a notification, and can share their location with the group.",
            choices: [.work("Start ride") { try await act(.start) }])
    }

    private var end: Question {
        Question(
            title: "End the ride for everyone?", text: "Nobody shares their location after that.",
            choices: [
                .work("End ride") {
                    try await act(.end)
                    if session.live?.rideId == ride?.summary.id { session.live?.stop() }
                }
            ])
    }

    private var cancel: Question {
        Question(
            title: "Cancel the ride?", text: "Everyone gets a notification. This can't be undone.",
            choices: [.work("Cancel ride") { try await act(.cancel) }], cancel: "Keep it")
    }

    private var leaving: Question {
        Question(
            title: "Leave the ride?", text: "To come back, you'll have to ask the host again.",
            choices: [.work("Leave ride") { try await leave() }], cancel: "Stay")
    }

    // MARK: - Loading

    private var code: InviteCode? {
        if case .invite(let code) = source { code } else { nil }
    }

    private func act(_ action: APIClient.RideAction) async throws {
        guard let id = ride?.summary.id else { return }
        change(try await session.api.change(id, action))
    }

    /// Goes back afterwards, because a private ride can't be seen from outside.
    private func leave() async throws {
        guard let id = ride?.summary.id else { return }
        try await session.api.leave(id)
        dismiss()
    }

    private func change(_ new: Ride) {
        if new.details?.route != ride?.details?.route { route = nil }
        ride = new
        Task { await loadRoute() }
    }

    private func load() async {
        do {
            change(try await fetch())
        } catch {
            self.error = error
        }
    }

    private func loadRoute() async {
        guard let ride, let places = ride.details?.route, route == nil else { return }
        // Without it the map still shows the places.
        let found = try? await session.api.route(of: ride.summary.id, through: places)
        if places == self.ride?.details?.route { route = found }
    }

    private func fetch() async throws -> Ride {
        switch source {
        case .ride(let id):
            return try await session.api.ride(id)
        case .invite(let code):
            let summary = try await session.api.invite(code)
            let isInside = summary.myStatus == .approved
            return isInside
                ? try await session.api.ride(summary.id) : Ride(summary: summary, details: nil)
        }
    }
}

/// The road on the whole screen, to look at it closely.
private struct RoadMap: View {
    @Environment(\.dismiss) private var dismiss
    let map: VelocityMap

    var body: some View {
        map.covered(top: 150, bottom: 60)
            .ignoresSafeArea()
            .overlay(alignment: .topTrailing) {
                RoundButton(icon: .close, name: "Close", floats: true) { dismiss() }
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
            }
            .velocityLook()
    }
}

/// How a rider gets into a ride: which bike they bring, and what the host asks.
struct JoinButtons: View {
    @Environment(Session.self) private var session
    let ride: RideSummary
    var code: InviteCode?
    let onAsked: (Ride) -> Void
    var onDecline: (() -> Void)?

    @State private var bikeId: UUID?
    @State private var question: Question?
    @State private var isAnswering = false

    var body: some View {
        let isInvited = ride.invited == true
        VStack(spacing: 10) {
            if ride.riderCount >= ride.maxRiders {
                Text("This ride is full.").foregroundStyle(Theme.dim)
            } else {
                AsyncButton { try await begin() } label: {
                    Text(isInvited ? "Join ride" : "Ask to join")
                }
                .buttonStyle(.go())
            }
            if isInvited, let onDecline {
                AsyncButton {
                    try await session.api.declineInvite(to: ride.id)
                    onDecline()
                } label: {
                    Text("I can't come")
                }
                .buttonStyle(.go(.quiet))
            }
        }
        .ask($question)
        .sheet(isPresented: $isAnswering) {
            if let form = ride.joinForm {
                JoinRequestForm(form: form, hostName: ride.hostName ?? "the host") {
                    try await ask($0)
                }
            }
        }
    }

    /// Riders with one bike don't have to choose.
    private func begin() async throws {
        let bikes = session.profile?.bikes ?? []
        if bikes.count > 1 {
            question = Question(
                title: "Which bike?",
                choices: bikes.map { bike in
                    choice("\(bike.make) \(bike.model)", bike.id)
                } + [choice("Not decided", nil)])
        } else {
            bikeId = bikes.first?.id
            if ride.joinForm == nil { try await ask(nil) } else { isAnswering = true }
        }
    }

    private func choice(_ name: String, _ id: UUID?) -> Question.Choice {
        if ride.joinForm == nil {
            .work(name, kind: .quiet) {
                bikeId = id
                try await ask(nil)
            }
        } else {
            .open(name) {
                bikeId = id
                isAnswering = true
            }
        }
    }

    private func ask(_ answers: JoinAnswers?) async throws {
        onAsked(
            try await session.api.askToJoin(ride.id, code: code, bikeId: bikeId, answers: answers))
        // So the rider hears it when the host answers.
        Task { await Notifications.ask() }
    }
}
