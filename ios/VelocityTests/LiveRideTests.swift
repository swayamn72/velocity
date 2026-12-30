import Foundation
import Testing

@testable import Velocity

/// A connection the test controls.
private final class FakeSocket: LiveSocket {
    private var messages: [SocketMessage] = []
    private(set) var sent: [SocketMessage] = []
    private var waiting: CheckedContinuation<SocketMessage, any Error>?
    private(set) var isClosed = false

    func push(_ text: String) { push(.text(text)) }

    func push(_ message: SocketMessage) {
        if let waiting {
            self.waiting = nil
            waiting.resume(returning: message)
        } else {
            messages.append(message)
        }
    }

    func receive() async throws -> SocketMessage {
        if !messages.isEmpty { return messages.removeFirst() }
        if isClosed { throw URLError(.networkConnectionLost) }
        return try await withCheckedThrowingContinuation { waiting = $0 }
    }

    func close() {
        isClosed = true
        waiting?.resume(throwing: URLError(.networkConnectionLost))
        waiting = nil
    }

    func send(_ message: SocketMessage) async throws { sent.append(message) }
    func ping(onAnswer: @escaping @Sendable () -> Void) { onAnswer() }
}

/// A pretend backend with one live ride.
private final class Backend {
    let ride = UUID()
    let me = UUID()
    let friend = UUID()
    var status = "live"
    var signals = "[]"
    var isOffline = false
    var signalIds: [String] = []
    var takenBack: [String] = []
    var sockets: [FakeSocket] = []
    var requests: [URLRequest] = []

    func liveRide(confirmFor: Duration = .seconds(60)) -> LiveRide {
        let api = APIClient(
            baseURL: URL(string: "https://test.invalid")!, tokens: MemoryTokenStore("saved")
        ) { try self.reply($0) }
        return LiveRide(rideId: ride, myId: me, api: api, retryDelay: .milliseconds(10), confirmFor: confirmFor,
            audio: SilentAudio()
        ) {
            self.requests.append($0)
            let socket = FakeSocket()
            self.sockets.append(socket)
            return socket
        }
    }

    private func reply(_ request: URLRequest) throws -> (Data, URLResponse) {
        let path = request.url!.path
        var body = ""
        if path == "/auth/refresh" {
            body = #"{"access_token": "fresh", "refresh_token": "b"}"#
        } else if path.hasSuffix("/signals"), request.httpMethod == "POST" {
            let sent = try JSONSerialization.jsonObject(with: request.httpBody!) as! NSDictionary
            signalIds.append(sent["id"] as! String)
            if isOffline { throw URLError(.notConnectedToInternet) }
            body = "{}"
        } else if request.httpMethod == "DELETE" {
            takenBack.append(request.url!.lastPathComponent)
            if isOffline { throw URLError(.notConnectedToInternet) }
        } else if path.hasSuffix("/route") {
            body = "{}"
        } else if path.hasSuffix("/signals") {
            body = signals
        } else {
            let place = #"{"lat": 19, "lng": 72, "name": "x", "area": null}"#
            body = """
                {"id": "\(ride)", "title": "Ride", "status": "\(status)", "visibility": "public",
                 "start_area": null, "end_area": null, "starts_at": "2027-01-10T00:30:00Z",
                 "max_riders": 5, "rider_count": 2, "host_id": "\(me)", "host_name": "Asha",
                 "my_status": "approved", "details": {"start": \(place), "end": \(place),
                 "invite_code": null, "request_count": null, "members": [
                   {"user_id": "\(me)", "name": "Asha", "role": "host"},
                   {"user_id": "\(friend)", "name": "Kabir", "role": "rider"}]}}
                """
        }
        let response = HTTPURLResponse(
            url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (Data(body.utf8), response)
    }

    func location(_ type: String, _ rider: UUID, lat: Double) -> String {
        """
        {"type": "\(type)", "locations": [{"user_id": "\(rider)", "lat": \(lat), "lng": 72.8,
         "heading": 90, "received_at": "2027-01-10T00:30:00.5Z"}]}
        """
    }

    func signal(_ kind: String, id: UUID = UUID()) -> String {
        """
        {"id": "\(id)", "user_id": "\(friend)", "type": "\(kind)", "lat": null, "lng": null,
         "created_at": "\(Date.now.formatted(.iso8601))"}
        """
    }
}

/// Waits until something is true, for at most a few seconds.
func eventually(
    _ condition: () -> Bool, sourceLocation: SourceLocation = #_sourceLocation
) async {
    for _ in 0..<500 where !condition() { try? await Task.sleep(for: .milliseconds(10)) }
    #expect(condition(), sourceLocation: sourceLocation)
}

struct LiveRideTests {
    private let backend = Backend()

