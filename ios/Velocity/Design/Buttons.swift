import SwiftUI

/// The large button of a page.
struct GoStyle: ButtonStyle {
    enum Kind { case main, quiet, help }

    @Environment(\.isEnabled) private var isEnabled
    let kind: Kind

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 10) { configuration.label }
            .text(.button)
            .multilineTextAlignment(.center)
            .minimumScaleFactor(0.8)
            .padding(.horizontal, 18)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 60)
            .foregroundStyle(ink)
            .background(fill, in: .capsule)
            .contentShape(.capsule)
            .opacity(isEnabled ? 1 : 0.4)
            .pressed(configuration.isPressed)
    }

    private var ink: AnyShapeStyle {
        switch kind {
        case .main: AnyShapeStyle(Theme.onMain)
        case .quiet: AnyShapeStyle(Theme.ink)
        case .help: AnyShapeStyle(.white)
        }
    }

    private var fill: AnyShapeStyle {
        switch kind {
        case .main: AnyShapeStyle(Theme.main)
        case .quiet: AnyShapeStyle(Theme.box)
        case .help: AnyShapeStyle(Theme.help)
        }
    }
}

/// For a whole row or picture that can be tapped. It only shows that it is being pressed.
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.contentShape(.rect).pressed(configuration.isPressed)
    }
}

/// A small button with only words, such as "Clear".
struct WordStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 8) { configuration.label }
            .font(.hanken("SemiBold", 15, .subheadline))
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, 16)
            .frame(minHeight: 44)
            .background(Theme.box, in: .capsule)
            .contentShape(.capsule)
            .opacity(isEnabled ? 1 : 0.4)
            .pressed(configuration.isPressed)
    }
}

/// One of a few choices next to each other.
struct ChipStyle: ButtonStyle {
    let isOn: Bool

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 8) { configuration.label }
            .text(.chip)
            .lineLimit(1)
            .foregroundStyle(isOn ? Theme.onMain : Theme.ink)
            .padding(.horizontal, 17)
            .frame(minHeight: 44)
            .background(isOn ? AnyShapeStyle(Theme.main) : AnyShapeStyle(Theme.box), in: .capsule)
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

/// The look of a round button, also for links.
struct RoundIcon: View {
    let icon: Icon
    var size: CGFloat = 48
    /// On a map or a photo.
    var floats = false

    var body: some View {
        Symbol(icon, size: size * 0.44)
            .foregroundStyle(Theme.ink)
            .frame(width: size, height: size)
            .background(floats ? AnyShapeStyle(Theme.card) : AnyShapeStyle(Theme.box), in: .circle)
            .shadow(color: .black.opacity(floats ? 0.2 : 0), radius: 9, y: 4)
            .contentShape(.circle)
    }
}

struct RoundButton: View {
    let icon: Icon
    /// What it does. It is read to riders who can't see the icon.
    let name: String
    var size: CGFloat = 48
    var floats = false
    let action: () -> Void

    var body: some View {
        Button(action: action) { RoundIcon(icon: icon, size: size, floats: floats) }
            .buttonStyle(.press)
            .accessibilityLabel(name)
    }
}

/// A few words on a photo, such as when the ride starts.
struct Tag: View {
    let text: String
    var isWhite = false
    /// A small dot in front, for something that is next or happening now.
    var hasDot = false

    var body: some View {
        HStack(spacing: 8) {
            if hasDot { Circle().frame(width: 8, height: 8) }
            Text(text).text(.chip).lineLimit(1)
        }
        .foregroundStyle(isWhite ? Theme.ink.light : Color.white)
        .padding(.horizontal, 15)
        .frame(minHeight: 38)
        .background(isWhite ? Color.white : Theme.bar.light, in: .capsule)
    }
}
