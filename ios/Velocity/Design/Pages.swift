import SwiftUI

/// The background behind the cards of pages without a map.
struct Backdrop: View {
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let strength = scheme == .dark ? 0.4 : 0.55
        ZStack {
            Rectangle().fill(Theme.page)
            glow(Color(hex: 0x7B4DFF).opacity(strength * 0.8), at: UnitPoint(x: 0.1, y: 0))
            glow(Color(hex: 0xF29BE0).opacity(strength), at: UnitPoint(x: 0.95, y: 0))
        }
        .ignoresSafeArea()
    }

    private func glow(_ color: Color, at center: UnitPoint) -> some View {
        RadialGradient(
            colors: [color, color.opacity(0)], center: center, startRadius: 0, endRadius: 320)
    }
}

/// Scrolls only if its content doesn't fit, and is never taller than its content.
struct FittingScroll<Content: View>: View {
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 0

    var body: some View {
        ScrollView {
            content.onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .frame(maxHeight: height)
    }
}

/// How the rider leaves a page.
enum Leave {
    /// Back to the page it was opened from.
    case back
    /// It opened on top of another page.
    case close
    /// Back to the step before, on the same page.
    case step(() -> Void)
    case none
}

/// The first line of a page: the way back, its name, and buttons.
struct PageHeader<Actions: View>: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    var leave = Leave.back
    @ViewBuilder let actions: Actions

    var body: some View {
        HStack(spacing: 12) {
            switch leave {
            case .back: RoundButton(icon: .back, name: "Back") { dismiss() }
            case .close: RoundButton(icon: .close, name: "Close") { dismiss() }
            case .step(let goBack): RoundButton(icon: .back, name: "Back", action: goBack)
            case .none: EmptyView()
            }
            Text(title).text(.heading)
                .lineLimit(2)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
            actions
        }
        .frame(minHeight: 44)
    }
}

extension PageHeader where Actions == EmptyView {
    init(title: String, leave: Leave = .back) {
        self.init(title: title, leave: leave) { EmptyView() }
    }
}

/// A page without a map: one large card with a header. Its content scrolls, and the footer,
/// such as a Save button, stays.
struct Page<Actions: View, Content: View, Footer: View>: View {
    private let title: String
    private let leave: Leave
    private let actions: Actions
    private let content: Content
    private let footer: Footer

    init(
        _ title: String, leave: Leave = .back, @ViewBuilder content: () -> Content,
        @ViewBuilder actions: () -> Actions, @ViewBuilder footer: () -> Footer
    ) {
        self.title = title
        self.leave = leave
        self.actions = actions()
        self.content = content()
        self.footer = footer()
    }

    var body: some View {
        FullCard {
            PageHeader(title: title, leave: leave) { actions }
                .padding([.horizontal, .top], 16)
                .padding(.bottom, 12)
        } content: {
            content
        } footer: {
            footer
        }
    }
}

extension Page where Actions == EmptyView, Footer == EmptyView {
    init(_ title: String, leave: Leave = .back, @ViewBuilder content: () -> Content) {
        self.init(
            title, leave: leave, content: content, actions: { EmptyView() },
            footer: { EmptyView() })
    }
}

extension Page where Footer == EmptyView {
    init(
        _ title: String, leave: Leave = .back, @ViewBuilder content: () -> Content,
        @ViewBuilder actions: () -> Actions
    ) {
        self.init(
            title, leave: leave, content: content, actions: actions, footer: { EmptyView() })
    }
}

extension Page where Actions == EmptyView {
    init(
        _ title: String, leave: Leave = .back, @ViewBuilder content: () -> Content,
        @ViewBuilder footer: () -> Footer
    ) {
        self.init(title, leave: leave, content: content, actions: { EmptyView() }, footer: footer)
    }
}

/// The card of a page without a map. The first page of a tab uses it directly.
struct FullCard<Header: View, Content: View, Footer: View>: View {
    @ViewBuilder let header: Header
    @ViewBuilder let content: Content
    @ViewBuilder let footer: Footer

    var body: some View {
        VStack(spacing: 0) {
            header
            ScrollView {
                VStack(alignment: .leading, spacing: 12) { content }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 18)
                    .frame(maxWidth: .infinity)
            }
            .scrollIndicators(.hidden)
            .scrollDismissesKeyboard(.interactively)
            footer.padding(.horizontal, 16).padding(.vertical, 12)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .cardSurface()
        .padding(.horizontal, 8)
        .padding(.vertical, 8)
        .ignoresSafeArea(.container, edges: .bottom)
        .background { Backdrop() }
        .withoutNavigationBar()
        .velocityLook()
    }
}

