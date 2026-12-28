import CoreMotion
import Foundation

/// Decides whether something looks like a crash: a hard hit while riding, after which the
/// bike stands still. A pothole is a hit without the stop, and braking a stop without the hit.
///
/// The numbers are careful guesses until they are tested on real roads.
struct CrashRule {
    /// In g. Normal riding and most potholes stay below it.
    nonisolated static let hardHit = 4.0
    /// Metres per second, about 25 km/h.
    static let ridingSpeed = 7.0
    static let standingSpeed = 1.5
    static let standingTime: TimeInterval = 10
    /// If the bike hasn't stopped by then, it wasn't a crash.
    static let maxWait: TimeInterval = 40

    private var lastRiding: Date?
    private var hitAt: Date?
    private var standingSince: Date?

    mutating func hit(_ force: Double, at time: Date) {
        guard force >= Self.hardHit, hitAt == nil,
              let lastRiding, time.timeIntervalSince(lastRiding) < 5
        else { return }
        hitAt = time
        standingSince = nil
    }

    /// Returns true once, when it is probably a crash.
    mutating func moved(speed: Double, at time: Date) -> Bool {
        // GPS doesn't always know the speed.
        guard speed >= 0 else { return false }
        if speed >= Self.ridingSpeed { lastRiding = time }
        guard let hitAt else { return false }
        if time.timeIntervalSince(hitAt) > Self.maxWait {
            self.hitAt = nil
            return false
        }
        guard speed < Self.standingSpeed else {
            standingSince = nil
            return false
        }
        let since = standingSince ?? time
        standingSince = since
        guard time.timeIntervalSince(since) >= Self.standingTime else { return false }
        self.hitAt = nil
        return true
    }
}

/// Feels for hard hits with the phone's motion sensor.
final class CrashDetector {
    static let settingKey = "crashDetection"
    static var isOn: Bool { UserDefaults.standard.bool(forKey: settingKey) }

    var onCrash: () -> Void = {}
    private let motion = CMMotionManager()
    private var rule = CrashRule()

    func start() {
        guard Self.isOn, motion.isDeviceMotionAvailable else { return }
        motion.deviceMotionUpdateInterval = 1.0 / 50
        motion.startDeviceMotionUpdates(to: .main) { @Sendable [weak self] reading, _ in
            guard let force = reading?.userAcceleration else { return }
            let size = (force.x * force.x + force.y * force.y + force.z * force.z).squareRoot()
            guard size >= CrashRule.hardHit else { return }
            // It runs on the main queue, as asked above.
            MainActor.assumeIsolated { self?.rule.hit(size, at: .now) }
        }
    }

    func stop() { motion.stopDeviceMotionUpdates() }

    func moved(_ fix: Fix) {
        guard motion.isDeviceMotionActive else { return }
        if rule.moved(speed: fix.speed, at: fix.time) { onCrash() }
    }
}
