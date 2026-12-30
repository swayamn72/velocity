import SwiftUI

/// Planning a ride in three steps: where, when and who. The map shows the road all the time.
struct PlanView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    /// With a club, its members can see the ride.
    var club: Club?
    let onCreated: (Ride) -> Void
    let onCode: (InviteCode) -> Void

    @State private var step = 1
    @State private var draft = RideDraft()
    @State private var route: Route?
    @State private var problem: String?
    @State private var isTypingCode = false
    @State private var isShowingMore = false
    @State private var finder = LocationFinder()

    var body: some View {
        MapPage(map: map, freeMap: 150) {
            PageHeader(title: title, leave: step == 1 ? .close : .step { step -= 1 })
            StepBar(step: step)
            switch step {
            case 1:
                WhereFields(draft: $draft, route: route)
                if let problem { Text(problem).note() }
                if route != nil { MapCredit() }
            case 2:
                WhenFields(draft: $draft, route: route)
            default:
                WhoFields(draft: $draft)
                Button { isShowingMore = true } label: {
                    Row(opening: .filter, "More choices", "Name, experience, bikes, questions").box()
                }
                .buttonStyle(.press)
                Text("You approve everyone who isn't invited by you. Only riders who are in see "
                    + "the exact places.").note()
            }
        } footer: {
            VStack(spacing: 10) { buttons }
        }
        .animation(.snappy, value: step)
        .task { await findStart() }
        .task(id: draft.route) { await loadRoute() }
        .sheet(isPresented: $isTypingCode) {
            JoinWithCode { code in
                dismiss()
                onCode(code)
            }
        }
        .sheet(isPresented: $isShowingMore) { MoreChoices(draft: $draft) }
    }

    private var title: String {
        switch step {
        case 1: club.map { "Ride with \($0.name)" } ?? "Plan a ride"
        case 2: "When?"
        default: "Who can join?"
        }
    }

    @ViewBuilder
    private var buttons: some View {
        switch step {
        case 1:
            Button("Next: when") { step = 2 }.buttonStyle(.go()).disabled(!draft.isComplete)
            if club == nil, draft.end == nil {
                Button("I have a code") { isTypingCode = true }.buttonStyle(.go(.quiet))
            }
        case 2:
            Button("Next: who") { step = 3 }.buttonStyle(.go())
        default:
            AsyncButton {
                var draft = draft
                draft.clubId = club?.id
                let ride = try await session.api.create(draft)
                dismiss()
                onCreated(ride)
                // So the host hears it when someone asks to join.
                Task { await Notifications.ask() }
            } label: {
                Text("Create ride")
            }
            .buttonStyle(.go())
        }
    }

    // MARK: - Map

    private var map: VelocityMap {
        let line = route?.line ?? []
        let places = [draft.start, draft.end].compactMap(\.self).map(\.point)
        let focus: MapFocus = switch places.count {
        case 0: .country
        case 1: .place(places[0], zoom: 11)
        default: .places(line.isEmpty ? draft.route : line)
        }
        return VelocityMap(focus: focus, markers: markers, line: line)
    }

    private var markers: [MapMarker] {
        var markers = draft.stops.enumerated().map { index, stop in
            MapMarker(
                id: "stop-\(index)", point: stop.point, anchor: .bottom, name: "Stop: \(stop.name)"
            ) { Bubble(icon: .coffee, text: stop.name) }
        }
        if let start = draft.start {
            markers.append(
                MapMarker(
                    id: "start", point: start.point, anchor: .bottom, name: "Start: \(start.name)"
                ) { Bubble(icon: .pin, text: start.name) })
        }
        if let end = draft.end {
            markers.append(
                MapMarker(
                    id: "end", point: end.point, anchor: .bottom, name: "Destination: \(end.name)",
                    order: 1
                ) { Bubble(icon: .flag, text: end.name) })
        }
        return markers
    }

    /// Most rides start near home, so that is the first suggestion.
    private func findStart() async {
        guard draft.start == nil, let here = await finder.current() else { return }
        let place = await session.api.place(at: here)
        if draft.start == nil { draft.start = place }
    }

    private func loadRoute() async {
        route = nil
        problem = nil
        let places = draft.route
        guard !places.isEmpty else { return }
        do {
            let found = try await session.api.route(through: places)
            if places == draft.route { route = found }
        } catch is CancellationError {
        } catch APIError.refused("no_route") {
            problem = "We found no road between these places. You can still plan the ride."
        } catch {
            // The ride can be made without the road. It is looked up again later.
            if !Task.isCancelled { problem = "Can't load the road now. You can still go on." }
        }
    }
}

private struct MoreChoices: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var draft: RideDraft

    var body: some View {
        Page("More choices", leave: .close) {
            ExtraFields(draft: $draft, isNew: true)
        } footer: {
            Button("Done") { dismiss() }.buttonStyle(.go()).disabled(draft.title.count > 80)
        }
    }
}
