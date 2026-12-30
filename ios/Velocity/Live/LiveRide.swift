import Foundation
import Observation

/// A live ride on this phone: the connection, everyone's location and the signals.
/// It belongs to `Session`, not to a screen, so it goes on when the map is closed.
@Observable
final class LiveRide: Identifiable {
    enum State: Equatable {
        case connecting, connected, reconnecting
        case over(Reason)
    }

    enum Reason {
        case ended, removed, openedElsewhere, stopped
    }

    /// A signal from this phone. It stays for a while after it was sent, so the rider sees it.
    struct Outgoing: Identifiable, Equatable {
        let id: UUID
        let kind: SignalKind
        var state = State.sending

        enum State { case sending, sent, failed }
    }

    let rideId: UUID
    let walkie: Walkie
    let speaker = Speaker()
    private(set) var state = State.connecting
    private(set) var ride: Ride?
    private(set) var locations: [UUID: LiveLocation] = [:]
    /// Newest first.
    private(set) var signals: [Signal] = []
    private(set) var outgoing: [Outgoing] = []
    private(set) var isLocationAllowed = true
    /// Riders who fell behind, with their distance in metres to the nearest other rider.
    private(set) var separated: [UUID: Double] = [:]
    private(set) var distance: DistanceMeter
    /// The road that everyone follows, once it is loaded.
    private(set) var route: Route?
    private(set) var track: RouteTrack?
    /// Shows this rider the way. After a wrong turn it leads back, while `route` stays the same.
    private(set) var guide: Guide?
    /// This rider's phone knows better than the backend where it is.
    private(set) var myPoint: Point?
    /// Which way they ride, in degrees from north.
    private(set) var myHeading = 0.0
    /// How far along the road each rider is, in metres. Riders who left the road are not in it.
    private(set) var progress: [UUID: Double] = [:]
    /// Set after a possible crash. Help is sent at this time, unless the rider says they're OK.
    private(set) var crashDeadline: Date?
    /// Signals the rider has swiped away on this phone.
    private(set) var dismissed: Set<UUID> = []

    private let api: APIClient
    private let myId: UUID
    private let openSocket: (URLRequest) -> LiveSocket
    private let retryDelay: Duration
    private let confirmFor: Duration
    private let sharer = LocationSharer()
    private var socket: LiveSocket?
    private var rule = SharingRule()
    private var groupWatch = GroupWatch()
    private var savedMeters = 0.0
    private let crashDetector = CrashDetector()
    private var crashTimer: Task<Void, Never>?
    private var lastFix: Fix?
    private var lastAnswer = Date.now
    private var loop: Task<Void, Never>?
    private var sending: [UUID: Task<Void, Never>] = [:]
    /// The places of `route`, to notice when the host changes them.
    private var routePlaces: [Point] = []
    private var isLoadingRoute = false
    private var offRoadSince: Date?

    init(
        rideId: UUID, myId: UUID, api: APIClient, retryDelay: Duration = .seconds(1),
        confirmFor: Duration = .seconds(60), audio: VoiceAudio,
        openSocket: @escaping (URLRequest) -> LiveSocket
    ) {
        self.rideId = rideId
        self.myId = myId
        self.api = api
        self.retryDelay = retryDelay
        self.confirmFor = confirmFor
        self.openSocket = openSocket
        distance = DistanceLog.load(rideId)
        walkie = Walkie(audio: audio)
        walkie.sendText = { [weak self] in try? await self?.socket?.send(.text($0)) }
        walkie.sendSound = { [weak self] in try? await self?.socket?.send(.sound($0)) }
    }

    var isOver: Bool {
        if case .over = state { true } else { false }
    }

    func start(sharingLocation: Bool = true) {
        loop = Task { await run() }
        guard sharingLocation else { return }
        sharer.onFix = { [weak self] in self?.share($0) }
        sharer.onPermission = { [weak self] in self?.isLocationAllowed = $0 }
        sharer.start()
        crashDetector.onCrash = { [weak self] in self?.askIfOK() }
        crashDetector.start()
        Task { await Notifications.ask() }
    }

    /// The rider no longer wants to share. They stay in the ride.
    func stop() { finish(.stopped) }

    private func finish(_ reason: Reason) {
        guard !isOver else { return }
        walkie.turnOff()
        speaker.stop()
        state = .over(reason)
        sharer.stop()
        crashDetector.stop()
        imOK()
        separated = [:]
        DistanceLog.save(distance, for: rideId)
        Task { await DistanceLog.sendAll(using: api) }
        locations = [:]
        progress = [:]
        socket?.close()
        socket = nil
        for task in sending.values { task.cancel() }
        sending = [:]
        outgoing = []
        loop?.cancel()
    }

