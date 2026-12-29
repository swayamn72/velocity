import Foundation

/// How a ride is ridden. It is about breaks, because Velocity never rewards speed.
enum Pace: String, Codable, CaseIterable, Identifiable {
    case relaxed, steady

    var id: Self { self }
    var name: String { self == .relaxed ? "Relaxed" : "Steady" }
    var label: String {
        switch self {
        case .relaxed: "Relaxed, many breaks"
        case .steady: "Steady, few breaks"
        }
    }
}

/// What a ride asks for, or what a rider has.
enum Experience: String, Codable, CaseIterable, Identifiable {
    /// Swift already has its own `some`.
    case anyone, intermediate = "some", experienced

    var id: Self { self }
    /// What the host asks for.
    var label: String {
        switch self {
        case .anyone: "Anyone"
        case .intermediate: "Some group rides"
        case .experienced: "Experienced riders"
        }
    }
    /// What riders say about themselves.
    var ownLabel: String {
        switch self {
        case .anyone: "New to group rides"
        case .intermediate: "Some group rides"
        case .experienced: "Experienced"
        }
    }
}

/// Which rides suit this rider. Empty means all. It stays on the phone.
struct RideMatch: Codable, Equatable {
    var pace: Pace?
    var experience: Experience?
    var bikeId: UUID?

    private static let key = "rideMatch"

    static func load(from defaults: UserDefaults = .standard) -> RideMatch {
        defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(Self.self, from: $0) }
            ?? RideMatch()
    }

    func save(to defaults: UserDefaults = .standard) {
        defaults.set(try? JSONEncoder().encode(self), forKey: Self.key)
    }
}

enum EngineSize {
    static let choices = [0, 150, 250, 350, 500, 650]

    static func label(_ cc: Int) -> String { cc == 0 ? "Any bike" : "From \(cc) cc" }
}

extension RideSummary {
    /// Such as "Steady, few breaks · Experienced riders · From 350 cc". Only what is special.
    var requirements: String? {
        var parts: [String] = []
        if pace == .steady { parts.append(Pace.steady.label) }
        if let experience, experience != .anyone { parts.append(experience.label) }
        if let minEngineCc, minEngineCc > 0 { parts.append(EngineSize.label(minEngineCc)) }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}
