import SwiftUI

extension View {
    /// What every page without a map has in common.
    func pageLook() -> some View {
        frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { Rectangle().fill(Theme.page).ignoresSafeArea() }
            .withoutNavigationBar()
            .velocityLook()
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
            case .none: EmptyView()
            }
            Text(title).text(.heading)
                .lineLimit(2)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
            actions
        }
        .frame(minHeight: 48)
    }
}

extension PageHeader where Actions == EmptyView {
    init(title: String, leave: Leave = .back) {
        self.init(title: title, leave: leave) { EmptyView() }
    }
}

/// The first line of a tab, or of a page that fills the screen: its name in large letters.
struct BigHeader<Actions: View>: View {
    let title: String
    @ViewBuilder let actions: Actions

    var body: some View {
        HStack(spacing: 12) {
            Text(title).text(.big)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
            actions
        }
        .frame(minHeight: 52)
        .padding(.leading, 4)
        .padding(.bottom, 4)
    }
}

/// A page without a map. Its content scrolls below the header, and the footer, such as a Save
/// button, stays.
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
        VStack(spacing: 0) {
            PageHeader(title: title, leave: leave) { actions }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 10)
            PageScroll { content }
            footer.padding(.horizontal, 16).padding(.vertical, 10)
        }
        .pageLook()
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

/// The part of a page that scrolls.
struct PageScroll<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) { content }
                .padding(.horizontal, 16)
                .padding(.top, 2)
                .padding(.bottom, 18)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
    }
}

/// The first page of a tab. Everything scrolls, and the tabs float over it.
struct TabPage<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        PageScroll {
            content
            // The last row can be scrolled to above the tabs.
            Color.clear.frame(height: TabBar.space - 28)
        }
        .padding(.top, 8)
        .withTabs()
        .pageLook()
    }
}

extension View {
    /// The tabs over the lower edge. What is behind them fades away, so that it doesn't look
    /// cut off.
    func withTabs(fades: Bool = true) -> some View {
        frame(maxWidth: .infinity, maxHeight: .infinity)
            .overlay(alignment: .bottom) {
                if fades {
                    Rectangle().fill(Theme.page)
                        .frame(height: TabBar.space)
                        .mask {
                            LinearGradient(
                                colors: [.clear, .black], startPoint: .top, endPoint: .bottom)
                        }
                        .allowsHitTesting(false)
                }
            }
            .overlay(alignment: .bottom) { TabBar() }
            .ignoresSafeArea(.all, edges: .bottom)
    }
}

/// Over the top of a photo. The time and the battery of the phone are in the colour of the
/// page's text, and can't be read on every photo.
struct TopFade: View {
    var body: some View {
        Rectangle().fill(Theme.page).opacity(0.6)
            .frame(height: 120)
            .mask { LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom) }
            .allowsHitTesting(false)
    }
}

