import SwiftUI

/// The Ride tab: the next ride and its road.
struct HomeView: View {
    @Environment(Session.self) private var session
    @Environment(Tabs.self) private var tabs
    @Environment(\.scenePhase) private var phase
    @State private var rides: [RideSummary]?
    @State private var invites: [RideSummary] = []
    /// The next ride with its places and riders.
    @State private var next: Ride?
    @State private var route: Route?
    @State private var live: LiveRide?
    @State private var path: [Goal] = []
    @State private var error: (any Error)?

    private enum Goal: Hashable {
        case ride(RideView.Source)
        case all
    }

    var body: some View {
        NavigationStack(path: $path) {
            MapPage(map: map) {
                top
            } content: {
                if let invite = invites.first { invitation(invite) }
                if let next {
                    ride(next)
                } else if rides == nil {
                    if error == nil { Waiting() } else { retry }
                } else {
                    noRide
                }
            } footer: {
                TabBar()
            }
            .navigationDestination(for: Goal.self) { goal in
                switch goal {
                case .ride(let source): RideView(source: source)
                case .all: MyRidesView { path.append(.ride(.ride($0))) }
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

    // MARK: - Map

    private var map: VelocityMap {
        let line = route?.line ?? []
        let places = next?.details?.route ?? [next?.summary.roughEnd].compactMap(\.self)
        return VelocityMap(
            focus: places.isEmpty ? .country : .places(line.isEmpty ? places : line),
            markers: next.map(RideView.markers) ?? [], line: line)
    }

    private var top: some View {
        HStack {
            Text(greeting).text(.strong)
                .padding(.horizontal, 18)
                .frame(minHeight: 48)
                .background(Theme.glass, in: .capsule)
                .overlay { Capsule().strokeBorder(Theme.line) }
                .accessibilityAddTraits(.isHeader)
            Spacer()
            RoundButton(icon: .calendar, name: "All my rides", size: 48) { path.append(.all) }
        }
        .padding(.top, 4)
    }

    private var greeting: String {
        let name = session.profile?.name?.split(separator: " ").first
        return name.map { "Hi, \($0)" } ?? "Hi"
    }

    // MARK: - Card

    @ViewBuilder
    private func ride(_ ride: Ride) -> some View {
        let isLive = ride.summary.status == .live
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(isLive ? "Live now" : ride.summary.startsAt.asRideDate()).note()
                Text(ride.summary.title).text(.big)
                    .foregroundStyle(Theme.titleGradient)
                    .lineLimit(2)
                    .minimumScaleFactor(0.6)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            if let members = ride.details?.members { HelmetStack(members: members, most: 3) }
        }
        if let count = ride.details?.requestCount, count > 0 {
            NavigationLink { RequestsView(rideId: ride.summary.id) } label: {
                Row(opening: .addRider, count == 1 ? "1 rider wants to join" : "\(count) riders want to join")
                    .box()
            }
            .buttonStyle(.press)
        }
        if let running = session.live, running.rideId == ride.summary.id, !running.isOver {
            Button("Back to the live map") { live = running }.buttonStyle(.go())
        } else {
            Button("Open ride") { path.append(.ride(.ride(ride.summary.id))) }.buttonStyle(.go())
        }
    }

    private func invitation(_ ride: RideSummary) -> some View {
        Button { path.append(.ride(.ride(ride.id))) } label: {
            Row(
                "\(ride.hostName ?? "A rider") invites you",
                "\(ride.title), \(ride.startsAt.asRideDate())"
            ) {
                Helmet(rider: ride.hostId, size: 42)
            } end: {
                Forward()
            }
            .box()
        }
        .buttonStyle(.press)
    }

    private var noRide: some View {
        VStack(alignment: .leading, spacing: 13) {
            Text("Where to next?").text(.big).foregroundStyle(Theme.titleGradient)
            Text("Plan a ride with your friends, or find one near you.").foregroundStyle(Theme.dim)
            Button("Plan a ride") { tabs.isPlanning = true }.buttonStyle(.go())
            Button("Find rides near me") { tabs.selected = .explore }.buttonStyle(.go(.quiet))
        }
    }

    private var retry: some View {
        Nothing(icon: .offline, title: "Can't load your rides", text: "Check your internet connection.") {
            Button("Try again") { Task { await load() } }.buttonStyle(.go())
        }
    }

    // MARK: - Loading

    /// A live ride, or else the first one that this rider is really in.
    static func next(of rides: [RideSummary]) -> RideSummary? {
        let mine = rides.filter { $0.myStatus == .approved }
        return mine.first { $0.status == .live }
            ?? mine.filter { $0.status == .scheduled }.min { $0.startsAt < $1.startsAt }
    }

    private func load() async {
        do {
            let new = try await session.api.myRides()
            await RideReminders.schedule(new)
            invites = try await session.api.myInvites()
            if let first = Self.next(of: new) {
                let ride = try await session.api.ride(first.id)
                if ride.details?.route != next?.details?.route { route = nil }
                next = ride
                rides = new
                if let places = ride.details?.route {
                    // Without it the map still shows the places.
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
