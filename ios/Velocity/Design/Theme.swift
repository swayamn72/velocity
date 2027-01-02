import SwiftUI

/// Every colour of the app. To try another look, change these, and the map in `map-style/`.
nonisolated enum Theme {
    /// Behind everything, and the land on the map.
    static let page = Adaptive(0xF5F5F3, dark: 0x0C0C0C)
    static let ink = Adaptive(0x141414, dark: 0xF5F5F3)
    /// Less important text.
    static let dim = Adaptive(0x6B6B66, dark: 0xA3A39E)
    /// A card on the page, and what floats on the map.
    static let card = Adaptive(0xFFFFFF, dark: 0x1A1A1A)
    /// A box inside a card.
    static let soft = Adaptive(0xEEEEEA, dark: 0x2B2B2B)
    /// One of the two above: boxes are white on the page, grey on something white, and white
    /// again on something grey. So they always stand out.
    static let box = BoxFill()
    /// Buttons, and the choice that is on.
    static let main = Adaptive(0x161616, dark: 0xFFFFFF)
    static let onMain = Adaptive(0xFFFFFF, dark: 0x141414)
    /// Dark in both modes, for the tabs and the one thing on a page that matters most.
    static let bar = Adaptive(0x161616, dark: 0x2B2B2B)
    static let line = Adaptive(light: .black.opacity(0.08), dark: .white.opacity(0.11))
    /// Only for asking for help, so that it never looks like anything else.
    static let help = Color(hex: 0xE11D33)
}

/// A colour with a light and a dark version.
nonisolated struct Adaptive: ShapeStyle {
    let light: Color
    let dark: Color

    init(light: Color, dark: Color) {
        self.light = light
        self.dark = dark
    }

    init(_ light: UInt32, dark: UInt32) {
        self.init(light: Color(hex: light), dark: Color(hex: dark))
    }

    func resolve(in environment: EnvironmentValues) -> Color {
        environment.colorScheme == .dark ? dark : light
    }
}

/// Use it as `Theme.box`.
nonisolated struct BoxFill: ShapeStyle {
    func resolve(in environment: EnvironmentValues) -> Color {
        (environment.isInCard ? Theme.soft : Theme.card).resolve(in: environment)
    }
}

nonisolated private struct IsInCardKey: EnvironmentKey {
    static let defaultValue = false
}

nonisolated extension EnvironmentValues {
    /// Whether this is on something white, or its dark version.
    var isInCard: Bool {
        get { self[IsInCardKey.self] }
        set { self[IsInCardKey.self] = newValue }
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
    /// Two or three words that fill the width.
    case huge
    /// The name of a screen or of its main thing.
    case big
    /// The name of a ride on its photo.
    case photo
    /// The name of a page that opened from another one.
    case heading
    /// A number that riders look for.
    case number
    /// The name of a row.
    case strong
    /// The words on a large button.
    case button
    case chip
    case body
    case small
    /// The smallest text, such as under an icon.
    case tiny

    var font: Font {
        switch self {
        case .huge: .hanken("Bold", 58, .largeTitle)
        case .big: .hanken("Bold", 40, .largeTitle)
        case .photo: .hanken("SemiBold", 32, .title)
        case .heading: .hanken("Bold", 23, .title2)
        case .number: .hanken("SemiBold", 22, .title3)
        case .strong: .hanken("SemiBold", 16.5, .headline)
        case .button: .hanken("SemiBold", 17, .headline)
        case .chip: .hanken("Medium", 15, .subheadline)
        case .body: .hanken("Regular", 16, .body)
        case .small: .hanken("Regular", 14, .subheadline)
        case .tiny: .hanken("Medium", 13, .caption)
        }
    }

    /// Large letters look better closer together.
    var tracking: CGFloat {
        switch self {
        case .huge: -2.2
        case .big: -1.5
        case .photo: -0.9
        case .heading, .number: -0.5
        case .strong, .button, .chip, .body, .small, .tiny: 0
        }
    }
}

nonisolated extension Font {
    static func hanken(_ weight: String, _ size: CGFloat, _ style: Font.TextStyle) -> Font {
        .custom("HankenGrotesk-\(weight)", size: size, relativeTo: style)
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
            .environment(\.isInCard, false)
    }

    /// For what is on a card that isn't a `box()`.
    func inCard() -> some View { environment(\.isInCard, true) }

    /// For what is on a photo or on a dark card, in both modes.
    func onDark() -> some View {
        foregroundStyle(Theme.ink).tint(.white).inCard().environment(\.colorScheme, .dark)
    }

    /// For what is on white, in both modes.
    func onLight() -> some View {
        foregroundStyle(Theme.ink).tint(.black).inCard().environment(\.colorScheme, .light)
    }
}
