import Foundation
import Testing

@testable import Velocity

struct GroupTests {
    private let start = Date.now
    private let a = UUID()
    private let b = UUID()
    private let c = UUID()

    private func location(_ rider: UUID, lat: Double, at time: Date) -> LiveLocation {
        LiveLocation(userId: rider, lat: lat, lng: 72.8, heading: nil, receivedAt: time)
    }

    /// `c` is about 5.5 km behind the other two.
    private func spreadOut(at time: Date) -> [LiveLocation] {
        [
            location(a, lat: 19, at: time), location(b, lat: 19.001, at: time),
            location(c, lat: 18.95, at: time),
        ]
    }

    @Test func onlySomeoneWhoStaysFarAwayIsSeparated() {
        var watch = GroupWatch()
        let first = watch.update(spreadOut(at: start), now: start)
        #expect(first.isEmpty, "it may be just a red light")
        let later = start.addingTimeInterval(61)
        let after = watch.update(spreadOut(at: later), now: later)
        #expect(Array(after.keys) == [c])
        #expect((5000...6000).contains(after[c] ?? 0))

        // Back with the group, and then away again: the wait starts over.
        let together = [location(a, lat: 19, at: later), location(c, lat: 19, at: later)]
        let back = watch.update(together, now: later)
        #expect(back.isEmpty)
        let again = watch.update(spreadOut(at: later), now: later)
        #expect(again.isEmpty)
    }

    @Test func aRiderWithoutSignalIsNotCalledSeparated() {
        var watch = GroupWatch()
        let later = start.addingTimeInterval(200)
        _ = watch.update(spreadOut(at: start), now: start)
        let locations = [
            location(a, lat: 19, at: later), location(b, lat: 19, at: later),
            location(c, lat: 18.95, at: start),
        ]
        let result = watch.update(locations, now: later)
        #expect(result.isEmpty)
    }

    private func fix(_ seconds: Double, lat: Double, accuracy: Double = 5) -> Fix {
        Fix(
            point: Point(lat: lat, lng: 72.8), accuracy: accuracy, speed: 10, course: 0,
            time: start.addingTimeInterval(seconds))
    }

    @Test func distanceAddsUpRealMovement() {
        var meter = DistanceMeter()
        // 100 steps of about 11 metres, one a second.
        for step in 0...100 { meter.add(fix(Double(step), lat: 19 + Double(step) * 0.0001)) }
        #expect((1050...1150).contains(meter.meters))
    }

    @Test func distanceIgnoresDriftAndJumps() {
        var meter = DistanceMeter()
        for step in 0..<600 { meter.add(fix(Double(step), lat: 19 + Double(step % 2) * 0.0001)) }
        #expect(meter.meters == 0, "standing still")
        meter.add(fix(601, lat: 20))
        #expect(meter.meters == 0, "111 km in ten minutes is a GPS mistake")
        meter.add(fix(602, lat: 20.001, accuracy: 400))
        #expect(meter.meters == 0, "a bad reading")
    }
}
