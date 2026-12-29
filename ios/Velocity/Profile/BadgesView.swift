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
        GlassList {
            if let badges {
                let earned = badges.filter(\.isEarned)
                if !earned.isEmpty {
                    Section("Earned") {
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 3)) {
                            ForEach(Array(earned.enumerated()), id: \.offset) { _, badge in
                                if let title = badge.title { medal(title, badge.symbol) }
                            }
                        }
                        .cardRow()
                    }
                }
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

    private func medal(_ title: String, _ symbol: String) -> some View {
        VStack(spacing: 8) {
            Image(systemName: symbol)
                .font(.title.bold())
                .foregroundStyle(Theme.onGradient)
                .frame(width: 76, height: 76)
                .background(Theme.gradient, in: .rect(cornerRadius: 26))
                .accessibilityHidden(true)
            Text(title).font(.footnote.weight(.semibold)).multilineTextAlignment(.center)
        }
        .padding(.vertical, 6)
    }

    @ViewBuilder
    private func section(_ name: String, _ badges: [Badge]) -> some View {
        if !badges.isEmpty {
            Section(name) {
                ForEach(Array(badges.enumerated()), id: \.offset) { _, badge in
                    if let title = badge.title {
                        VStack(alignment: .leading, spacing: 8) {
                            Label(title, systemImage: badge.symbol)
                            ProgressView(value: Double(badge.progress), total: Double(badge.goal))
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
    }
}
