import SwiftUI

/// The icons of the app, from Lucide. Each is a picture with the same name in
/// Assets.xcassets/icons.
nonisolated enum Icon: String, CaseIterable {
    // Tabs and pages
    case compass, plus, users
    case home = "house"
    case profile = "circle-user-round"
    case back = "arrow-left"
    case to = "arrow-right"
    case forward = "chevron-right"
    case up = "chevron-up"
    case down = "chevron-down"
    case close = "x"
    case more = "ellipsis"
    case bell, search, settings, check, minus, info
    case filter = "sliders-horizontal"

    // People
    case user
    case addRider = "user-plus"
    case block = "user-x"
    case crown, heart, shield, medal, star
    case liked = "heart-filled"
    case comment = "message-circle"
    case logOut = "log-out"

    // Places and the road
    case route, motorbike, clock, gauge
    case pin = "map-pin"
    case coffee, flag, fuel, hospital, wrench, utensils, navigation
    case locate = "locate-fixed"
    case straight = "arrow-up"
    case left = "corner-up-left"
    case right = "corner-up-right"
    case slightLeft = "arrow-up-left"
    case slightRight = "arrow-up-right"
    case sharpLeft = "corner-left-down"
    case sharpRight = "corner-right-down"
    case turnAround = "u-turn"
    case roundabout = "rotate-cw"
    case merge, ship

    // Riding together
    case pause, mic, phone, radio, lock
    case help = "triangle-alert"
    case volume = "volume-2"
    case muted = "volume-x"

    // Things to do
    case share = "share-2"
    case camera, pencil, keyboard
    case trash = "trash-2"
    case photo = "image-plus"
    case qrCode = "qr-code"
    case scan = "scan-line"
    case money = "wallet-cards"
    case calendar
    case offline = "wifi-off"
}

struct Symbol: View {
    private let icon: Icon
    @ScaledMetric private var size: CGFloat

    init(_ icon: Icon, size: CGFloat = 24) {
        self.icon = icon
        _size = ScaledMetric(wrappedValue: size, relativeTo: .body)
    }

    var body: some View {
        Image(decorative: "icons/\(icon.rawValue)")
            .resizable()
            .frame(width: size, height: size)
    }
}
