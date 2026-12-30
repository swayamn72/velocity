import Foundation

enum RideStatus: String, Codable {
    case scheduled, live, ended, cancelled
}

enum MemberStatus: String, Codable {
    case requested, approved, declined, removed, left
}

enum Role: String, Codable {
    case host, lead, sweep, rider
}

enum Visibility: String, Codable, CaseIterable {
    case inviteOnly = "invite_only"
    /// Riders who follow the host.
    case followers
    case everyone = "public"

    var label: String {
        switch self {
        case .inviteOnly: "Only invited"
        case .followers: "My followers"
        case .everyone: "Everyone nearby"
        }
    }
}

/// What anyone who may see the ride can know. It has no exact places.
struct RideSummary: Codable, Equatable, Identifiable {
    let id: UUID
    let title: String
    let status: RideStatus
    let visibility: Visibility
    let startArea: String?
    let endArea: String?
    let startsAt: Date
    /// When it really began and ended.
    var startedAt: Date?
    var endedAt: Date?
    let maxRiders: Int
    let riderCount: Int
    /// Where it goes, for the map. It can be off by a few kilometres on purpose.
    var endLat: Double?
    var endLng: Double?
    /// How long the road is. Empty until someone in the ride has opened it.
    var roadKm: Int?
    let hostId: UUID
    let hostName: String?
    var clubName: String?
    var pace: Pace?
    var experience: Experience?
    /// 0 means any bike.
    var minEngineCc: Int?
    /// What the host asks riders who want to join. Empty if nothing.
    var joinForm: JoinForm?
    let myStatus: MemberStatus?
    /// The host invited me, and I haven't answered yet.
    var invited: Bool?

    var isOver: Bool { status == .ended || status == .cancelled }

    var roughEnd: Point? {
        if let endLat, let endLng { Point(lat: endLat, lng: endLng) } else { nil }
    }
}

/// A summary, plus the private details if this rider is in the ride.
struct Ride: Decodable, Equatable {
    let summary: RideSummary
    let details: Details?

    /// Only for the host and approved riders.
    struct Details: Decodable, Equatable {
        let start: Place
        let end: Place
        /// On the way, in order.
        var stops: [Place]?
        /// Where the group should meet. Only while the ride is live.
        var regroup: Place?
        /// The next two are only for the host.
        let inviteCode: String?
        let requestCount: Int?
        let members: [Member]

        /// Start, stops and destination.
        var route: [Point] { ([start] + (stops ?? []) + [end]).map(\.point) }
        var namesAfterStart: [String] { ((stops ?? []) + [end]).map(\.name) }
    }

    init(summary: RideSummary, details: Details?) {
        self.summary = summary
        self.details = details
    }

    /// The backend sends the summary and the details side by side, not inside each other.
    init(from decoder: any Decoder) throws {
        enum Keys: CodingKey { case details }
        summary = try RideSummary(from: decoder)
        details = try decoder.container(keyedBy: Keys.self)
            .decodeIfPresent(Details.self, forKey: .details)
    }
}

struct Member: Decodable, Equatable, Identifiable {
    let userId: UUID
    let name: String?
    var photoId: UUID?
    let role: Role
    let bikeMake: String?
    let bikeModel: String?
    /// Empty until their phone has sent it.
    var distanceM: Int?
    /// Empty for riders who aren't in the closed channel themselves.
    var inClosedChannel: Bool?
    /// What they filled in when they asked to join. Only for the host.
    var answers: JoinAnswers?

    var id: UUID { userId }
    var displayName: String { name ?? "Deleted rider" }
    var bike: String? {
        if let bikeMake, let bikeModel { "\(bikeMake) \(bikeModel)" } else { nil }
    }
}

/// A ride in the search results.
struct FoundRide: Decodable, Equatable, Identifiable {
    let summary: RideSummary
    let distanceKm: Int

    var id: UUID { summary.id }

    init(summary: RideSummary, distanceKm: Int) {
        self.summary = summary
        self.distanceKm = distanceKm
    }

    init(from decoder: any Decoder) throws {
        enum Keys: CodingKey { case distanceKm }
        summary = try RideSummary(from: decoder)
        distanceKm = try decoder.container(keyedBy: Keys.self)
            .decode(Int.self, forKey: .distanceKm)
    }
}

/// Everything a rider did in finished rides.
struct Totals: Decodable, Equatable {
    let rides: Int
    let hosted: Int
    let distanceM: Int
    let longestM: Int
}

struct SearchPage: Decodable {
    let rides: [FoundRide]
    let next: Position?

    /// Marks where the page ended. We send it back exactly as it came. As a `Date` it would
    /// lose the parts of a second, and the last ride would show up twice.
    struct Position: Codable, Equatable {
        let startsAt: String
        let id: String
    }
}
