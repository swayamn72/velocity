import Foundation

/// Remembers the distance of each ride on this phone until the backend has it. A ride often
/// ends without signal, so it is sent again the next time the app starts.
enum DistanceLog {
    private static let key = "distances"

    static func load(_ ride: UUID) -> DistanceMeter { all[ride.uuidString] ?? DistanceMeter() }

    static func save(_ distance: DistanceMeter, for ride: UUID) {
        guard distance.meters >= 1 else { return }
        all[ride.uuidString] = distance
    }

    /// Called when a ride is over, and when the app starts.
    static func sendAll(using api: APIClient) async {
        for (id, distance) in all {
            guard let ride = UUID(uuidString: id) else { continue }
            do {
                try await api.saveDistance(Int(distance.meters), in: ride)
                // Keep counting if this ride is still going on, or if more was added meanwhile.
                let isOver = try await api.ride(ride).summary.isOver
                if isOver, all[id] == distance { all[id] = nil }
            } catch APIError.refused(let reason)
                where ["not_found", "wrong_ride_state"].contains(reason)
            {
                // It can never be saved, such as after leaving the ride.
                all[id] = nil
            } catch {
                // No signal. It is sent another time.
            }
        }
    }

    /// Another rider may log in on this phone.
    static func clear() { UserDefaults.standard.removeObject(forKey: key) }

    private static var all: [String: DistanceMeter] {
        get {
            UserDefaults.standard.data(forKey: key)
                .flatMap { try? JSONDecoder().decode([String: DistanceMeter].self, from: $0) } ?? [:]
        }
        set { UserDefaults.standard.set(try? JSONEncoder().encode(newValue), forKey: key) }
    }
}
