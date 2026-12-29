import MapKit
import SwiftUI

/// One ride. What it shows depends on whether this rider is the host, is in the ride,
/// or is still outside.
struct RideView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let source: Source

    @State private var ride: Ride?
    @State private var bikeId: UUID?
    @State private var isEditing = false
    @State private var isSharingRecap = false
    @State private var isShowingQR = false
    @State private var isAnswering = false
    @State private var live: LiveRide?
    @State private var confirming: Confirmation?
    @State private var error: (any Error)?

    /// How the rider got here.
    enum Source: Hashable {
        case ride(UUID)
        case invite(InviteCode)
    }

    private enum Confirmation: String {
        case start = "Start ride", end = "End ride", cancel = "Cancel ride", leave = "Leave ride"

        var explanation: String {
            switch self {
            case .start: "Riders will be able to share their location with the group."
            case .end: "Location sharing stops for everyone."
            case .cancel: "This can't be undone."
            case .leave: "To come back, you'll have to ask the host again."
            }
        }
    }

    var body: some View {
        GlassList {
            if let ride {
                RideHeader(ride: ride.summary)
                if ride.summary.status == .live, ride.details != nil { liveMap(ride.summary) }
                if ride.summary.status == .scheduled, isHost(ride.summary) {
                    Button("Start ride") { confirming = .start }
                        .buttonStyle(.pill(.gradient, height: 60))
                        .cardRow()
                }
                if let details = ride.details {
                    if ride.summary.status == .ended {
                        RideResults(
                            ride: ride.summary, myDistance: myDistance(details),
                            onRecap: { isSharingRecap = true })
                    }
                    RidePlaces(details: details)
                    if isHost(ride.summary) { hostTools(ride.summary, details) }
                    MemberList(ride: ride.summary, members: details.members) { self.ride = $0 }
                    if ride.summary.status != .cancelled {
                        Section {
                            NavigationLink("Split costs") {
                                CostsView(ride: ride.summary, members: details.members)
                            }
                        }
                    }
                }
                actions(ride.summary)
            }
        }
        .overlay {
            if ride == nil {
                if error == nil {
                    ProgressView()
                } else {
                    ContentUnavailableView("Can't show this ride", systemImage: "map")
                }
            }
        }
        .navigationTitle("Ride")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let ride, ride.summary.status == .scheduled, isHost(ride.summary) {
                Button("Edit") { isEditing = true }
            }
        }
        .sheet(isPresented: $isEditing) {
            if let ride, let details = ride.details {
                RideFormView(editing: ride.summary, details: details) { self.ride = $0 }
            }
        }
        .sheet(isPresented: $isSharingRecap) {
            if let ride, let details = ride.details {
                RecapView(ride: ride.summary, myDistance: myDistance(details))
            }
        }
        .sheet(isPresented: $isShowingQR) {
            if let ride, let code = ride.details?.inviteCode.flatMap(InviteCode.init) {
                InviteQR(title: ride.summary.title, code: code)
            }
        }
        .sheet(isPresented: $isAnswering) {
            if let ride = ride?.summary, let form = ride.joinForm {
                JoinRequestForm(form: form, hostName: ride.hostName ?? "the host") {
                    try await askToJoin(ride.id, $0)
                }
            }
        }
        .fullScreenCover(item: $live, onDismiss: { Task { await load() } }) {
            LiveMapView(live: $0)
        }
        .confirmationDialog(
            confirming.map { "\($0.rawValue)?" } ?? "",
            isPresented: Binding(get: { confirming != nil }, set: { if !$0 { confirming = nil } }),
            titleVisibility: .visible, presenting: confirming
        ) { action in
            Button(action.rawValue, role: action == .start ? nil : .destructive) {
                Task { await perform(action) }
            }
        } message: { Text($0.explanation) }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func liveMap(_ ride: RideSummary) -> some View {
        Section {
            Button("Open live map", systemImage: "location.fill") {
                live = session.goLive(ride.id)
            }
            .buttonStyle(.pill(.gradient, height: 60))
            .cardRow()
        } footer: {
            Text("Shares your location with this group, also when the screen is off. "
                + "It stops when the ride ends or when you choose Stop sharing.")
        }
    }

    @ViewBuilder
    private func hostTools(_ ride: RideSummary, _ details: Ride.Details) -> some View {
        if !ride.isOver {
            Section {
                NavigationLink("Invite riders") {
                    InviteRidersView(rideId: ride.id, members: Set(details.members.map(\.userId)))
                }
                NavigationLink {
                    RequestsView(rideId: ride.id)
                } label: {
                    LabeledContent("Requests to join", value: "\(details.requestCount ?? 0)")
                }
                if let code = details.inviteCode {
                    LabeledContent("Invite code", value: code)
                    Button("Show QR code") { isShowingQR = true }
                    ShareLink("Share invite", item: inviteText(ride, code))
                }
            } header: {
                Text("Host")
            } footer: {
                Text("People with the code can ask to join. You still approve them.")
            }
        }
    }

    @ViewBuilder
    private func actions(_ ride: RideSummary) -> some View {
        if isHost(ride) {
            Section {
                if ride.status == .scheduled {
                    Button("Cancel ride", role: .destructive) { confirming = .cancel }
                } else if ride.status == .live {
                    Button("End ride", role: .destructive) { confirming = .end }
                }
            }
        } else if !ride.isOver {
            switch ride.myStatus {
            case .approved:
                Section { Button("Leave ride", role: .destructive) { confirming = .leave } }
            case .requested:
                Section {
                    Text("Waiting for the host to answer")
                    AsyncButton(role: .destructive) { try await leave() } label: {
                        Text("Take back request")
                    }
                }
            case .declined, .removed:
                Section { Text("The host said no to your request for this ride.") }
            case .left, nil:
                Section {
                    if ride.invited == true {
                        Text("\(ride.hostName ?? "The host") invites you to this ride.")
                    }
                    if ride.riderCount >= ride.maxRiders {
                        Text("This ride is full.")
                    } else {
                        BikePicker(selection: $bikeId)
                        AsyncButton {
                            if ride.joinForm == nil {
                                try await askToJoin(ride.id)
                            } else {
                                isAnswering = true
                            }
                        } label: {
                            Text(ride.invited == true ? "Join ride" : "Ask to join")
                        }
                        .buttonStyle(.pill(.gradient))
                        .cardRow()
                    }
                    if ride.invited == true {
                        AsyncButton {
                            try await session.api.declineInvite(to: ride.id)
                            dismiss()
                        } label: {
                            Text("I can't come")
                        }
                        .buttonStyle(.pill(.glass))
                        .cardRow()
                    }
                } footer: {
                    Text(ride.invited == true
                        ? "After joining, you'll see the exact places and the riders."
                        : "If the host approves, you'll see the exact places and the riders.")
                }
            }
        }
    }

    private func askToJoin(_ id: UUID, _ answers: JoinAnswers? = nil) async throws {
        ride = try await session.api.askToJoin(id, code: code, bikeId: bikeId, answers: answers)
        // So the rider hears it when the host answers.
        Task { await Notifications.ask() }
    }

    private func myDistance(_ details: Ride.Details) -> Int? {
        details.members.first { $0.userId == session.profile?.id }?.distanceM
    }

    private var code: InviteCode? {
        if case .invite(let code) = source { code } else { nil }
    }

    private func isHost(_ ride: RideSummary) -> Bool {
        ride.hostId == session.profile?.id
    }

    private func inviteText(_ ride: RideSummary, _ code: String) -> String {
        let time = ride.startsAt.formatted(.dateTime.weekday().day().month().hour().minute())
        return "Join my ride \"\(ride.title)\" on \(time). "
            + "Open Velocity, choose Join, then Type a code, and enter \(code)."
    }

    private func load() async {
        do {
            ride = try await fetch()
        } catch {
            self.error = error
        }
    }

    private func fetch() async throws -> Ride {
        switch source {
        case .ride(let id):
            return try await session.api.ride(id)
        case .invite(let code):
            let summary = try await session.api.invite(code)
            let isInside = summary.myStatus == .approved
            return isInside
                ? try await session.api.ride(summary.id) : Ride(summary: summary, details: nil)
        }
    }

    private func perform(_ action: Confirmation) async {
        guard let id = ride?.summary.id else { return }
        do {
            switch action {
            case .start: ride = try await session.api.change(id, .start)
            case .end:
                ride = try await session.api.change(id, .end)
                if session.live?.rideId == id { session.live?.stop() }
            case .cancel: ride = try await session.api.change(id, .cancel)
            case .leave: try await leave()
            }
        } catch {
            self.error = error
        }
    }

    /// Goes back afterwards, because a private ride can't be seen from outside.
    private func leave() async throws {
        guard let id = ride?.summary.id else { return }
        try await session.api.leave(id)
        dismiss()
    }
}