    // MARK: - Connection

    /// Connects, and connects again whenever the signal is lost.
    private func run() async {
        var failures = 0
        while !isOver, !Task.isCancelled {
            do {
                // Fetches what was missed. It also renews the access token if it has
                // expired, which the live connection can't do by itself.
                try await reload()
                if isOver { return }
                let socket = openSocket(try api.liveRequest("/rides/\(rideId)/live"))
                self.socket = socket
                rule.reset()
                defer { socket.close() }
                let watcher = watch(socket)
                defer { watcher.cancel() }
                while !isOver {
                    switch try await socket.receive() {
                    case .text(let text): handle(text)
                    case .sound(let data): hear(data)
                    }
                    failures = 0
                }
            } catch APIError.refused("not_found") {
                finish(.removed)
            } catch APIError.refused("wrong_ride_state") {
                finish(.ended)
            } catch {
                // No signal. Try again below.
            }
            if isOver || Task.isCancelled { return }
            socket = nil
            walkie.disconnected()
            state = .reconnecting
            failures += 1
            // 1, 2, 4, 8 and then every 16 seconds, at slightly different moments so that
            // not every phone comes back at once after a problem with the backend.
            let steps = pow(2, Double(min(failures - 1, 4))) * Double.random(in: 0.8...1.2)
            try? await Task.sleep(for: retryDelay * steps)
        }
    }

    private func reload() async throws {
        let ride = try await api.ride(rideId)
        guard let details = ride.details else { return finish(.removed) }
        guard ride.summary.status == .live else { return finish(.ended) }
        let signals = try await api.signals(in: rideId)
        guard !isOver else { return }
        // Something may have arrived over the connection while this was loading.
        let known = Set(signals.map(\.id))
        self.signals = self.signals.filter { !known.contains($0.id) } + signals
        self.signals.sort { $0.createdAt > $1.createdAt }
        if let place = details.regroup, place != self.ride?.details?.regroup, self.ride != nil {
            SignalAlerts.show("Regroup at \(place.name)", id: "regroup-\(rideId)")
        }
        self.ride = ride
        let members = Set(details.members.map(\.userId))
        locations = locations.filter { members.contains($0.key) }
        progress = progress.filter { members.contains($0.key) }
        if !canUseClosedChannel { walkie.choose(.group) }
        Task { await loadRoute(details) }
    }

    /// Without this, a phone that loses signal might not notice for minutes.
    private func watch(_ socket: LiveSocket) -> Task<Void, Never> {
        lastAnswer = .now
        return Task {
            while (try? await Task.sleep(for: .seconds(15))) != nil {
                if Date.now.timeIntervalSince(lastAnswer) > 40 {
                    socket.close()
                    return
                }
                socket.ping { [weak self] in
                    Task { @MainActor in self?.lastAnswer = .now }
                }
            }
        }
    }

    private func handle(_ text: String) {
        lastAnswer = .now
        guard let message = try? APIClient.decoder.decode(LiveMessage.self, from: Data(text.utf8))
        else { return }
        switch message.type {
        case "snapshot":
            state = .connected
            walkie.connected()
            locations = [:]
            add(message.locations)
            // Catches a signal sent just before this connection was ready.
            Task { try? await reload() }
        case "locations":
            add(message.locations)
        case "signal":
            if let signal = message.signal { add(signal) }
        case "signal_over":
            signals.removeAll { $0.id == message.id }
        case "members_changed":
            Task { try? await reload() }
        case "talking":
            if let rider = message.userId, let channel = message.channel {
                walkie.talking(rider, in: channel)
            }
        case "talk_ended":
            if let rider = message.userId, let channel = message.channel {
                walkie.stoppedTalking(rider, in: channel)
            }
        case "talk_allowed":
            walkie.talkAllowed()
        case "talk_refused":
            walkie.talkRefused(by: message.by)
        case "talk_over":
            walkie.talkOver()
        case "ride_ended":
            finish(.ended)
        case "removed":
            finish(.removed)
        case "replaced":
            finish(.openedElsewhere)
        default:
            break
        }
    }

    private func hear(_ data: Data) {
        lastAnswer = .now
        walkie.received(data)
    }

    /// Only when this rider is in it, with someone to talk to.
    var canUseClosedChannel: Bool {
        let inside = (ride?.details?.members ?? []).filter { $0.inClosedChannel == true }
        return inside.count > 1 && inside.contains { $0.userId == myId }
    }

