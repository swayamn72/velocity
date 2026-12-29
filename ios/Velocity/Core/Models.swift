import Foundation

// What the backend sends. The same shapes are described in docs/api.md.

struct Profile: Codable, Equatable {
    let id: UUID
    var name: String?
    /// Without the @. Empty until the rider picks one.
    var username: String?
    var email: String?
    var photoUrl: String?
    /// Uploaded by the rider. Shown instead of the helmet.
    var photoId: UUID?
    var ageConfirmed: Bool
    /// Can review reports.
    var isModerator: Bool?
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

struct Tokens: Codable {
    let accessToken: String
    let refreshToken: String
}
