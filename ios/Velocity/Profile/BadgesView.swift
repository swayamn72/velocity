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

    var icon: Icon {
        switch kind {
        case "distance_km": .route
        case "hosted": .crown
        case "places": .pin
        default: .motorbike
        }
    }
}

extension APIClient {
    func badges() async throws -> [Badge] { try await get("/me/badges") }
}

struct BadgesView: View {
    @Environment(Session.self) private var session
    @State private var badges: [Badge]?
    @State private var error: (any Error)?

    var body: some View {
        Page("Badges") {
            if let badges {
                let earned = badges.filter(\.isEarned)
                let coming = badges.filter { !$0.isEarned }
                if !earned.isEmpty {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 3)) {
                        ForEach(Array(earned.enumerated()), id: \.offset) { _, badge in
                            if let title = badge.title { medal(title, badge.icon) }
                        }
                    }
                }
                if !coming.isEmpty { SectionTitle("Next") }
                ForEach(Array(coming.enumerated()), id: \.offset) { _, badge in
                    if let title = badge.title {
                        VStack(spacing: 10) {
                            Row(badge.icon, title) {
                                Text("\(badge.progress) of \(badge.goal)").note()
                            }
                            ProgressBar(value: Double(badge.progress) / Double(badge.goal))
                        }
                        .box()
                        .accessibilityElement(children: .combine)
                    }
                }
            } else if error == nil {
                Waiting()
            }
        }
        .task {
            do { badges = try await session.api.badges() } catch { self.error = error }
        }
        .errorAlert($error)
    }

    private func medal(_ title: String, _ icon: Icon) -> some View {
        VStack(spacing: 8) {
            Symbol(icon, size: 34)
                .foregroundStyle(Theme.onGradient)
                .frame(width: 84, height: 84)
                .background(Theme.gradient, in: .circle)
            Text(title).text(.small).multilineTextAlignment(.center)
        }
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
    }
}