    @Test func theMapFollowsTheGroup() async throws {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        let request = try #require(backend.requests.first)
        #expect(request.url?.absoluteString.hasPrefix("wss://test.invalid/rides/") == true)
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer fresh")

        let socket = backend.sockets[0]
        socket.push(backend.location("snapshot", backend.friend, lat: 19.1))
        await eventually { live.state == .connected }
        socket.push(#"{"type": "something_new", "data": 1}"#)
        socket.push("not even JSON")
        socket.push(backend.location("locations", backend.friend, lat: 19.2))
        await eventually { live.locations[backend.friend]?.lat == 19.2 }
        #expect(live.name(of: backend.friend) == "Kabir")
        live.stop()
    }

    @Test func theWalkieTalkieComesBackAfterALostConnection() async {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        live.walkie.turnOn()
        #expect(backend.sockets[0].sent.isEmpty, "not connected yet")
        backend.sockets[0].push(backend.location("snapshot", backend.friend, lat: 19.1))
        let listen = SocketMessage.text(#"{"type": "listen", "on": true}"#)
        await eventually { backend.sockets[0].sent == [listen] }
        backend.sockets[0].push(
            "{\"type\": \"talking\", \"channel\": \"group\", \"user_id\": \"\(backend.friend)\"}")
        await eventually { live.walkie.speakers == [.group: backend.friend] }

        backend.sockets[0].close()
        await eventually { backend.sockets.count == 2 }
        #expect(live.walkie.speakers.isEmpty)
        backend.sockets[1].push(backend.location("snapshot", backend.friend, lat: 19.1))
        await eventually { backend.sockets[1].sent == [listen] }
        live.stop()
        #expect(!live.walkie.isOn)
    }

    @Test func aLostConnectionComesBackWithWhatWasMissed() async {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        backend.sockets[0].push(backend.location("snapshot", backend.friend, lat: 19.1))
        await eventually { live.state == .connected }

        backend.signals = "[\(backend.signal("help"))]"
        backend.sockets[0].close()
        await eventually { backend.sockets.count == 2 }
        #expect(live.signals.map(\.kind) == [.help])
        #expect(!live.locations.isEmpty, "last known places stay on the map")
        backend.sockets[1].push(backend.location("snapshot", backend.friend, lat: 19.3))
        await eventually { live.state == .connected }
        live.stop()
    }

    @Test func theEndOfTheRideStopsEverything() async {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        backend.sockets[0].push(backend.location("snapshot", backend.friend, lat: 19.1))
        backend.sockets[0].push(#"{"type": "ride_ended"}"#)
        await eventually { live.state == .over(.ended) }
        #expect(live.locations.isEmpty)
        #expect(backend.sockets[0].isClosed)
        try? await Task.sleep(for: .milliseconds(100))
        #expect(backend.sockets.count == 1, "it doesn't connect again")
    }

    @Test func aRideThatEndedWhileOfflineIsNoticed() async {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        backend.status = "ended"
        backend.sockets[0].close()
        await eventually { live.state == .over(.ended) }
    }

    @Test func aSignalIsRepeatedWithTheSameIdUntilItArrives() async {
        let live = backend.liveRide()
        backend.isOffline = true
        live.send(.help)
        await eventually { backend.signalIds.count >= 2 }
        #expect(live.outgoing.map(\.state) == [.sending])
        backend.isOffline = false
        await eventually { live.outgoing.map(\.state) == [.sent] }
        #expect(Set(backend.signalIds).count == 1)
    }

    @Test func theRiderSeesThatASignalWasSent() async {
        let slow = backend.liveRide()
        slow.send(.fuel)
        await eventually { slow.outgoing.map(\.state) == [.sent] }
        slow.send(.fuel)
        await eventually { backend.signalIds.count == 2 && slow.outgoing.count == 1 }
        slow.cancel(slow.outgoing[0])
        #expect(slow.outgoing.isEmpty)

        let quick = backend.liveRide(confirmFor: .milliseconds(20))
        quick.send(.help)
        quick.send(.stop)
        await eventually { quick.outgoing.map(\.kind) == [.help] }
        #expect(quick.outgoing.map(\.state) == [.sent], "help stays until the rider taps OK")
    }

    @Test func helpIsShownFirstAndOnlyOnce() async {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        let help = "{\"type\": \"signal\", \"signal\": \(backend.signal("help"))}"
        let fuel = "{\"type\": \"signal\", \"signal\": \(backend.signal("fuel"))}"
        for message in [help, help, fuel] { backend.sockets[0].push(message) }
        await eventually { live.signals.count == 2 }
        #expect(live.visibleSignals().map(\.kind) == [.help, .fuel])
        let later = Date.now.addingTimeInterval(3600)
        #expect(live.visibleSignals(at: later).map(\.kind) == [.help])
        live.dismiss(live.visibleSignals()[0])
        #expect(live.visibleSignals().map(\.kind) == [.fuel])
        live.stop()
    }

    @Test func aRiderWhoIsOKAgainIsNotShownAnyMore() async {
        let live = backend.liveRide()
        live.start(sharingLocation: false)
        await eventually { backend.sockets.count == 1 }
        let id = UUID()
        backend.sockets[0].push(
            "{\"type\": \"signal\", \"signal\": \(backend.signal("help", id: id))}")
        await eventually { live.visibleSignals().count == 1 }
        backend.sockets[0].push("{\"type\": \"signal_over\", \"id\": \"\(id)\"}")
        await eventually { live.visibleSignals().isEmpty }
        live.stop()
    }

    @Test func helpCanBeTakenBack() async throws {
        let live = backend.liveRide()
        live.send(.help)
        await eventually { live.myHelp?.state == .sent }
        let help = try #require(live.myHelp)
        backend.isOffline = true
        await #expect(throws: (any Error).self) { try await live.takeBack(help) }
        #expect(live.myHelp != nil, "the group still thinks that they need help")
        backend.isOffline = false
        try await live.takeBack(help)
        #expect(live.myHelp == nil)
        #expect(backend.takenBack.last == help.id.uuidString)
    }

    @Test func helpIsAskedWhenARiderDoesNotAnswerAfterACrash() async {
        let live = backend.liveRide()
        live.askIfOK(wait: 0.05)
        #expect(live.crashDeadline != nil)
        await eventually { backend.signalIds.count == 1 }
        #expect(live.crashDeadline == nil)
    }

    @Test func nobodyIsToldWhenTheRiderIsOK() async {
        let live = backend.liveRide()
        live.askIfOK(wait: 0.05)
        live.imOK()
        try? await Task.sleep(for: .milliseconds(200))
        #expect(backend.signalIds.isEmpty)
    }
}

struct SharingRuleTests {
    private let start = Date.now

    private func fix(
        after seconds: Double, lat: Double = 19, speed: Double = 0, accuracy: Double = 10
    ) -> Fix {
        Fix(
            point: Point(lat: lat, lng: 72.8), accuracy: accuracy, speed: speed, course: 90,
            time: start.addingTimeInterval(seconds))
    }

    private func sent(_ fixes: [Fix]) -> Int {
        var rule = SharingRule()
        return fixes.filter { rule.shouldSend($0, now: $0.time) }.count
    }

    @Test func movingSendsEveryThreeSeconds() {
        #expect(sent((0..<60).map { fix(after: Double($0), speed: 15) }) == 20)
    }

    @Test func standingStillSendsEveryThirtySeconds() {
        // The position drifts by a few metres, as GPS does.
        let fixes = (0..<60).map { fix(after: Double($0), lat: 19 + Double($0 % 2) * 0.00005) }
        #expect(sent(fixes) == 2)
    }

    @Test func badReadingsAreIgnored() {
        #expect(sent([fix(after: 0, accuracy: -1)]) == 0)
        #expect(sent([fix(after: 0, accuracy: 500)]) == 0)
        var rule = SharingRule()
        let old = rule.shouldSend(fix(after: -60), now: start)
        #expect(!old)
    }

    @Test func theFirstReadingAfterReconnectingIsSentAtOnce() {
        var rule = SharingRule()
        let first = rule.shouldSend(fix(after: 0), now: start)
        let tooSoon = rule.shouldSend(fix(after: 1), now: start)
        rule.reset()
        let afterReset = rule.shouldSend(fix(after: 1), now: start)
        #expect(first && !tooSoon && afterReset)
    }
}
