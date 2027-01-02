import SwiftUI

extension View {
    /// A soft shadow for what floats over the map or over the page.
    func lifted(_ color: Color = .black) -> some View {
        shadow(color: color.opacity(0.2), radius: 12, y: 6)
    }

    /// A large card over the map or over another page. What scrolls inside it stays inside.
    func cardSurface(radius: CGFloat = 38) -> some View {
        inCard()
            .background(Theme.card)
            .clipShape(.rect(cornerRadius: radius))
            .overlay { RoundedRectangle(cornerRadius: radius).strokeBorder(Theme.line) }
            .lifted()
    }

    /// For the one thing on a page that matters most, such as the next turn. It is dark in
    /// both modes, so what is on it is always light.
    func darkCard(padding: CGFloat = 22) -> some View {
        self.padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .onDark()
            .background(Theme.bar, in: .rect(cornerRadius: 36))
            .overlay {
                RoundedRectangle(cornerRadius: 36).strokeBorder(.white.opacity(0.11))
            }
    }

    /// A card on the page, or a box inside a card.
    func box(padding: CGFloat = 16) -> some View {
        modifier(BoxLook(padding: padding))
    }

    /// Something small that floats on the map.
    func floating() -> some View {
        inCard()
            .padding(.horizontal, 18)
            .padding(.vertical, 13)
            .background(Theme.card, in: .rect(cornerRadius: 26))
            .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Theme.line) }
            .lifted()
    }
}

private struct BoxLook: ViewModifier {
    @Environment(\.isInCard) private var isInCard
    let padding: CGFloat

    func body(content: Content) -> some View {
        content
            // What is inside gets the other colour, so that it stands out again.
            .environment(\.isInCard, !isInCard)
            .padding(.horizontal, padding + 2)
            .padding(.vertical, padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.box, in: .rect(cornerRadius: isInCard ? 22 : 26))
    }
}

/// A thin line between two rows of the same card.
struct Line: View {
    var body: some View { Rectangle().fill(Theme.line).frame(height: 1) }
}

/// An icon or a picture, a name with a line below it, and something at the end.
struct Row<Start: View, End: View>: View {
    private let title: String
    private let detail: String?
    private let start: Start
    private let end: End

    init(
        _ title: String, _ detail: String? = nil,
        @ViewBuilder start: () -> Start, @ViewBuilder end: () -> End
    ) {
        self.title = title
        self.detail = detail
        self.start = start()
        self.end = end()
    }

    var body: some View {
        HStack(spacing: 12) {
            start
            VStack(alignment: .leading, spacing: 2) {
                Text(title).text(.strong)
                if let detail { Text(detail).note() }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            end
        }
    }
}

extension Row where End == EmptyView {
    init(_ title: String, _ detail: String? = nil, @ViewBuilder start: () -> Start) {
        self.init(title, detail, start: start, end: { EmptyView() })
    }
}

extension Row where Start == Symbol {
    init(_ icon: Icon, _ title: String, _ detail: String? = nil, @ViewBuilder end: () -> End) {
        self.init(title, detail, start: { Symbol(icon) }, end: end)
    }
}

extension Row where Start == Symbol, End == EmptyView {
    init(_ icon: Icon, _ title: String, _ detail: String? = nil) {
        self.init(title, detail, start: { Symbol(icon) }, end: { EmptyView() })
    }
}

extension Row where Start == Symbol, End == Forward {
    /// Opens another page.
    init(opening icon: Icon, _ title: String, _ detail: String? = nil) {
        self.init(title, detail, start: { Symbol(icon) }, end: { Forward() })
    }
}

/// The arrow at the end of a row that opens something.
struct Forward: View {
    var body: some View {
        Symbol(.forward, size: 18).foregroundStyle(Theme.dim)
    }
}

struct SectionTitle: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).text(.button)
            .padding(.top, 12)
            .padding(.horizontal, 4)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Shown where there is nothing yet, with what the rider can do about it.
struct Nothing<Actions: View>: View {
    let icon: Icon
    let title: String
    let text: String
    @ViewBuilder let actions: Actions

    var body: some View {
        VStack(spacing: 10) {
            Symbol(icon, size: 30)
                .frame(width: 70, height: 70)
                .background(Theme.box, in: .circle)
            Text(title).text(.heading).multilineTextAlignment(.center)
            Text(text).note().multilineTextAlignment(.center)
            actions.padding(.top, 6)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 22)
    }
}

extension Nothing where Actions == EmptyView {
    init(_ icon: Icon, _ title: String, _ text: String) {
        self.init(icon: icon, title: title, text: text) { EmptyView() }
    }
}

/// While something is loading.
struct Waiting: View {
    var body: some View {
        ProgressView().controlSize(.large).frame(maxWidth: .infinity).padding(.vertical, 36)
    }
}
