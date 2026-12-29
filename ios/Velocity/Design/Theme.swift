import SwiftUI

/// Every colour of the app, except the accent, which is in Assets.xcassets/AccentColor.
/// To try another look, change these and the accent.
nonisolated enum Theme {
    /// Behind everything, with two soft glows at the top.
    static let page = Adaptive(light: Color(hex: 0xF3F2EC), dark: Color(hex: 0x0F0D14))
    static let glowLeft = Adaptive(light: Color(hex: 0xC9D6FF), dark: Color(hex: 0x1B3478))
    static let glowRight = Adaptive(light: Color(hex: 0xC4F1F8), dark: Color(hex: 0x0D4F57))
    /// Cards and rows.
    static let glass = Adaptive(light: .white.opacity(0.78), dark: .white.opacity(0.08))
    static let line = Adaptive(light: .white, dark: .white.opacity(0.16))
    /// Things on top of a map, which must stay readable.
    static let panel = Adaptive(light: Color(hex: 0xF8F7F2), dark: Color(hex: 0x1A1822))
    /// The strongest plain button.
    static let solid = Adaptive(light: Color(hex: 0x141414), dark: .white)
    static let onSolid = Adaptive(light: .white, dark: Color(hex: 0x141414))
    /// For the one most important thing on a screen.
    static let gradient = LinearGradient(
        colors: [Color(hex: 0x86A8FF), Color(hex: 0x7FE0F2), Color(hex: 0xC9F5C0)],
        startPoint: .topLeading, endPoint: .bottomTrailing)
    static let onGradient = Color(hex: 0x121212)
    /// Only for asking for help, so that it never looks like anything else.
    static let help = Color(hex: 0xE01F3D)
}

/// A colour with a light and a dark version.
nonisolated struct Adaptive: ShapeStyle {
    let light: Color
    let dark: Color

    func resolve(in environment: EnvironmentValues) -> Color { color(environment.colorScheme) }
    func color(_ scheme: ColorScheme) -> Color { scheme == .dark ? dark : light }
}

nonisolated extension Color {
    init(hex: UInt32) {
        self.init(
            red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255)
    }
}

/// The background of every screen.
struct Glow: View {
    @Environment(\.colorScheme) private var scheme
    var base = Theme.page

    var body: some View {
        ZStack {
            Rectangle().fill(base)
            glow(Theme.glowLeft.color(scheme), at: UnitPoint(x: 0.1, y: 0))
            glow(Theme.glowRight.color(scheme), at: UnitPoint(x: 0.95, y: 0))
        }
    }

    private func glow(_ color: Color, at center: UnitPoint) -> some View {
        RadialGradient(
            colors: [color, color.opacity(0)], center: center, startRadius: 0, endRadius: 380)
    }
}

/// A normal list, with glass rows on the glowing background.
struct GlassList<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        List { GlassRows { content } }.onGlow()
    }
}

struct GlassRows<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        Group { content }.listRowBackground(Rectangle().fill(Theme.glass))
    }
}

extension View {
    func onGlow() -> some View {
        scrollContentBackground(.hidden)
            .background { Glow().ignoresSafeArea() }
            .readableTitle()
    }

    /// Since iOS 26 content is visible behind the title. This keeps the title readable.
    @ViewBuilder
    private func readableTitle() -> some View {
        if #available(iOS 26, *) { scrollEdgeEffectStyle(.hard, for: .top) } else { self }
    }

    /// For a row of a list that draws its own card.
    func cardRow() -> some View {
        listRowBackground(Color.clear)
            .listRowInsets(EdgeInsets(top: 6, leading: 0, bottom: 6, trailing: 0))
            .listRowSeparator(.hidden)
    }

    func glassCard(padding: CGFloat = 18) -> some View {
        self.padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.glass, in: .rect(cornerRadius: 26))
            .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Theme.line) }
    }

    func gradientCard() -> some View {
        padding(20)
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(Theme.onGradient)
            .background(Theme.gradient, in: .rect(cornerRadius: 26))
    }
}
