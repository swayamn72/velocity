import SwiftUI

// The questions about a ride, for planning one and for changing it.

/// Looks up the road while the rider chooses the places.
@Observable
final class RoadFinder {
    private(set) var route: Route?
    /// Why there is no road.
    private(set) var problem: String?

    func find(_ places: [Point], using api: APIClient) async {
        route = nil
        problem = nil
        guard !places.isEmpty else { return }
        do {
            let found = try await api.route(through: places)
            if !Task.isCancelled { route = found }
        } catch is CancellationError {
        } catch APIError.refused("no_route") {
            problem = "We found no road between these places. You can still plan the ride."
        } catch {
            // The ride can be made without the road. It is looked up again later.
            if !Task.isCancelled { problem = "Can't load the road now. You can still go on." }
        }
    }
}

/// Where it goes, on which day, at what time and with how many riders.
struct MainFields: View {
    @Binding var draft: RideDraft
    let road: RoadFinder
    /// Riders who are already in can't be too many.
    var fewest = 2

    @State private var picking: Spot?
    @State private var question: Question?
    @State private var isChoosingTime = false

    private enum Spot: String, Identifiable {
        case start = "Where do you meet?", stop = "Where do you stop?", end = "Where to?"
        var id: Self { self }
    }

    private static let maxStops = 10

    var body: some View {
        places
            .ask($question)
            .fullScreenCover(item: $picking) { spot in
                PlacePicker(title: spot.rawValue, near: near(spot)) { place in
                    switch spot {
                    case .start: draft.start = place
                    case .stop: draft.stops.append(place)
                    case .end: draft.end = place
                    }
                }
            }
        if road.route != nil { MapCredit().padding(.leading, 6) }
        if let problem = road.problem { Text(problem).note().padding(.horizontal, 6) }
        DayStrip(day: Binding(get: { draft.startsAt }, set: { draft.moveDay(to: $0) }))
        HStack(spacing: 10) {
            time
            riders
        }
        .fixedSize(horizontal: false, vertical: true)
        .sheet(isPresented: $isChoosingTime) {
            TimeCard(
                time: Binding(get: { draft.startsAt }, set: { draft.moveTime(to: $0) }))
        }
        if draft.end != nil { stops }
        if let route = road.route, let end = draft.end {
            let arrival = draft.startsAt.addingTimeInterval(route.seconds)
                .formatted(date: .omitted, time: .shortened)
            Text("You'd reach \(end.area ?? end.name) around \(arrival), plus your breaks.")
                .note()
                .padding(.horizontal, 6)
        }
    }

    // MARK: - Where

    /// The road on the map, with both ends of it on a card.
    private var places: some View {
        map.covered(top: 64, bottom: 100)
            // The page scrolls, also where the map is.
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .overlay {
                Button { picking = .end } label: { Color.clear.contentShape(.rect) }
                    .accessibilityLabel("Choose on the map")
            }
            .overlay(alignment: .bottom) {
                HStack(spacing: 10) {
                    end("From", draft.start, "Where from?", .start)
                        .accessibilityIdentifier("start")
                    Symbol(.to, size: 20)
                    end("To", draft.end, Spot.end.rawValue, .end)
                        .accessibilityIdentifier("destination")
                    if let route = road.route {
                        Text(route.meters.asDistance).text(.chip)
                            .lineLimit(1)
                            .foregroundStyle(Theme.onMain)
                            .padding(.horizontal, 13)
                            .padding(.vertical, 9)
                            .background(Theme.main, in: .capsule)
                            .layoutPriority(1)
                    }
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 9)
                .background(Theme.card, in: .rect(cornerRadius: 28))
                .lifted()
                .padding(10)
            }
            .frame(height: 318)
            .clipShape(.rect(cornerRadius: 36))
            .overlay { RoundedRectangle(cornerRadius: 36).strokeBorder(Theme.line) }
    }

