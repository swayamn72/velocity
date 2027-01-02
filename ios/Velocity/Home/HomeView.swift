import SwiftUI

/// The Home tab: my next ride as one large photo.
struct HomeView: View {
    @Environment(Session.self) private var session
    @Environment(Tabs.self) private var tabs
    @Environment(\.scenePhase) private var phase
    @State private var rides: [RideSummary]?
    @State private var invites: [RideSummary] = []
    /// The next ride with its places and riders.
    @State private var next: Ride?
    @State private var route: Route?
    @State private var chosen = Shown.upcoming
    @State private var live: LiveRide?
    @State private var path: [Goal] = []
    @State private var error: (any Error)?

    /// Which rides the large cards are about.
    private enum Shown { case upcoming, invites, past }

    private enum Goal: Hashable {
        case ride(RideView.Source)
        case all
        /// Riders who want to join this ride.
        case requests(UUID)
    }

    /// So much of a large card is behind the tabs.
    private static let behindTabs: CGFloat = 76

    var body: some View {
        NavigationStack(path: $path) {
            GeometryReader { space in
                // The card ends just below the tabs, but small phones have to scroll to its end.
                let height = min(max(space.size.height - 262, 410), 640)
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        hello.padding(.horizontal, 18)
                        TwoLines("Just", "ride").padding(.horizontal, 20)
                        choices
                        cards(height)
                    }
                    .padding(.top, 2)
                    .padding(.bottom, 30)
                }
                .scrollIndicators(.hidden)
                .refreshable { await load() }
            }
            .padding(.top, 6)
            .withTabs(fades: false)
            .pageLook()
            .navigationDestination(for: Goal.self) { goal in
                switch goal {
                case .ride(let source): RideView(source: source)
                case .all: MyRidesView { path.append(.ride(.ride($0))) }
                case .requests(let ride): RequestsView(rideId: ride)
                }
            }
        }
        .fullScreenCover(item: $live, onDismiss: { Task { await load() } }) { LiveView(live: $0) }
        .onChange(of: session.rideToOpen, initial: true) {
            guard let ride = session.rideToOpen else { return }
            session.rideToOpen = nil
            path = [.ride(.ride(ride))]
        }
        .onChange(of: session.inviteToOpen, initial: true) {
            guard let code = session.inviteToOpen else { return }
            session.inviteToOpen = nil
            path = [.ride(.invite(code))]
        }
        // Also runs after coming back from a ride.
        .task(id: path.isEmpty) { if path.isEmpty { await load() } }
        .onChange(of: phase) { if phase == .active { Task { await load() } } }
        .errorAlert($error)
    }

    private var hello: some View {
        HStack(spacing: 12) {
            if let me = session.profile {
                Button { tabs.selected = .profile } label: {
                    RiderPicture(rider: me.id, photo: me.photoId, size: 46)
                }
                .buttonStyle(.press)
                .accessibilityLabel("You")
            }
            VStack(alignment: .leading, spacing: 1) {
                let name = session.profile?.name?.split(separator: " ").first
                Text(name.map { "Hi, \($0)" } ?? "Hi").text(.strong)
                Text(question).note()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            RoundButton(icon: .calendar, name: "All my rides") { path.append(.all) }
        }
    }

    /// Such as "Ready for tomorrow?".
    private var question: String {
        guard let next = upcoming.first else { return "Where to next?" }
        if next.status == .live { return "Your ride is live" }
        let calendar = Calendar.current
        let days = calendar.dateComponents(
            [.day], from: calendar.startOfDay(for: .now), to: calendar.startOfDay(for: next.startsAt)
        ).day ?? 0
        return switch days {
        case ...0: "Ready for today?"
        case 1: "Ready for tomorrow?"
        case 2...6: "Ready for \(next.startsAt.formatted(.dateTime.weekday(.wide)))?"
        default: "Your next ride is waiting"
        }
    }

    // MARK: - Cards

    private var upcoming: [RideSummary] { Self.upcoming(of: rides ?? []) }

    /// The last invitation may just have been answered.
    private var shown: Shown {
        chosen == .invites && invites.isEmpty ? .upcoming : chosen
    }

    private var choices: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                choice(.upcoming, .compass, "Upcoming")
                if !invites.isEmpty {
                    choice(
                        .invites, .addRider,
                        invites.count == 1 ? "1 invitation" : "\(invites.count) invitations")
                }
                choice(.past, .flag, "Past rides")
            }
            .padding(.horizontal, 16)
        }
        .scrollIndicators(.hidden)
    }

    private func choice(_ what: Shown, _ icon: Icon, _ name: String) -> some View {
        Button { chosen = what } label: {
            Symbol(icon, size: 18)
            Text(name)
        }
        .buttonStyle(.chip(isOn: shown == what))
        .accessibilityAddTraits(shown == what ? .isSelected : [])
    }

    @ViewBuilder
    private func cards(_ height: CGFloat) -> some View {
        if let rides {
            switch shown {
            case .upcoming:
                if upcoming.isEmpty {
                    noRide(
                        height, "Where to next?",
                        "Plan a ride with your friends, or find one near you.")
                } else {
                    row(upcoming, height) { card($0, height) }
                }
            case .invites:
                row(invites, height) { invitation($0, height) }
            case .past:
                let past = rides.filter(\.isOver)
                if past.isEmpty {
                    noRide(height, "No rides yet", "Your finished rides show up here.")
                } else {
                    row(past, height) { finished($0, height) }
                }
            }
        } else if error == nil {
            Waiting()
        } else {
            Nothing(
                icon: .offline, title: "Can't load your rides", text: "Check your internet connection."
            ) {
                Button("Try again") { Task { await load() } }.buttonStyle(.go())
            }
            .padding(.horizontal, 16)
        }
    }

    /// Large cards next to each other. The edge of the next one shows that there are more.
    private func row(
        _ rides: [RideSummary], _ height: CGFloat, @ViewBuilder card: @escaping (RideSummary) -> some View
    ) -> some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 10) {
                ForEach(rides) { ride in
                    card(ride).containerRelativeFrame(.horizontal) { width, _ in
                        rides.count > 1 ? width - 20 : width
                    }
                }
            }
            .scrollTargetLayout()
        }
        .safeAreaPadding(.horizontal, 14)
        .scrollTargetBehavior(.viewAligned)
        .scrollIndicators(.hidden)
        .frame(height: height)
    }

    private func card(_ ride: RideSummary, _ height: CGFloat) -> some View {
        // Only the first one is loaded with its riders and its road.
        let full = next?.summary.id == ride.id ? next : nil
        let waiting = full?.details?.requestCount ?? 0
        let running = session.live.flatMap { $0.rideId == ride.id && !$0.isOver ? $0 : nil }
        // Buttons on the card are not inside its own button, so they get their place here.
        let extra: CGFloat = (waiting > 0 ? 48 : 0) + (running == nil ? 0 : 70)
        var facts = [Fact]()
        if let km = ride.roadKm { facts.append(Fact(.route, "\(km) km")) }
        if full != nil, let route {
            facts.append(Fact(.clock, route.seconds.asRideTime))
        } else if let host = ride.hostName {
            facts.append(Fact(.crown, host))
        }
        return Button { path.append(.ride(.ride(ride.id))) } label: {
            PhotoCard(
                picture: ride.scenery, title: ride.title, facts: facts, height: height,
                covered: Self.behindTabs + extra
            ) {
                Tag(text: ride.status == .live ? "Live now" : ride.startsAt.asRideDate(), hasDot: true)
                Spacer(minLength: 8)
                HelmetStack(
                    members: full?.details?.members ?? [], most: 3,
                    count: "\(ride.riderCount)/\(ride.maxRiders)")
            } more: {
                EmptyView()
            }
        }
        .buttonStyle(.press)
        .overlay(alignment: .bottomLeading) {
            VStack(alignment: .leading, spacing: 10) {
                if waiting > 0 {
                    Button { path.append(.requests(ride.id)) } label: {
                        Tag(text: Self.joinText(waiting), isWhite: true)
                    }
                    .buttonStyle(.press)
                }
                if let running {
                    Button("Back to the live map") { live = running }.buttonStyle(.go()).onDark()
                }
            }
            .padding(.horizontal, 20)
            .padding(.bottom, Self.behindTabs + 15)
        }
    }

    private func invitation(_ ride: RideSummary, _ height: CGFloat) -> some View {
        var facts = [Fact(.users, ride.placesLeft)]
        if let km = ride.roadKm { facts.insert(Fact(.route, "\(km) km"), at: 0) }
        return Button { path.append(.ride(.ride(ride.id))) } label: {
            PhotoCard(
                picture: ride.scenery, title: ride.title, facts: facts, height: height,
                covered: Self.behindTabs
            ) {
                Tag(text: ride.startsAt.asRideDate(), hasDot: true)
            } more: {
                Text("\(ride.hostName ?? "A rider") invites you").text(.strong)
            }
        }
        .buttonStyle(.press)
    }

    private func finished(_ ride: RideSummary, _ height: CGFloat) -> some View {
        var facts = [Fact(.users, ride.riders)]
        if let km = ride.roadKm { facts.insert(Fact(.route, "\(km) km"), at: 0) }
        return Button { path.append(.ride(.ride(ride.id))) } label: {
            PhotoCard(
                picture: ride.scenery, title: ride.title, facts: facts, height: height,
                covered: Self.behindTabs
            ) {
                Tag(text: ride.startsAt.formatted(.dateTime.weekday().day().month()))
            } more: {
                EmptyView()
            }
        }
        .buttonStyle(.press)
    }

    private func noRide(_ height: CGFloat, _ title: String, _ text: String) -> some View {
        PhotoCard(
            picture: "ride-rider", title: title, height: height, covered: Self.behindTabs + 140
        ) {
            EmptyView()
        } more: {
            Text(text)
        }
        .overlay(alignment: .bottom) {
            VStack(spacing: 10) {
                Button("Plan a ride") { tabs.isPlanning = true }.buttonStyle(.go())
                Button("Find rides near me") { tabs.selected = .explore }.buttonStyle(.go(.quiet))
            }
            .padding(.horizontal, 20)
            .padding(.bottom, Self.behindTabs + 15)
            .onDark()
        }
        .padding(.horizontal, 14)
    }

    static func joinText(_ count: Int) -> String {
        count == 1 ? "1 rider wants to join" : "\(count) riders want to join"
    }

    // MARK: - Loading

    /// The rides that this rider is really in. A live one comes first.
    static func upcoming(of rides: [RideSummary]) -> [RideSummary] {
        rides.filter { $0.myStatus == .approved && !$0.isOver }.sorted { a, b in
            (a.status == .live) == (b.status == .live)
                ? a.startsAt < b.startsAt : a.status == .live
        }
    }

    private func load() async {
        do {
            let new = try await session.api.myRides()
            await RideReminders.schedule(new)
            invites = try await session.api.myInvites()
            if let first = Self.upcoming(of: new).first {
                let ride = try await session.api.ride(first.id)
                if ride.details?.route != next?.details?.route { route = nil }
                next = ride
                rides = new
                if let places = ride.details?.route {
                    // Without it the card only leaves out how long it takes.
                    route = try? await session.api.route(of: first.id, through: places)
                }
            } else {
                next = nil
                route = nil
                rides = new
            }
        } catch {
            self.error = error
        }
    }
}