private struct RideHeader: View {
    let ride: RideSummary

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                if let label = ride.statusLabel {
                    Text(label).font(.subheadline.bold()).foregroundStyle(Color.accentColor)
                }
                Text(ride.title).font(.largeTitle.bold())
                Text(ride.startsAt, format: .dateTime.weekday().day().month().hour().minute())
                    .font(.headline)
                if let areas = ride.areas { Text(areas) }
                Text(host).foregroundStyle(.secondary)
            }
            // The list rounds the corners of a row, which would cut off the first letter.
            .padding(.horizontal, 6)
            .cardRow()
            VStack(alignment: .leading, spacing: 12) {
                Stats(items: [
                    ("Riders", ride.isOver ? "\(ride.riderCount)" : "\(ride.riderCount) of \(ride.maxRiders)"),
                    ("Pace", (ride.pace ?? .relaxed).name),
                    ("Bikes", (ride.minEngineCc ?? 0) == 0 ? "Any" : "\(ride.minEngineCc ?? 0)+ cc"),
                ])
                if let experience = ride.experience, experience != .anyone {
                    Text("Good for: \(experience.label)")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .glassCard()
            .cardRow()
        }
    }

    private var host: String {
        let name = "Hosted by \(ride.hostName ?? "a deleted rider")"
        return ride.clubName.map { "\(name) · \($0)" } ?? name
    }
}