/// A page that starts with a large photo. Only the buttons at the top and bottom stay.
struct PhotoPage<Content: View, Actions: View, Footer: View>: View {
    @Environment(\.dismiss) private var dismiss
    /// Empty while it is loading.
    let picture: String?
    let title: String
    /// Small words above the name, such as when it starts.
    var tags: [String] = []
    var detail: String?
    @ViewBuilder let content: Content
    @ViewBuilder let actions: Actions
    @ViewBuilder let footer: Footer
    /// The rows of the page are then below the buttons at the top.
    @State private var isPastPhoto = false

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    header
                        .onGeometryChange(for: Bool.self) {
                            $0.frame(in: .scrollView).maxY < 130
                        } action: {
                            isPastPhoto = $0
                        }
                    VStack(alignment: .leading, spacing: 10) { content }.padding(.horizontal, 16)
                }
                .padding(.bottom, 18)
            }
            .scrollIndicators(.hidden)
            .ignoresSafeArea(.container, edges: .top)
            footer.padding(.horizontal, 16).padding(.vertical, 10)
        }
        .overlay(alignment: .top) {
            HStack(spacing: 8) {
                RoundButton(icon: .back, name: "Back", floats: true) { dismiss() }
                Spacer()
                actions
            }
            .padding(.horizontal, 16)
            .padding(.top, 6)
            .background {
                band
                    .opacity(isPastPhoto ? 1 : 0)
                    .animation(.easeOut(duration: 0.2), value: isPastPhoto)
            }
        }
        .pageLook()
    }

    /// Hides the rows behind the buttons, and fades out just below them.
    private var band: some View {
        Rectangle().fill(Theme.page)
            .mask {
                LinearGradient(
                    stops: [.init(color: .black, location: 0.82), .init(color: .clear, location: 1)],
                    startPoint: .top, endPoint: .bottom)
            }
            .padding(.bottom, -22)
            .ignoresSafeArea(edges: .top)
            .allowsHitTesting(false)
    }

    private var header: some View {
        Group {
            if let picture { Scenery(name: picture) } else { Rectangle().fill(Theme.bar) }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 430)
        .overlay(alignment: .top) { TopFade() }
        .overlay { Shade(from: 0.4) }
        .overlay(alignment: .bottomLeading) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    ForEach(tags, id: \.self) { Tag(text: $0, isWhite: true) }
                }
                Text(title).text(.big)
                    .lineLimit(2)
                    .minimumScaleFactor(0.6)
                    .accessibilityAddTraits(.isHeader)
                if let detail { Text(detail).text(.chip) }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 24)
            .onDark()
        }
        .clipShape(.rect(bottomLeadingRadius: 40, bottomTrailingRadius: 40))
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
    private var leftButton: RoundButton?
    private var buttons: AnyView?
    private var hasTabs = false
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
            map.covered(top: max(topEdge, 60), bottom: covered, left: leftButton == nil ? 0 : 62)
                .overlay {
                    pin?.padding(.top, max(topEdge, 60))
                        .padding(.bottom, covered)
                        .allowsHitTesting(false)
                }
                .ignoresSafeArea()
            VStack(spacing: 0) {
                top.padding(.horizontal, 14)
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxY } action: {
                        topEdge = $0
                    }
                    .layoutPriority(2)
                Color.clear
                    .frame(maxWidth: .infinity, minHeight: freeMap, maxHeight: .infinity)
                    .allowsHitTesting(false)
                    .overlay(alignment: .bottom) {
                        HStack(spacing: 10) {
                            leftButton
                            Spacer()
                            buttons
                        }
                        .padding(.horizontal, 16)
                    }
                VStack(spacing: 0) {
                    FittingScroll {
                        VStack(alignment: .leading, spacing: 12) { content }
                            .padding([.horizontal, .top], 16)
                            .padding(.bottom, 12)
                            .frame(maxWidth: .infinity)
                    }
                    footer.padding(.horizontal, 14).padding(.bottom, 14)
                }
                .cardSurface()
                .padding(10)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                // The card gets all the space it needs, and the map keeps the rest.
                .layoutPriority(1)
                if hasTabs { TabBar() }
            }
            .ignoresSafeArea(.container, edges: .bottom)
        }
        .background { Rectangle().fill(Theme.page).ignoresSafeArea() }
        .withoutNavigationBar()
        .velocityLook()
    }

    private var covered: CGFloat {
        cardHeight + (hasTabs ? TabBar.height + TabBar.edge : 0)
    }
}

extension MapPage {
    /// Round buttons just above the card, on the right.
    func mapButtons(@ViewBuilder _ buttons: () -> some View) -> MapPage {
        var copy = self
        copy.buttons = AnyView(buttons())
        return copy
    }

    /// One on the left. The button that says who made the map moves next to it.
    func leftMapButton(_ button: RoundButton) -> MapPage {
        var copy = self
        copy.leftButton = button
        return copy
    }

    /// For the first page of a tab, which has the tabs below its card.
    func aboveTabs() -> MapPage {
        var copy = self
        copy.hasTabs = true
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