/// A page with the map: something small at the top, and one card at the bottom. The map keeps
/// what it shows between them.
struct MapPage<Top: View, Content: View, Footer: View>: View {
    private let map: VelocityMap
    /// This much of the map stays free, however long the card is.
    private let freeMap: CGFloat
    private let top: Top
    private let content: Content
    private let footer: Footer
    private var buttons: AnyView?
    private var pin: AnyView?
    @State private var topEdge: CGFloat = 0
    @State private var cardHeight: CGFloat = 0

    init(
        map: VelocityMap, freeMap: CGFloat = 200, @ViewBuilder top: () -> Top,
        @ViewBuilder content: () -> Content, @ViewBuilder footer: () -> Footer
    ) {
        self.map = map
        self.freeMap = freeMap
        self.top = top()
        self.content = content()
        self.footer = footer()
    }

    var body: some View {
        ZStack {
            map.covered(top: max(topEdge, 60), bottom: cardHeight)
                .overlay {
                    pin?.padding(.top, max(topEdge, 60))
                        .padding(.bottom, cardHeight)
                        .allowsHitTesting(false)
                }
                .ignoresSafeArea()
            VStack(spacing: 0) {
                top.padding(.horizontal, 12)
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxY } action: {
                        topEdge = $0
                    }
                    .layoutPriority(2)
                Color.clear
                    .frame(maxWidth: .infinity, minHeight: freeMap, maxHeight: .infinity)
                    .allowsHitTesting(false)
                    .overlay(alignment: .bottomTrailing) { buttons?.padding(.trailing, 14) }
                VStack(spacing: 0) {
                    FittingScroll {
                        VStack(alignment: .leading, spacing: 13) { content }
                            .padding([.horizontal, .top], 18)
                            .padding(.bottom, 12)
                            .frame(maxWidth: .infinity)
                    }
                    footer.padding(.horizontal, 14).padding(.bottom, 10)
                }
                .cardSurface()
                .padding(10)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                // The card gets all the space it needs, and the map keeps the rest.
                .layoutPriority(1)
            }
            .ignoresSafeArea(.container, edges: .bottom)
        }
        .background { Rectangle().fill(Theme.page).ignoresSafeArea() }
        .withoutNavigationBar()
        .velocityLook()
    }
}

extension MapPage {
    /// Round buttons just above the card, on the right.
    func mapButtons(@ViewBuilder _ buttons: () -> some View) -> MapPage {
        var copy = self
        copy.buttons = AnyView(buttons())
        return copy
    }

    /// Stays in the middle of what the map shows, while the map moves under it.
    func pinned(@ViewBuilder _ pin: () -> some View) -> MapPage {
        var copy = self
        copy.pin = AnyView(pin().frame(maxWidth: .infinity, maxHeight: .infinity))
        return copy
    }
}

extension MapPage where Footer == EmptyView {
    init(
        map: VelocityMap, freeMap: CGFloat = 200, @ViewBuilder top: () -> Top,
        @ViewBuilder content: () -> Content
    ) {
        self.init(
            map: map, freeMap: freeMap, top: top, content: content, footer: { EmptyView() })
    }
}

extension MapPage where Top == EmptyView {
    init(
        map: VelocityMap, freeMap: CGFloat = 200, @ViewBuilder content: () -> Content,
        @ViewBuilder footer: () -> Footer
    ) {
        self.init(
            map: map, freeMap: freeMap, top: { EmptyView() }, content: content, footer: footer)
    }
}

extension MapPage where Top == EmptyView, Footer == EmptyView {
    init(map: VelocityMap, freeMap: CGFloat = 200, @ViewBuilder content: () -> Content) {
        self.init(
            map: map, freeMap: freeMap, top: { EmptyView() }, content: content,
            footer: { EmptyView() })
    }
}

// MARK: - Going back

extension View {
    /// Our pages have their own header. Swiping from the left edge still goes back.
    func withoutNavigationBar() -> some View {
        toolbar(.hidden, for: .navigationBar)
            .toolbar(.hidden, for: .tabBar)
            .background { SwipeBack().frame(width: 0, height: 0).accessibilityHidden(true) }
    }
}

/// iOS turns the swipe off when its own bar is hidden. This turns it on again.
private struct SwipeBack: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> Helper { Helper() }
    func updateUIViewController(_ helper: Helper, context: Context) {}

    final class Helper: UIViewController, UIGestureRecognizerDelegate {
        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            navigationController?.interactivePopGestureRecognizer?.delegate = self
            navigationController?.interactivePopGestureRecognizer?.isEnabled = true
        }

        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
            (navigationController?.viewControllers.count ?? 0) > 1
        }
    }
}
