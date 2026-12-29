import SwiftUI

/// Badges are for riding, hosting and seeing places. Never for speed.
struct Badge: Decodable, Equatable {
    let kind: String
    let goal: Int
    let progress: Int

    var isEarned: Bool { progress >= goal }

    /// Empty for a kind that this version of the app doesn't know.
    var title: String? {
        switch kind {
        case "distance_km": (Double(goal) * 1000).asDistance
        case "rides": goal == 1 ? "First ride" : "\(goal) rides"
        case "hosted": goal == 1 ? "First ride as host" : "Hosted \(goal) rides"
        case "places": "\(goal) destinations"
        default: nil
        }
    }

    var symbol: String {
        switch kind {
        case "distance_km": "road.lanes"
        case "hosted": "flag.fill"
        case "places": "mappin.and.ellipse"
        default: "map.fill"
        }
    }
}

struct BadgesView: View {
    @Environment(Session.self) private var session
    @State private var badges: [Badge]?
    @State private var error: (any Error)?

    var body: some View {
        List {
            if let badges {
                section("Earned", badges.filter(\.isEarned))
                section("Next", badges.filter { !$0.isEarned })
            }
        }
        .overlay { if badges == nil, error == nil { ProgressView() } }
        .navigationTitle("Badges")
        .task {
            do { badges = try await session.api.get("/me/badges") } catch { self.error = error }
        }
        .errorAlert($error)
    }

    @ViewBuilder
    private func section(_ name: String, _ badges: [Badge]) -> some View {
        if !badges.isEmpty {
            Section(name) {
                ForEach(Array(badges.enumerated()), id: \.offset) { _, badge in
                    if let title = badge.title {
                        VStack(alignment: .leading, spacing: 8) {
                            Label(title, systemImage: badge.symbol)
                            if !badge.isEarned {
                                ProgressView(value: Double(badge.progress), total: Double(badge.goal))
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
    }
}
