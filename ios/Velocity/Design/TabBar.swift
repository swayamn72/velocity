import SwiftUI

/// Which tab is open. The tab bar and notifications change it.
@Observable
final class Tabs {
    enum Tab: String, CaseIterable, Identifiable {
        case ride = "Ride", explore = "Explore", crew = "Crew", garage = "Garage"

        var id: Self { self }
        var icon: Icon {
            switch self {
            case .ride: .route
            case .explore: .compass
            case .crew: .users
            case .garage: .motorbike
            }
        }
    }

    var selected = Tab.ride
    /// The three steps to plan a ride are open.
    var isPlanning = false
}

/// The tabs, at the bottom of the card on the first page of each tab.
struct TabBar: View {
    @Environment(Tabs.self) private var tabs

    var body: some View {
        HStack(spacing: 0) {
            button(.ride)
            button(.explore)
            Button { tabs.isPlanning = true } label: {
                Symbol(.plus, size: 28)
                    .foregroundStyle(Theme.onGradient)
                    .frame(width: 58, height: 58)
                    .background(Theme.gradient, in: .circle)
            }
            .buttonStyle(.press)
            .accessibilityLabel("Plan or join a ride")
            .padding(.horizontal, 4)
            button(.crew)
            button(.garage)
        }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    private func button(_ tab: Tabs.Tab) -> some View {
        let isOn = tabs.selected == tab
        return Button { tabs.selected = tab } label: {
            VStack(spacing: 3) {
                Symbol(tab.icon, size: 23)
                Text(tab.rawValue)
                    .font(.custom(
                        isOn ? "Sora-ExtraBold" : "Sora-SemiBold", size: 12.5, relativeTo: .caption))
                    .lineLimit(1)
            }
            .foregroundStyle(isOn ? AnyShapeStyle(Theme.accent) : AnyShapeStyle(Theme.dim))
            .frame(maxWidth: .infinity, minHeight: 58)
        }
        .buttonStyle(.press)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}
