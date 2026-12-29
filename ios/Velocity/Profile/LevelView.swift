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

struct LevelView: View {
    @Environment(Session.self) private var session
    @State private var level: Level?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            if let level {
                card(level).cardRow()
                if let ride = level.lastRide {
                    Section("Last ride: \(ride.title)") {
                        row("Distance", "road.lanes", ride.distance)
                        if ride.hosting > 0 { row("Hosting", "flag.fill", ride.hosting) }
                        if ride.newPlace > 0 {
                            row(
                                "New place: \(ride.endArea ?? "")", "mappin.and.ellipse",
                                ride.newPlace)
                        }
                    }
                }
                Section {
                    LabeledContent("Each kilometre, up to 300 a ride", value: "1 XP")
                    LabeledContent("Hosting other riders", value: "40 XP")
                    LabeledContent("A new destination", value: "25 XP")
                } header: {
                    Text("How you earn XP")
                } footer: {
                    Text("Finished rides of at least 5 km count. Speed never does.")
                }
            }
        }
        .overlay { if level == nil, error == nil { ProgressView() } }
        .navigationTitle("Level")
        .task {
            do { level = try await session.api.get("/me/level") } catch { self.error = error }
        }
        .errorAlert($error)
    }

    private func card(_ level: Level) -> some View {
        VStack(spacing: 12) {
            DottedLabel("Level \(level.level)")
            if let me = session.profile {
                RiderPicture(rider: me.id, photo: me.photoId, size: 104)
            }
            Text(level.name).font(.title.bold())
            ProgressView(value: level.progress).tint(Theme.onGradient)
            Text("\(level.xp) of \(level.nextXp) XP").font(.subheadline.weight(.semibold))
        }
        .frame(maxWidth: .infinity)
        .gradientCard()
        .accessibilityElement(children: .combine)
    }

    private func row(_ label: String, _ symbol: String, _ xp: Int) -> some View {
        HStack(spacing: 14) {
            IconTile(symbol)
            Text(label)
            Spacer()
            Text("+\(xp) XP").bold()
        }
        .accessibilityElement(children: .combine)
    }
}
