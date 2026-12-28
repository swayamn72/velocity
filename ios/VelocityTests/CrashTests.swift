import Foundation
import Testing

@testable import Velocity

struct CrashTests {
    private let start = Date.now

    /// Plays a ride: the speed for each second, and hits as second and force.
    private func crashes(speeds: [Double], hits: [Int: Double]) -> Int {
        var rule = CrashRule()
        var count = 0
        for (second, speed) in speeds.enumerated() {
            let time = start.addingTimeInterval(Double(second))
            if let force = hits[second] { rule.hit(force, at: time) }
            if rule.moved(speed: speed, at: time) { count += 1 }
        }
        return count
    }

    private let riding = [Double](repeating: 15, count: 20)
    private let standing = [Double](repeating: 0, count: 60)

    @Test func aHardHitAndThenStandingStillIsACrash() {
        #expect(crashes(speeds: riding + standing, hits: [19: 6]) == 1)
    }

    @Test func aPotholeIsNot() {
        #expect(crashes(speeds: riding + riding + riding + standing, hits: [10: 6]) == 0)
    }

    @Test func hardBrakingIsNot() {
        #expect(crashes(speeds: riding + standing, hits: [19: 1.2]) == 0)
    }

    @Test func droppingThePhoneAtABreakIsNot() {
        #expect(crashes(speeds: riding + standing, hits: [50: 8]) == 0)
    }

    @Test func unknownSpeedIsNotStandingStill() {
        let unknown = [Double](repeating: -1, count: 30)
        #expect(crashes(speeds: riding + unknown, hits: [19: 6]) == 0)
    }
}
