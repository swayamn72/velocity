import SwiftUI

// The questions about a ride. Planning one asks them in three steps, and editing shows them
// all on one page.

/// Start, stops and destination.
struct WhereFields: View {
    @Environment(Session.self) private var session
    @Binding var draft: RideDraft
    var route: Route?

    @State private var picking: Spot?
    @State private var question: Question?

    private enum Spot: String, Identifiable {
        case start = "Where do you meet?", stop = "Where do you stop?", end = "Where to?"
        var id: Self { self }
    }

    private static let maxStops = 10

    var body: some View {
        Button { picking = .end } label: {
            HStack(spacing: 12) {
                Symbol(.search)
                Text(draft.end?.name ?? "Where to?")
                    .foregroundStyle(draft.end == nil ? Theme.dim : Theme.ink)
            }
            .field()
        }
        .buttonStyle(.press)
        .accessibilityIdentifier("destination")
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
        Button { picking = .start } label: {
            Row(.pin, draft.start.map { "From \($0.name)" } ?? "Where do you meet?", length) {
                Symbol(.pencil, size: 18).foregroundStyle(Theme.dim)
            }
            .box()
        }
        .buttonStyle(.press)
        .accessibilityIdentifier("start")
        ForEach(Array(draft.stops.enumerated()), id: \.offset) { index, stop in
            Button { question = change(index) } label: {
                Row(.coffee, stop.name, after(index)) { Symbol(.more, size: 20) }.box()
            }
            .buttonStyle(.press)
        }
        if draft.end != nil, draft.stops.count < Self.maxStops {
            Button { picking = .stop } label: {
                Row(.plus, "Add a stop", draft.stops.isEmpty ? "Such as chai or fuel" : nil).box()
            }
            .buttonStyle(.press)
        }
    }

    private var length: String? {
        route.map { "\($0.meters.asDistance), about \($0.seconds.asRideTime)" }
    }

    private func after(_ stop: Int) -> String? {
        guard let route, stop < route.legs.count else { return nil }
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
}

/// The day and the time.
struct WhenFields: View {
    @Binding var draft: RideDraft
    var route: Route?

    var body: some View {
        Text(draft.startsAt, format: .dateTime.weekday(.wide).day().month(.wide))
            .text(.strong)
            .frame(maxWidth: .infinity)
        DayStrip(day: Binding(get: { draft.startsAt }, set: { draft.moveDay(to: $0) }))
        HStack(spacing: 14) {
            RoundButton(icon: .minus, name: "Earlier", size: 52) {
                draft.moveTime(byMinutes: -15)
            }
            Text(draft.startsAt, format: .dateTime.hour().minute())
                .font(.custom("Sora-ExtraBold", size: 42, relativeTo: .largeTitle))
                .tracking(-2)
                .monospacedDigit()
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(maxWidth: .infinity)
            RoundButton(icon: .plus, name: "Later", size: 52) { draft.moveTime(byMinutes: 15) }
        }
        .buttonRepeatBehavior(.enabled)
        if let route, let end = draft.end {
            let arrival = draft.startsAt.addingTimeInterval(route.seconds)
                .formatted(date: .omitted, time: .shortened)
            Text("You'd reach \(end.area ?? end.name) around \(arrival), plus your breaks.")
                .note()
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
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
                LazyHStack(spacing: 6) {
                    ForEach(0..<364, id: \.self) { offset in
                        let date = calendar.date(byAdding: .day, value: offset, to: today) ?? today
                        Button { day = date } label: { button(date, isOn: offset == chosen) }
                            .buttonStyle(.press)
                            .accessibilityLabel(
                                date.formatted(.dateTime.weekday(.wide).day().month(.wide)))
                            .accessibilityAddTraits(offset == chosen ? .isSelected : [])
                    }
                }
            }
            .scrollIndicators(.hidden)
            .frame(height: 74)
            .onAppear { reader.scrollTo(chosen, anchor: .center) }
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }

    private func button(_ date: Date, isOn: Bool) -> some View {
        VStack(spacing: 2) {
            Text(date, format: .dateTime.weekday()).text(.small)
            Text(date, format: .dateTime.day()).text(.number)
        }
        .foregroundStyle(isOn ? AnyShapeStyle(Theme.onGradient) : AnyShapeStyle(Theme.ink))
        .frame(width: 54, height: 70)
        .background(
            isOn ? AnyShapeStyle(Theme.gradient) : AnyShapeStyle(Theme.box),
            in: .rect(cornerRadius: 18))
    }
}

/// Who may join, how many, and how the group rides.
struct WhoFields: View {
    @Binding var draft: RideDraft
    /// Riders who are already in can't be too many.
    var fewest = 2

    var body: some View {
        ChipPicker(selection: $draft.visibility, choices: Visibility.allCases) { $0.label }
        .named(draft.clubId == nil ? "Who can find it" : "Who can find it, besides your club")
        ChipPicker(selection: $draft.pace, choices: Pace.allCases) { $0.name }
            .named("Pace")
        Counter(
            name: "Up to \(draft.maxRiders) riders", value: $draft.maxRiders,
            range: max(2, fewest)...50)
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
            SectionTitle("Where")
            WhereFields(draft: $draft)
            SectionTitle("When")
            WhenFields(draft: $draft)
            SectionTitle("Who")
            WhoFields(draft: $draft, fewest: original.riderCount)
            SectionTitle("More")
            ExtraFields(draft: $draft, isNew: false)
        }
    }
}
