import Foundation

// Places and roads. Our own backend asks a map company for them, so the app never talks to
// that company and it never learns who asks. See "Maps" in docs/api.md.

/// A place that was found by its name or by a pin on the map.
struct FoundPlace: Decodable, Hashable {
    let lat: Double
    let lng: Double
    let name: String
    let address: String?
    let area: String?

    var place: Place { Place(lat: lat, lng: lng, name: name, area: area) }
}

/// Something a rider may need on the road.
enum NearbyKind: String, CaseIterable, Identifiable, Encodable {
    case fuel, food, repair, hospital

    var id: Self { self }
    var name: String {
        switch self {
        case .fuel: "Fuel"
        case .food: "Food"
        case .repair: "Repair"
        case .hospital: "Hospital"
        }
    }
    var icon: Icon {
        switch self {
        case .fuel: .fuel
        case .food: .utensils
        case .repair: .wrench
        case .hospital: .hospital
        }
    }
}

struct NearbyPlace: Decodable, Equatable, Identifiable {
    let lat: Double
    let lng: Double
    let name: String
    let address: String?
    let phone: String?
    let openingHours: String?
    let distanceM: Double

    var id: String { "\(lat),\(lng),\(name)" }
    var place: Place { Place(lat: lat, lng: lng, name: name) }

    /// For the phone app. Empty if there is nothing to call.
    var callLink: URL? {
        let digits = (phone ?? "").filter { $0 == "+" || ("0"..."9").contains($0) }
        return digits.isEmpty ? nil : URL(string: "tel:\(digits)")
    }
}

/// The road through all places of a ride.
struct Route: Decodable, Equatable {
    /// From one place to the next.
    struct Leg: Decodable, Equatable {
        let meters: Double
        let seconds: Double
        /// The number of the point of `line` where it ends.
        let endsAt: Int
    }

    struct Turn: Decodable, Equatable {
        /// The number of the point of `line` where it is.
        let at: Int
        /// Stays text, so a new kind from the backend doesn't break the app.
        let kind: String
        /// A whole sentence, such as "Turn left onto Khopoli Road."
        let text: String
        let road: String?
        /// Which exit of a roundabout.
        let exit: Int?
    }

    let line: [Point]
    let meters: Double
    /// For a normal day, without breaks.
    let seconds: Double
    let legs: [Leg]
    let turns: [Turn]

    init(line: [Point], meters: Double, seconds: Double, legs: [Leg], turns: [Turn]) {
        self.line = line
        self.meters = meters
        self.seconds = seconds
        self.legs = legs
        self.turns = turns
    }

    init(from decoder: any Decoder) throws {
        enum Keys: CodingKey { case line, meters, seconds, legs, turns }
        let values = try decoder.container(keyedBy: Keys.self)
        line = Self.points(in: try values.decode(String.self, forKey: .line))
        meters = try values.decode(Double.self, forKey: .meters)
        seconds = try values.decode(Double.self, forKey: .seconds)
        legs = try values.decode([Leg].self, forKey: .legs)
        turns = try values.decode([Turn].self, forKey: .turns)
    }

    /// Reads Google's "encoded polyline" format: each point is the difference from the one
    /// before, in units of 0.00001 degrees, 5 bits per letter.
    static func points(in text: String) -> [Point] {
        var points: [Point] = []
        var lat = 0
        var lng = 0
        var numbers: [Int] = []
        var value = 0
        var shift = 0
        for letter in text.utf8 {
            let bits = Int(letter) - 63
            guard (0..<64).contains(bits), shift < 50 else { return points }
            value |= (bits & 0x1F) << shift
            shift += 5
            if bits >= 0x20 { continue }
            numbers.append(value & 1 == 0 ? value >> 1 : ~(value >> 1))
            value = 0
            shift = 0
            if numbers.count == 2 {
                lat += numbers[0]
                lng += numbers[1]
                points.append(Point(lat: Double(lat) / 100_000, lng: Double(lng) / 100_000))
                numbers = []
            }
        }
        return points
    }
}

extension APIClient {
    /// Up to 8 places. Every search costs a little, so wait until the rider stops typing.
    func places(named text: String, near: Point?) async throws -> [FoundPlace] {
        struct Search: Encodable {
            let text: String
            let near: Point?
        }
        return try await send("POST", "/maps/search", Search(text: text, near: near))
    }

    /// What is at a pin on the map. Without internet it still gives a place, with a plain name.
    func place(at point: Point) async -> Place {
        struct Name: Decodable {
            let name: String
            let area: String?
        }
        let found: Name? = try? await send("POST", "/maps/name", point)
        return Place(
            lat: point.lat, lng: point.lng, name: found?.name ?? "Pin on the map",
            area: found?.area)
    }

    func nearby(_ kind: NearbyKind, to point: Point) async throws -> [NearbyPlace] {
        struct Search: Encodable {
            let kind: NearbyKind
            let lat: Double
            let lng: Double
        }
        return try await send(
            "POST", "/maps/nearby", Search(kind: kind, lat: point.lat, lng: point.lng))
    }

    func route(through places: [Point]) async throws -> Route {
        if let known = Routes.known[places] { return known }
        let route: Route = try await send("POST", "/maps/route", ["places": places])
        Routes.known[places] = route
        return route
    }

    /// The road that everyone in the ride follows. Only for riders who are in it.
    func route(of ride: UUID, through places: [Point]) async throws -> Route {
        if let known = Routes.known[places] { return known }
        let route: Route = try await get("/rides/\(ride)/route")
        Routes.known[places] = route
        return route
    }
}

/// Routes that were loaded since the app started. They work without signal, and going back to
/// a ride shows its road at once.
private enum Routes {
    static var known: [[Point]: Route] = [:]
}
