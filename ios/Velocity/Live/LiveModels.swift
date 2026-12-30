import Foundation

/// Where a rider was when the server last heard from them.
struct LiveLocation: Decodable, Equatable, Identifiable {
    let userId: UUID
    let lat: Double
    let lng: Double
    /// Direction in degrees, where 0 is north. Empty when standing still.
    let heading: Int?
    let receivedAt: Date

    var id: UUID { userId }
    var point: Point { Point(lat: lat, lng: lng) }

    /// Probably without signal. The map shows these faded.
    func isOld(at now: Date) -> Bool { now.timeIntervalSince(receivedAt) > 90 }
}

enum SignalKind: String, Codable {
    case fuel, stop, help
}

struct Signal: Decodable, Equatable, Identifiable {
    let id: UUID
    let userId: UUID
    let kind: SignalKind
    /// Only for help, and only if the phone knew where it was.
    let lat: Double?
    let lng: Double?
    let createdAt: Date

    enum CodingKeys: String, CodingKey {
        case id, userId, kind = "type", lat, lng, createdAt
    }

    var point: Point? {
        if let lat, let lng { Point(lat: lat, lng: lng) } else { nil }
    }
}

/// What the backend sends over the live connection. `type` stays text, so messages from a
/// newer backend are ignored and don't break the app.
struct LiveMessage: Decodable {
    let type: String
    let locations: [LiveLocation]?
    let signal: Signal?
    /// A signal that was taken back.
    let id: UUID?
    /// The next three are for the walkie-talkie.
    let channel: VoiceChannel?
    let userId: UUID?
    let by: UUID?
}

extension APIClient {
    func signals(in ride: UUID) async throws -> [Signal] {
        try await get("/rides/\(ride)/signals")
    }

    /// Safe to repeat with the same ID: the group is told only once.
    func sendSignal(_ id: UUID, _ kind: SignalKind, at point: Point?, in ride: UUID) async throws {
        struct NewSignal: Encodable {
            let id: UUID
            let type: SignalKind
            let lat: Double?
            let lng: Double?
        }
        try await run(
            "POST", "/rides/\(ride)/signals",
            body: NewSignal(id: id, type: kind, lat: point?.lat, lng: point?.lng))
    }

    func takeBackSignal(_ id: UUID, in ride: UUID) async throws {
        try await delete("/rides/\(ride)/signals/\(id)")
    }

    /// Only for the host and lead. Empty clears it.
    func setRegroup(_ place: Place?, in ride: UUID) async throws -> Ride {
        if let place { return try await send("PUT", "/rides/\(ride)/regroup", place) }
        return try await send("DELETE", "/rides/\(ride)/regroup")
    }

    func saveDistance(_ meters: Int, in ride: UUID) async throws {
        try await run("PUT", "/rides/\(ride)/my-distance", body: ["distance_m": meters])
    }

    /// Only for the host, after this rider sent help.
    func emergencyContacts(of rider: UUID, in ride: UUID) async throws -> [Contact] {
        try await get("/rides/\(ride)/members/\(rider)/contacts")
    }
}