/// The exact places and the road between them. Tapping a place opens directions.
private struct RidePlaces: View {
    let details: Ride.Details
    @State private var route: Route?

    var body: some View {
        Section {
            Map(interactionModes: []) {
                if let route {
                    MapPolyline(coordinates: route.line).stroke(Color.accentColor, lineWidth: 5)
                }
                Marker("Start", systemImage: "flag", coordinate: details.start.point.coordinate)
                StopMarkers(stops: details.stops ?? [])
                Marker(
                    "Destination", systemImage: "flag.checkered",
                    coordinate: details.end.point.coordinate)
            }
            // A map in a list can miss a line that is added later, so it is made again.
            .id(route == nil)
            .frame(height: 220)
            .listRowInsets(EdgeInsets())
            if let route {
                LabeledContent(
                    "By road", value: "\(route.meters.asDistance), \(route.seconds.asRideTime)")
            }
            row("Start", "mappin", details.start)
            ForEach(Array((details.stops ?? []).enumerated()), id: \.offset) { index, stop in
                row("Stop \(index + 1)", "cup.and.saucer.fill", stop)
            }
            row("Destination", "flag.checkered", details.end)
        } footer: {
            Text("Tap a place for directions.")
        }
        .task(id: details.route) { route = await RouteFinder.route(through: details.route) }
    }

    private func row(_ label: String, _ symbol: String, _ place: Place) -> some View {
        Button {
            place.openDirections()
        } label: {
            HStack(spacing: 14) {
                IconTile(symbol)
                VStack(alignment: .leading) {
                    Text(place.name).font(.headline)
                    Text(label).font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
        }
        .foregroundStyle(.primary)
    }
}

struct StopMarkers: MapContent {
    let stops: [Place]

    var body: some MapContent {
        ForEach(Array(stops.enumerated()), id: \.offset) { index, stop in
            Marker(stop.name, monogram: Text("\(index + 1)"), coordinate: stop.point.coordinate)
                .tint(.orange)
        }
    }
}