    private func add(_ new: [LiveLocation]?) {
        for location in new ?? [] {
            locations[location.userId] = location
            follow(location)
            // Without its own GPS reading, the phone uses what the backend knows.
            if location.userId == myId, lastFix == nil {
                if let heading = location.heading { myHeading = Double(heading) }
                showWay(from: location.point)
            }
        }
        checkGroup()
    }

    // MARK: - Along the route

    private func loadRoute(_ details: Ride.Details) async {
        guard details.route != routePlaces, !isLoadingRoute else { return }
        isLoadingRoute = true
        defer { isLoadingRoute = false }
        // Without signal it is tried again when the ride is loaded again.
        guard let route = try? await api.route(of: rideId, through: details.route) else { return }
        guard !isOver else { return }
        routePlaces = details.route
        self.route = route
        track = RouteTrack(route)
        progress = [:]
        locations.values.forEach(follow)
        guide = Guide(route: route, names: details.namesAfterStart)
        if let myPoint { showWay(from: myPoint) }
    }

    private func showWay(from point: Point, now: Date = .now) {
        myPoint = point
        if let words = guide?.moved(to: point) { speaker.say(words) }
        guard let guide, guide.isOffRoad else {
            offRoadSince = nil
            return
        }
        // Not at once, because GPS is sometimes wrong for a moment.
        guard let since = offRoadSince else {
            offRoadSince = now
            return
        }
        guard now.timeIntervalSince(since) > 12 else { return }
        offRoadSince = now.addingTimeInterval(20)
        Task { await findNewWay(from: point) }
    }

    /// From here to the places that are left.
    private func findNewWay(from point: Point) async {
        guard let details = ride?.details, let left = guide?.stopsLeft, left > 0 else { return }
        let places = [point] + details.route.suffix(left)
        guard let way = try? await api.route(through: places), !isOver else { return }
        guide = Guide(route: way, names: details.namesAfterStart.suffix(left))
        if let guide, let step = guide.step { speaker.say("New way. \(step.text)") }
    }

    private func follow(_ location: LiveLocation) {
        progress[location.userId] = track?.progress(
            of: location.point, after: progress[location.userId])
    }

    func gap(to rider: UUID) -> Gap? {
        guard let mine = locations[myId], let theirs = locations[rider] else { return nil }
        return Gap(
            mine: progress[myId], theirs: progress[rider],
            straight: mine.point.meters(to: theirs.point))
    }

    /// Empty for a rider who is off the route or without signal.
    func arrival(of rider: UUID?, at now: Date) -> Date? {
        guard let rider, let track, let along = progress[rider],
            let location = locations[rider], !location.isOld(at: now)
        else { return nil }
        return now.addingTimeInterval(track.secondsLeft(from: along))
    }

    /// The lead, or the host when nobody was chosen.
    var leader: UUID? {
        let members = ride?.details?.members ?? []
        return (members.first { $0.role == .lead } ?? members.first { $0.role == .host })?.userId
    }

    /// Also runs while nothing arrives, because the wait before an alert goes on.
    func checkGroup() {
        let before = Set(separated.keys)
        separated = groupWatch.update(Array(locations.values))
        for rider in separated.keys where !before.contains(rider) && rider != myId {
            SignalAlerts.show("\(name(of: rider)) has fallen behind", id: "behind-\(rider)")
        }
    }

    var canRegroup: Bool {
        let role = ride?.details?.members.first { $0.userId == myId }?.role
        return role == .host || role == .lead
    }

    func setRegroup(_ place: Place?) async throws {
        ride = try await api.setRegroup(place, in: rideId)
    }

    // MARK: - My location

    private func share(_ fix: Fix) {
        lastFix = fix
        if fix.speed > 1, fix.course >= 0 { myHeading = fix.course }
        if (0...60).contains(fix.accuracy) { showWay(from: fix.point) }
        distance.add(fix)
        crashDetector.moved(fix)
        // Now and then, in case the app is closed or the phone runs out of battery.
        if distance.meters - savedMeters > 500 {
            savedMeters = distance.meters
            DistanceLog.save(distance, for: rideId)
        }
        guard let socket, state == .connected, rule.shouldSend(fix) else { return }
        struct Message: Encodable {
            let type = "location"
            let lat: Double
            let lng: Double
            let heading: Int?
        }
        let isMoving = fix.speed > 1 && fix.course >= 0
        let message = Message(
            lat: fix.point.lat, lng: fix.point.lng,
            heading: isMoving ? Int(fix.course) % 360 : nil)
        guard let data = try? APIClient.encoder.encode(message) else { return }
        // A lost one doesn't matter, because the next follows in seconds.
        Task { try? await socket.send(.text(String(decoding: data, as: UTF8.self))) }
    }

