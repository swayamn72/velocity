import Foundation

/// What riders can see about each other.
struct Rider: Decodable, Identifiable, Equatable {
    let id: UUID
    let name: String?
    var username: String?
    var photoId: UUID?
    let rides: Int
    let hosted: Int
    let followers: Int
    let following: Int
    let iFollow: Bool
    let bikes: [Bike]
}

/// A rider in a list.
struct RiderName: Decodable, Identifiable, Equatable {
    let userId: UUID
    let name: String?
    var username: String?
    var photoId: UUID?

    var id: UUID { userId }
    var displayName: String { name ?? "Deleted rider" }
}

struct Club: Decodable, Identifiable, Equatable {
    let id: UUID
    let name: String
    let about: String?
    let area: String?
    let ownerId: UUID
    let ownerName: String?
    let memberCount: Int
    let myStatus: MemberStatus?
    /// Only for the owner.
    let requestCount: Int?
}

struct ClubMember: Decodable, Identifiable, Equatable {
    let userId: UUID
    let name: String?
    var photoId: UUID?
    let status: MemberStatus

    var id: UUID { userId }
    var displayName: String { name ?? "Deleted rider" }
}

/// To create or edit a club. Empty texts are left out.
struct ClubInfo: Codable, Equatable {
    var name = ""
    var about = ""
    var area = ""
}

extension APIClient {
    func rider(_ id: UUID) async throws -> Rider { try await get("/riders/\(id)") }

    func setFollowing(_ follow: Bool, _ id: UUID) async throws {
        try await run(follow ? "PUT" : "DELETE", "/riders/\(id)/follow")
    }

    func following() async throws -> [RiderName] { try await get("/me/following") }
    func followers() async throws -> [RiderName] { try await get("/me/followers") }
    func followedRides() async throws -> [RideSummary] { try await get("/me/following/rides") }

    func myClubs() async throws -> [Club] { try await get("/me/clubs") }
    func club(_ id: UUID) async throws -> Club { try await get("/clubs/\(id)") }
    func clubRides(_ id: UUID) async throws -> [RideSummary] { try await get("/clubs/\(id)/rides") }
    func clubMembers(_ id: UUID) async throws -> [ClubMember] {
        try await get("/clubs/\(id)/members")
    }

    func findClubs(_ name: String) async throws -> [Club] {
        try await send("POST", "/clubs/search", ["name": name])
    }

    /// Without an ID this makes a new club.
    func save(_ info: ClubInfo, club: UUID?) async throws -> Club {
        if let club { return try await send("PUT", "/clubs/\(club)", info) }
        return try await send("POST", "/clubs", info)
    }

    func joinClub(_ id: UUID) async throws -> Club { try await send("POST", "/clubs/\(id)/join") }
    func leaveClub(_ id: UUID) async throws { try await run("POST", "/clubs/\(id)/leave") }
    func deleteClub(_ id: UUID) async throws { try await delete("/clubs/\(id)") }

    func setClubStatus(_ status: MemberStatus, of rider: UUID, in club: UUID) async throws -> Club {
        try await send("PATCH", "/clubs/\(club)/members/\(rider)", ["status": status])
    }
}
