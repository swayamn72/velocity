import Foundation

/// Everything the app asks the backend about rides and other riders.
extension APIClient {
    enum RideAction: String {
        case start, end, cancel
    }

    func myRides() async throws -> [RideSummary] {
        try await get("/me/rides")
    }

    func totals() async throws -> Totals {
        try await get("/me/totals")
    }

    func ride(_ id: UUID) async throws -> Ride {
        try await get("/rides/\(id)")
    }

    func create(_ draft: RideDraft) async throws -> Ride {
        try await send("POST", "/rides", draft.asNewRide)
    }

    func edit(_ id: UUID, _ changes: RideDraft.Request) async throws -> Ride {
        try await send("PATCH", "/rides/\(id)", changes)
    }

    func change(_ id: UUID, _ action: RideAction) async throws -> Ride {
        try await send("POST", "/rides/\(id)/\(action.rawValue)")
    }

    func findRides(
        near point: Point, radiusKm: Int, match: RideMatch = RideMatch(), engineCc: Int? = nil,
        after: SearchPage.Position?
    ) async throws -> SearchPage {
        struct Search: Encodable {
            let lat: Double
            let lng: Double
            let radiusKm: Int
            let pace: Pace?
            let experience: Experience?
            let engineCc: Int?
            let after: SearchPage.Position?
        }
        return try await send(
            "POST", "/rides/search",
            Search(
                lat: point.lat, lng: point.lng, radiusKm: radiusKm, pace: match.pace,
                experience: match.experience, engineCc: engineCc, after: after))
    }

    // MARK: - Joining

    func invite(_ code: InviteCode) async throws -> RideSummary {
        try await get("/invites/\(code.text)")
    }

    /// With a code this also works for private rides.
    func askToJoin(
        _ id: UUID, code: InviteCode?, bikeId: UUID?, answers: JoinAnswers? = nil
    ) async throws -> Ride {
        struct Join: Encodable {
            let bikeId: UUID?
            let answers: JoinAnswers?
        }
        let path = if let code { "/invites/\(code.text)" } else { "/rides/\(id)" }
        return try await send("POST", "\(path)/join", Join(bikeId: bikeId, answers: answers))
    }

    func leave(_ id: UUID) async throws {
        try await run("POST", "/rides/\(id)/leave")
    }

    // MARK: - For the host

    func requests(for id: UUID) async throws -> [Member] {
        try await get("/rides/\(id)/requests")
    }

    func setStatus(_ status: MemberStatus, of rider: UUID, in id: UUID) async throws -> Ride {
        try await send("PATCH", "/rides/\(id)/members/\(rider)", ["status": status])
    }

    func setRole(_ role: Role, of rider: UUID, in id: UUID) async throws -> Ride {
        try await send("PATCH", "/rides/\(id)/members/\(rider)", ["role": role])
    }

    /// The closed channel of the walkie-talkie.
    func setClosedChannel(_ isIn: Bool, of rider: UUID, in id: UUID) async throws -> Ride {
        try await send("PATCH", "/rides/\(id)/members/\(rider)", ["closed_channel": isIn])
    }

    // MARK: - Safety

    func block(_ rider: UUID) async throws {
        try await run("POST", "/blocks", body: ["user_id": rider])
    }

    func unblock(_ rider: UUID) async throws {
        try await delete("/blocks/\(rider)")
    }

    func blockedRiders() async throws -> [BlockedRider] {
        try await get("/blocks")
    }

    func report(
        _ rider: UUID, ride: UUID? = nil, post: UUID? = nil, reason: String
    ) async throws {
        struct Report: Encodable {
            let userId: UUID
            let rideId: UUID?
            let postId: UUID?
            let reason: String
        }
        try await run(
            "POST", "/reports", body: Report(userId: rider, rideId: ride, postId: post, reason: reason))
    }
}

struct BlockedRider: Decodable, Identifiable {
    let userId: UUID
    let name: String?

    var id: UUID { userId }
}

/// The code behind an invite. Riders may type it with spaces, dashes or small letters.
struct InviteCode: Hashable {
    let text: String

    init?(_ typed: String) {
        text = typed.uppercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }
        if text.count != 10 { return nil }
    }
}
