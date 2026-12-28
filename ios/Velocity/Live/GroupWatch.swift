import Foundation

/// Notices riders who fall behind. The phone works it out itself from the locations it
/// already has, so this costs the backend nothing.
struct GroupWatch {
    /// A rider this far from everyone else is separated.
    static let farMeters = 2000.0
    /// It has to last, because a red light or a bend is not a problem.
    static let patience: TimeInterval = 60

    /// Since when each rider has been far away.
    private var farSince: [UUID: Date] = [:]

    /// Returns the riders who are separated, with the distance to the nearest other rider.
    mutating func update(_ locations: [LiveLocation], now: Date = .now) -> [UUID: Double] {
        // An old location says nothing about where a rider is now.
        let current = locations.filter { !$0.isOld(at: now) }
        var far: [UUID: Double] = [:]
        for rider in current {
            let nearest = current
                .filter { $0.userId != rider.userId }
                .map { rider.point.meters(to: $0.point) }
                .min()
            if let nearest, nearest > Self.farMeters { far[rider.userId] = nearest }
        }
        farSince = farSince.filter { far[$0.key] != nil }
        for rider in far.keys where farSince[rider] == nil { farSince[rider] = now }
        return far.filter { now.timeIntervalSince(farSince[$0.key] ?? now) >= Self.patience }
    }
}

/// Adds up how far this rider rode.
struct DistanceMeter: Codable, Equatable {
    private(set) var meters = 0.0
    private var last: Point?
    private var lastTime: Date?

    mutating func add(_ fix: Fix) {
        guard (0...50).contains(fix.accuracy) else { return }
        guard let last, let lastTime else {
            self.last = fix.point
            self.lastTime = fix.time
            return
        }
        let step = last.meters(to: fix.point)
        // Short steps are GPS drift. They count once they add up to real movement.
        guard step >= max(20, fix.accuracy) else { return }
        self.last = fix.point
        self.lastTime = fix.time
        // Faster than 300 km/h is a GPS mistake.
        let seconds = fix.time.timeIntervalSince(lastTime)
        if seconds > 0, step / seconds < 84 { meters += step }
    }
}