    // MARK: - Signals

    /// The signals to show on the map: from others, not dismissed, help first.
    /// Fuel and stop are only interesting for a while.
    func visibleSignals(at now: Date = .now) -> [Signal] {
        let shown = signals.filter { signal in
            signal.userId != myId && !dismissed.contains(signal.id)
                && (signal.kind == .help || now.timeIntervalSince(signal.createdAt) < 15 * 60)
        }
        return shown.filter { $0.kind == .help } + shown.filter { $0.kind != .help }
    }

    func dismiss(_ signal: Signal) { dismissed.insert(signal.id) }

    /// Empty for riders who show a helmet.
    func photo(of rider: UUID) -> UUID? {
        ride?.details?.members.first { $0.userId == rider }?.photoId
    }

    func name(of rider: UUID) -> String {
        ride?.details?.members.first { $0.userId == rider }?.displayName ?? "A rider"
    }

    private func add(_ signal: Signal) {
        guard !signals.contains(where: { $0.id == signal.id }) else { return }
        signals.insert(signal, at: 0)
        if signal.userId != myId {
            SignalAlerts.show(
                signal.kind.message(from: name(of: signal.userId)), id: signal.id.uuidString.lowercased())
        }
    }

    /// Keeps trying until the signal arrives, the rider cancels or the ride is over.
    func send(_ kind: SignalKind) {
        let id = UUID()
        outgoing.append(Outgoing(id: id, kind: kind))
        sending[id] = Task {
            var isDone = false
            while !isDone, !Task.isCancelled {
                // The newest known location, but not an old one from before a long gap.
                let fix = lastFix.flatMap { $0.time.timeIntervalSinceNow > -300 ? $0 : nil }
                let point = kind == .help ? fix?.point : nil
                do {
                    try await api.sendSignal(id, kind, at: point, in: rideId)
                    // Tapped twice? One confirmation is enough.
                    outgoing.removeAll { $0.kind == kind && $0.state == .sent }
                    mark(id, as: .sent)
                    isDone = true
                    // Help stays until the rider taps OK.
                    if kind != .help {
                        try? await Task.sleep(for: confirmFor)
                        outgoing.removeAll { $0.id == id }
                    }
                } catch APIError.refused(let reason) where !["internal", "too_many_requests"].contains(reason) {
                    mark(id, as: .failed)
                    isDone = true
                } catch {
                    try? await Task.sleep(for: retryDelay * 3)
                }
            }
            sending[id] = nil
        }
    }

    private func mark(_ id: UUID, as state: Outgoing.State) {
        guard let index = outgoing.firstIndex(where: { $0.id == id }) else { return }
        outgoing[index].state = state
    }

    // MARK: - After a possible crash

    /// Gives the rider half a minute to say they're OK. After that the group is told.
    func askIfOK(wait: TimeInterval = 30) {
        guard crashDeadline == nil, !isOver else { return }
        crashDeadline = .now.addingTimeInterval(wait)
        SignalAlerts.show(
            "Are you OK? Open Velocity, or help is asked in \(Int(wait)) seconds.", id: "crash")
        crashTimer = Task {
            guard (try? await Task.sleep(for: .seconds(wait))) != nil else { return }
            crashDeadline = nil
            send(.help)
        }
    }

    func imOK() {
        crashTimer?.cancel()
        crashTimer = nil
        crashDeadline = nil
    }

    /// Doesn't wait for the countdown.
    func helpNow() {
        imOK()
        send(.help)
    }

    /// This rider asked for help, and hasn't said that they're OK again.
    var myHelp: Outgoing? {
        outgoing.last { $0.kind == .help }
            ?? signals.first { $0.userId == myId && $0.kind == .help }
                .map { Outgoing(id: $0.id, kind: .help, state: .sent) }
    }

    /// "I'm OK now". The group is told, because someone may already be on the way.
    func takeBack(_ help: Outgoing) async throws {
        sending[help.id]?.cancel()
        try await api.takeBackSignal(help.id, in: rideId)
        signals.removeAll { $0.id == help.id }
        cancel(help)
    }

    /// Stops sending it, or takes away the message about it.
    func cancel(_ signal: Outgoing) {
        sending[signal.id]?.cancel()
        sending[signal.id] = nil
        outgoing.removeAll { $0.id == signal.id }
    }
}