/// Every ride this rider is in, was in, or has asked to join.
struct MyRidesView: View {
    @Environment(Session.self) private var session
    let open: (UUID) -> Void
    @State private var rides: [RideSummary]?
    @State private var invites: [RideSummary] = []
    @State private var error: (any Error)?

    var body: some View {
        Page("My rides") {
            if let rides {
                WeekStrip(rides: rides)
                section("Invitations", invites)
                section("Live now", rides.filter { $0.status == .live })
                section("Upcoming", rides.filter { $0.status == .scheduled }
                    .sorted { $0.startsAt < $1.startsAt })
                section("Past", rides.filter(\.isOver))
                if rides.isEmpty, invites.isEmpty {
                    Nothing(.route, "No rides yet", "Tap + to plan one, or to join with a code.")
                }
            } else if error == nil {
                Waiting()
            }
        }
        .refreshable { await load() }
        .task { await load() }
        .errorAlert($error)
    }

    @ViewBuilder
    private func section(_ title: String, _ rides: [RideSummary]) -> some View {
        if !rides.isEmpty {
            SectionTitle(title)
            ForEach(rides) { ride in
                Button { open(ride.id) } label: { RideRow(ride: ride) }.buttonStyle(.press)
            }
        }
    }

    private func load() async {
        do {
            async let mine = session.api.myRides()
            async let asked = session.api.myInvites()
            (rides, invites) = try await (mine, asked)
        } catch {
            self.error = error
        }
    }
}
