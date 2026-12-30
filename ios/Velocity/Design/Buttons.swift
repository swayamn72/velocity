import SwiftUI

/// The large button of a card.
struct GoStyle: ButtonStyle {
    enum Kind { case main, quiet, help, dark }

    @Environment(\.isEnabled) private var isEnabled
    let kind: Kind

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 10) { configuration.label }
            .font(.custom("Sora-ExtraBold", size: 17.5, relativeTo: .headline))
            .multilineTextAlignment(.center)
            .minimumScaleFactor(0.8)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 58)
            .foregroundStyle(text)
            .background(fill, in: .rect(cornerRadius: 24))
            .overlay {
                if kind == .quiet {
                    RoundedRectangle(cornerRadius: 24).strokeBorder(Theme.border)
                }
            }
            .contentShape(.rect(cornerRadius: 24))
            .opacity(isEnabled ? 1 : 0.45)
            .pressed(configuration.isPressed)
    }

    private var text: AnyShapeStyle {
        switch kind {
        case .main: AnyShapeStyle(Theme.onGradient)
        case .quiet: AnyShapeStyle(Theme.ink)
        case .help, .dark: AnyShapeStyle(.white)
        }
    }

    private var fill: AnyShapeStyle {
        switch kind {
        case .main: AnyShapeStyle(Theme.gradient)
        case .quiet: AnyShapeStyle(Theme.box)
        case .help: AnyShapeStyle(Theme.help)
        case .dark: AnyShapeStyle(Theme.onGradient)
        }
    }
}

/// For a whole row or picture that can be tapped. It only shows that it is being pressed.
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.contentShape(.rect).pressed(configuration.isPressed)
    }
}

/// A small button with only words, such as "Add stop".
struct WordStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 6) { configuration.label }
            .text(.strong)
            .foregroundStyle(Theme.accent)
            .frame(minHeight: 44)
            .contentShape(.rect)
            .opacity(isEnabled ? 1 : 0.45)
            .pressed(configuration.isPressed)
    }
}

/// One of a few choices next to each other.
struct ChipStyle: ButtonStyle {
    let isOn: Bool

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 7) { configuration.label }
            .font(.custom("Sora-Bold", size: 15, relativeTo: .subheadline))
            .foregroundStyle(isOn ? AnyShapeStyle(Theme.onGradient) : AnyShapeStyle(Theme.ink))
            .padding(.horizontal, 16)
            .frame(minHeight: 44)
            .background(isOn ? AnyShapeStyle(Theme.gradient) : AnyShapeStyle(Theme.box), in: .capsule)
            .contentShape(.capsule)
            .pressed(configuration.isPressed)
    }
}

extension ButtonStyle where Self == GoStyle {
    static func go(_ kind: GoStyle.Kind = .main) -> GoStyle { GoStyle(kind: kind) }
}

extension ButtonStyle where Self == PressStyle {
    static var press: PressStyle { PressStyle() }
}

extension ButtonStyle where Self == WordStyle {
    static var words: WordStyle { WordStyle() }
}

extension ButtonStyle where Self == ChipStyle {
    static func chip(isOn: Bool) -> ChipStyle { ChipStyle(isOn: isOn) }
}

extension View {
    fileprivate func pressed(_ isPressed: Bool) -> some View {
        scaleEffect(isPressed ? 0.97 : 1)
            .opacity(isPressed ? 0.8 : 1)
            .animation(.easeOut(duration: 0.15), value: isPressed)
    }
}

/// The look of a round button, also for links and menus.
struct RoundIcon: View {
    let icon: Icon
    var size: CGFloat = 44

    var body: some View {
        Symbol(icon, size: size * 0.46)
            .frame(width: size, height: size)
            .background(Theme.glass, in: .circle)
            .overlay { Circle().strokeBorder(Theme.border) }
            .contentShape(.circle)
    }
}

struct RoundButton: View {
    let icon: Icon
    /// What it does. It is read to riders who can't see the icon.
    let name: String
    var size: CGFloat = 44
    let action: () -> Void

    var body: some View {
        Button(action: action) { RoundIcon(icon: icon, size: size) }
            .buttonStyle(.press)
            .accessibilityLabel(name)
    }
}