    private func end(_ name: String, _ place: Place?, _ question: String, _ spot: Spot) -> some View {
        Button { picking = spot } label: {
            VStack(alignment: .leading, spacing: 1) {
                Text(name).note()
                Text(place?.name ?? question).text(.strong).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
        }
        .buttonStyle(.press)
    }

    private var map: VelocityMap {
        let line = road.route?.line ?? []
        let ends = [draft.start, draft.end].compactMap(\.self).map(\.point)
        let focus: MapFocus = switch ends.count {
        case 0: .country
        case 1: .place(ends[0], zoom: 11)
        default: .places(line.isEmpty ? draft.route : line)
        }
        return VelocityMap(focus: focus, markers: markers, line: line)
    }

    private var markers: [MapMarker] {
        var markers = draft.stops.enumerated().map { index, stop in
            MapMarker(
                id: "stop-\(index)", point: stop.point, name: "Stop: \(stop.name)"
            ) { StopDot() }
        }
        if let start = draft.start {
            markers.append(
                MapMarker(
                    id: "start-place", point: start.point, anchor: .bottom,
                    name: "Start: \(start.name)"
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

    private var stops: some View {
        VStack(spacing: 0) {
            ForEach(Array(draft.stops.enumerated()), id: \.offset) { index, stop in
                Button { question = change(index) } label: {
                    Row(.coffee, stop.name, after(index)) {
                        Symbol(.more, size: 20).foregroundStyle(Theme.dim)
                    }
                    .padding(.horizontal, 12)
                    .frame(minHeight: 58)
                }
                .buttonStyle(.press)
                Line()
            }
            if draft.stops.count < Self.maxStops {
                Button { picking = .stop } label: {
                    Row(.plus, "Add a stop") {
                        if draft.stops.isEmpty { Text("Such as chai or fuel").note() }
                    }
                    .padding(.horizontal, 12)
                    .frame(minHeight: 58)
                }
                .buttonStyle(.press)
            }
        }
        .box(padding: 4)
    }

    private func after(_ stop: Int) -> String? {
        guard let route = road.route, stop < route.legs.count else { return nil }
        return "After \(route.legs.prefix(stop + 1).reduce(0) { $0 + $1.meters }.asDistance)"
    }

    /// Where the map opens: at the old place, or else at the one before it.
    private func near(_ spot: Spot) -> Point? {
        switch spot {
        case .start: draft.start?.point
        case .stop: (draft.stops.last ?? draft.start)?.point
        case .end: (draft.end ?? draft.stops.last ?? draft.start)?.point
        }
    }

    private func change(_ index: Int) -> Question {
        var choices: [Question.Choice] = []
        if index > 0 {
            choices.append(.open("Move up", .up) { draft.stops.swapAt(index, index - 1) })
        }
        if index < draft.stops.count - 1 {
            choices.append(.open("Move down", .down) { draft.stops.swapAt(index, index + 1) })
        }
        choices.append(.open("Remove this stop", .trash) { draft.stops.remove(at: index) })
        return Question(title: draft.stops[index].name, choices: choices)
    }

    // MARK: - When, and how many

    /// The time, in the strongest box of the page.
    private var time: some View {
        Button { isChoosingTime = true } label: {
            VStack(alignment: .leading) {
                Text("Leave at").text(.small).opacity(0.75)
                Spacer(minLength: 8)
                Text(draft.startsAt, format: .dateTime.hour().minute()).text(.photo)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
            .foregroundStyle(Theme.onMain)
            .padding(18)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            .background(Theme.main, in: .rect(cornerRadius: 26))
        }
        .buttonStyle(.press)
        .accessibilityIdentifier("time")
    }

    private var riders: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Riders").note()
            HStack(spacing: 7) {
                Text("\(draft.maxRiders)").font(.hanken("SemiBold", 28, .title))
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                MoreOrLess(what: "riders", value: $draft.maxRiders, range: max(2, fewest)...50)
            }
        }
        .frame(maxHeight: .infinity)
        .box()
    }
}

/// Chooses a time on a wheel.
private struct TimeCard: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var time: Date

    var body: some View {
        BottomCard {
            Text("When do you leave?").text(.heading).accessibilityAddTraits(.isHeader)
            DatePicker("Time", selection: $time, displayedComponents: .hourAndMinute)
                .datePickerStyle(.wheel)
                .labelsHidden()
            Button("Done") { dismiss() }.buttonStyle(.go())
        }
    }
}

/// The next year, day by day.
private struct DayStrip: View {
    @Binding var day: Date

    var body: some View {
        let calendar = Calendar.current
        let today = calendar.startOfDay(for: .now)
        let chosen = calendar.dateComponents(
            [.day], from: today, to: calendar.startOfDay(for: day)).day ?? 0
        ScrollViewReader { reader in
            ScrollView(.horizontal) {
                LazyHStack(spacing: 3) {
                    ForEach(0..<364, id: \.self) { offset in
                        let date = calendar.date(byAdding: .day, value: offset, to: today) ?? today
                        Button { day = date } label: { button(date, isOn: offset == chosen) }
                            .buttonStyle(.press)
                            .accessibilityLabel(
                                date.formatted(.dateTime.weekday(.wide).day().month(.wide)))
                            .accessibilityAddTraits(offset == chosen ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 8)
            }
            .scrollIndicators(.hidden)
            .frame(height: 88)
            .background(Theme.box)
            .clipShape(.rect(cornerRadius: 26))
            .onAppear { reader.scrollTo(chosen, anchor: .center) }
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }

    private func button(_ date: Date, isOn: Bool) -> some View {
        // A new month is easy to miss otherwise.
        let isFirst = Calendar.current.component(.day, from: date) == 1
        return VStack(spacing: 2) {
            let style = Date.FormatStyle()
            Text(date, format: isFirst ? style.month(.abbreviated) : style.weekday())
                .text(.small)
                .opacity(0.75)
            Text(date, format: .dateTime.day()).text(.number)
        }
        .foregroundStyle(isOn ? Theme.onMain : Theme.ink)
        .frame(width: 54, height: 72)
        .background(isOn ? AnyShapeStyle(Theme.main) : AnyShapeStyle(.clear), in: .rect(cornerRadius: 20))
    }
}

/// Who may join, and how the group rides.
struct WhoFields: View {
    @Binding var draft: RideDraft

    var body: some View {
        ChipPicker(selection: $draft.visibility, choices: Visibility.allCases) { $0.label }
            .named(draft.clubId == nil ? "Who can find it" : "Who can find it, besides your club")
        ChipPicker(selection: $draft.pace, choices: Pace.allCases) { $0.name }.named("Pace")
    }
}

/// What most rides don't need.
struct ExtraFields: View {
    @Binding var draft: RideDraft
    let isNew: Bool
    @State private var isAsking = false

    var body: some View {
        TextField(draft.suggestedTitle, text: $draft.title)
            .field()
            .named("Name of the ride")
        ChipPicker(selection: $draft.experience, choices: Experience.allCases) { $0.label }
        .named("Good for")
        ChipPicker(
            selection: $draft.minEngineCc,
            // Another version of the app may have saved another size.
            choices: Set(EngineSize.choices + [draft.minEngineCc]).sorted()
        ) { EngineSize.label($0) }
        .named("Bikes")
        if isNew { BikePicker(selection: $draft.bikeId).named("Your bike") }
        Button { isAsking = true } label: {
            Row(opening: .comment, "What you ask riders", draft.joinForm.label).box()
        }
        .buttonStyle(.press)
        .sheet(isPresented: $isAsking) { JoinFormEditor(form: $draft.joinForm) }
    }
}

/// Lets the rider say which of their bikes they'll ride.
struct BikePicker: View {
    @Environment(Session.self) private var session
    @Binding var selection: UUID?
    var emptyLabel = "Not decided"

    var body: some View {
        let bikes = session.profile?.bikes ?? []
        ChipPicker(
            selection: $selection, choices: [UUID?.none] + bikes.map(\.id).map(Optional.some)
        ) { id in
            bikes.first { $0.id == id }.map { "\($0.make) \($0.model)" } ?? emptyLabel
        }
    }
}

/// Changes a ride that hasn't started.
struct EditRideView: View {
    @Environment(Session.self) private var session
    private let original: RideSummary
    private let oldDraft: RideDraft
    private let onSaved: (Ride) -> Void
    @State private var draft: RideDraft
    @State private var road = RoadFinder()

    init(ride: RideSummary, details: Ride.Details, onSaved: @escaping (Ride) -> Void) {
        original = ride
        oldDraft = RideDraft(ride: ride, details: details)
        self.onSaved = onSaved
        _draft = State(initialValue: oldDraft)
    }

    var body: some View {
        FormSheet(title: "Edit ride", canSave: draft.isComplete && !draft.title.isBlank) {
            onSaved(try await session.api.edit(original.id, draft.changes(from: oldDraft)))
        } fields: {
            MainFields(draft: $draft, road: road, fewest: original.riderCount)
            WhoFields(draft: $draft)
            ExtraFields(draft: $draft, isNew: false)
        }
        .task(id: draft.route) { await road.find(draft.route, using: session.api) }
    }
}
