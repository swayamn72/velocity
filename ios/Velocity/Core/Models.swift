import Foundation

// What the backend sends. The same shapes are described in docs/api.md.

struct Profile: Codable, Equatable {
    let id: UUID
    var name: String?
    var email: String?
    var photoUrl: String?
    var ageConfirmed: Bool
    var bikes: [Bike]
    var emergencyContacts: [Contact]

    /// Rides need a name and a rider who is 18 or older.
    var isComplete: Bool {
        ageConfirmed && !(name ?? "").isEmpty
    }
}

struct Bike: Codable, Equatable, Identifiable {
    let id: UUID
    let make: String
    let model: String
    /// Empty for electric bikes.
    let engineCc: Int?
}

struct Contact: Codable, Equatable, Identifiable {
    let slot: Int
    let name: String
    let phone: String

    var id: Int { slot }
}

/// A ride in a list, without exact places.
struct RideSummary: Codable, Equatable, Identifiable {
    let id: UUID
    let title: String
    let status: String
    let startArea: String?
    let endArea: String?
    let startsAt: Date
    let maxRiders: Int
    let riderCount: Int
    let hostName: String?
    let myStatus: String?
}

struct Tokens: Codable {
    let accessToken: String
    let refreshToken: String
}
