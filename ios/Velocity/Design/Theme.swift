import SwiftUI

/// Every colour of the app. To try another look, change these, and the map in `map-style/`.
nonisolated enum Theme {
    /// Behind everything, and the land on the map.
    static let page = Adaptive(light: Color(hex: 0xEFE9FB), dark: Color(hex: 0x160E24))
    static let ink = Adaptive(light: Color(hex: 0x1D1230), dark: .white)
    /// Less important text.
    static let dim = Adaptive(light: Color(hex: 0x5C4F72), dark: Color(hex: 0xCFC6DC))
    static let accent = Adaptive(light: Color(hex: 0x8A2F9E), dark: Color(hex: 0xF2A3E6))
    /// Small things that float on the map.
    static let glass = Adaptive(
        light: .white.opacity(0.94), dark: Color(hex: 0x2B1E40).opacity(0.9))
    /// A box inside a card.
    static let box = Adaptive(
        light: Color(hex: 0x6A45C9).opacity(0.08), dark: .white.opacity(0.08))
    /// Where the rider types, and the empty part of a bar.
    static let field = Adaptive(
        light: Color(hex: 0x6A45C9).opacity(0.11), dark: .white.opacity(0.12))
    static let line = Adaptive(light: .white, dark: .white.opacity(0.18))
    /// Around quiet buttons.
    static let border = Adaptive(
        light: Color(hex: 0x6A45C9).opacity(0.19), dark: .white.opacity(0.18))
    /// The large card on every screen.
    static let card = AdaptiveGradient(
        light: [(0xE9DDFF, 0), (0xFFFFFF, 0.46), (0xFFF6FB, 1)],
        dark: [(0x3A2468, 0), (0x241539, 0.42), (0x1A1029, 0.72)],
        from: UnitPoint(x: 0.4, y: 0), to: UnitPoint(x: 0.6, y: 1))
    /// For the most important things on a screen.
    static let gradient = AdaptiveGradient(
        light: neon, dark: neon, from: .leading, to: .trailing)
    static let onGradient = Color(hex: 0x1A0F22)
    /// The same for large text. On a light card it has to be darker.
    static let titleGradient = AdaptiveGradient(
        light: [(0x6A3FD6, 0), (0xB5359B, 0.6), (0xC75A1C, 1)], dark: neon,
        from: .leading, to: .trailing)
    /// Only for asking for help, so that it never looks like anything else.
    static let help = Color(hex: 0xE01F3D)

    private static let neon: [(UInt32, Double)] = [(0xB79BFF, 0), (0xF29BE0, 0.55), (0xFFC596, 1)]
}

/// A colour with a light and a dark version.
nonisolated struct Adaptive: ShapeStyle {
    let light: Color
    let dark: Color

    func resolve(in environment: EnvironmentValues) -> Color {
        environment.colorScheme == .dark ? dark : light
    }
}

nonisolated struct AdaptiveGradient: ShapeStyle {
    private let light: LinearGradient
    private let dark: LinearGradient

    /// Each colour has its place on the way, from 0 to 1.
    init(
        light: [(UInt32, Double)], dark: [(UInt32, Double)], from start: UnitPoint, to end: UnitPoint
    ) {
        func gradient(_ colors: [(UInt32, Double)]) -> LinearGradient {
            LinearGradient(
                stops: colors.map { Gradient.Stop(color: Color(hex: $0.0), location: $0.1) },
                startPoint: start, endPoint: end)
        }
        self.light = gradient(light)
        self.dark = gradient(dark)
    }

    func resolve(in environment: EnvironmentValues) -> LinearGradient {
        environment.colorScheme == .dark ? dark : light
    }
}

nonisolated extension Color {
    init(hex: UInt32) {
        self.init(
            red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255)
    }
}

/// The sizes of text. All of them grow with the text size the rider chose in Settings.
nonisolated enum TextKind {
    /// A place or a number that fills the width.
    case huge
    /// The name of a screen's main thing.
    case big
    /// The name of a page.
    case heading
    /// The number in a small box.
    case number
    /// The name of a row, and text on buttons.
    case strong
    case body
    case small

    var font: Font {
        switch self {
        case .huge: .custom("Sora-ExtraBold", size: 52, relativeTo: .largeTitle)
        case .big: .custom("Sora-ExtraBold", size: 38, relativeTo: .largeTitle)
        case .heading: .custom("Sora-Bold", size: 22, relativeTo: .title2)
        case .number: .custom("Sora-Bold", size: 20, relativeTo: .title3)
        case .strong: .custom("Sora-Bold", size: 16.5, relativeTo: .headline)
        case .body: .custom("Sora-Regular", size: 16, relativeTo: .body)
        case .small: .custom("Sora-Regular", size: 14, relativeTo: .subheadline)
        }
    }

    /// Large letters look better closer together.
    var tracking: CGFloat {
        switch self {
        case .huge: -2.8
        case .big: -2
        case .heading: -0.6
        case .number: -0.5
        case .strong, .body, .small: 0
        }
    }
}

extension View {
    func text(_ kind: TextKind) -> some View {
        font(kind.font).tracking(kind.tracking)
    }

    /// Small and less important.
    func note() -> some View {
        text(.small).foregroundStyle(Theme.dim)
    }

    /// The font and colours that everything on a screen starts with. A page that opens on top
    /// of another one needs them again.
    func velocityLook() -> some View {
        text(.body).foregroundStyle(Theme.ink).tint(Color.accentColor)
    }
}
