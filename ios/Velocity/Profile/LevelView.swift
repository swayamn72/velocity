import SwiftUI

/// XP is for riding, hosting and seeing new places. Never for speed.
struct Level: Decodable, Equatable {
    let level: Int
    let xp: Int
    /// The XP where this level started, and where the next one starts.
    let fromXp: Int
    let nextXp: Int
    let lastRide: RideXP?

    struct RideXP: Decodable, Equatable {
        let title: String
        let endArea: String?
        let distance: Int
        let hosting: Int
        let newPlace: Int
    }

    var name: String {
        switch level {
        case ..<3: "New rider"
        case 3..<6: "Weekend rider"
        case 6..<10: "Road regular"
        case 10..<16: "Long hauler"
        case 16..<25: "Explorer"
        default: "Legend"
        }
    }

    /// How far this level is done, from 0 to 1.
    var progress: Double {
        guard nextXp > fromXp else { return 0 }
        return min(max(Double(xp - fromXp) / Double(nextXp - fromXp), 0), 1)
    }
}

extension APIClient {
    func level() async throws -> Level { try await get("/me/level") }
}

struct LevelView: View {
    @Environment(Session.self) private var session
    @State private var level: Level?
    @State private var error: (any Error)?

    var body: some View {
        Page("Level") {
            if let level {
                card(level)
                if let ride = level.lastRide {
                    SectionTitle("Last ride: \(ride.title)")
                    row(.route, "Distance", ride.distance)
                    if ride.hosting > 0 { row(.crown, "Hosting", ride.hosting) }
                    if ride.newPlace > 0 {
                        row(.pin, "New place: \(ride.endArea ?? "")", ride.newPlace)
                    }
                }
                SectionTitle("How you earn XP")
                Row(.route, "Each kilometre, up to 300 a ride") { Text("1 XP").text(.strong) }.box()
                Row(.crown, "Hosting other riders") { Text("40 XP").text(.strong) }.box()
                Row(.pin, "A new destination") { Text("25 XP").text(.strong) }.box()
                Text("Finished rides of at least 5 km count. Speed never does.").note()
            } else if error == nil {
                Waiting()
            }
        }
        .task {
            do { level = try await session.api.level() } catch { self.error = error }
        }
        .errorAlert($error)
    }

    private func card(_ level: Level) -> some View {
        VStack(spacing: 8) {
            if let me = session.profile {
                RiderPicture(rider: me.id, photo: me.photoId, size: 96)
            }
            Text("Level \(level.level)").text(.big)
            Text(level.name).text(.strong)
            GeometryReader { space in
                Capsule().fill(Theme.onGradient.opacity(0.18))
                Capsule().fill(Theme.onGradient)
                    .frame(width: max(12, space.size.width * level.progress))
            }
            .frame(height: 12)
            .padding(.top, 6)
            Text("\(level.xp) of \(level.nextXp) XP").text(.small)
        }
        .foregroundStyle(Theme.onGradient)
        .padding(20)
        .frame(maxWidth: .infinity)
        .background(Theme.gradient, in: .rect(cornerRadius: 30))
        .accessibilityElement(children: .combine)
    }

    private func row(_ icon: Icon, _ name: String, _ xp: Int) -> some View {
        Row(icon, name) { Text("+\(xp) XP").text(.strong) }
            .box()
            .accessibilityElement(children: .combine)
    }
}
