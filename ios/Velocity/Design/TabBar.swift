import SwiftUI

/// Which tab is open. The tab bar and notifications change it.
@Observable
final class Tabs {
    enum Tab: CaseIterable, Identifiable {
        case home, explore, crew, profile

        var id: Self { self }
        /// Only read to riders who can't see the icon.
        var name: String {
            switch self {
            case .home: "Home"
            case .explore: "Explore"
            case .crew: "Crew"
            case .profile: "Profile"
            }
        }
        var icon: Icon {
            switch self {
            case .home: .home
            case .explore: .compass
            case .crew: .users
            case .profile: .profile
            }
        }
    }

    var selected = Tab.home
    /// The page to plan a ride is open.
    var isPlanning = false
}

/// The tabs. They float over the first page of each tab.
struct TabBar: View {
    /// What is behind the tabs must end this far above the edge of the phone.
    nonisolated static let space: CGFloat = 104
    /// How much of a card the tabs cover, if it reaches down to the middle of them.
    nonisolated static let height: CGFloat = 68
    nonisolated static let edge: CGFloat = 22

    @Environment(Tabs.self) private var tabs

    var body: some View {
        HStack(spacing: 0) {
            button(.home)
            button(.explore)
            Button { tabs.isPlanning = true } label: {
                Symbol(.plus, size: 24)
                    .foregroundStyle(Theme.ink.light)
                    .frame(width: 50, height: 50)
                    .background(.white, in: .circle)
            }
            .buttonStyle(.press)
            .accessibilityLabel("Plan or join a ride")
            .padding(.horizontal, 6)
            button(.crew)
            button(.profile)
        }
        .padding(.horizontal, 10)
        .frame(maxWidth: 420)
        .frame(height: Self.height)
        .background(Theme.bar, in: .capsule)
        .overlay { Capsule().strokeBorder(.white.opacity(0.11)) }
        .lifted()
        .padding(.horizontal, 34)
        .padding(.bottom, Self.edge)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }

    private func button(_ tab: Tabs.Tab) -> some View {
        let isOn = tabs.selected == tab
        return Button { tabs.selected = tab } label: {
            VStack(spacing: 5) {
                Symbol(tab.icon, size: 23).opacity(isOn ? 1 : 0.62)
                Circle().frame(width: 4, height: 4).opacity(isOn ? 1 : 0)
            }
            .padding(.top, 9)
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(.press)
        .accessibilityLabel(tab.name)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}
