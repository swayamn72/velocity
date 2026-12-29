import SwiftUI

/// Create a ride, or edit one that hasn't started.
struct RideFormView: View {
    @Environment(Session.self) private var session
    private let original: RideSummary?
    private let oldDraft: RideDraft
    private let onSaved: (Ride) -> Void

    @State private var draft: RideDraft
    @State private var picking: End?

    private enum End: String, Identifiable {
        case start = "Start", stop = "Stop", end = "Destination"
        var id: Self { self }
    }

    private static let maxStops = 10

    /// With a club, its members can see the ride.
    init(club: Club? = nil, onSaved: @escaping (Ride) -> Void) {
        var draft = RideDraft()
        draft.clubId = club?.id
        self.init(original: nil, draft: draft, onSaved: onSaved)
    }

    init(editing ride: RideSummary, details: Ride.Details, onSaved: @escaping (Ride) -> Void) {
        self.init(
            original: ride, draft: RideDraft(ride: ride, details: details), onSaved: onSaved)
    }

    private init(original: RideSummary?, draft: RideDraft, onSaved: @escaping (Ride) -> Void) {
        self.original = original
        self.oldDraft = draft
        self.onSaved = onSaved
        _draft = State(initialValue: draft)
    }

    var body: some View {
        FormSheet(title: original == nil ? "New ride" : "Edit ride", canSave: draft.isComplete) {
            if let original {
                onSaved(try await session.api.edit(original.id, draft.changes(from: oldDraft)))
            } else {
                onSaved(try await session.api.create(draft))
            }
        } fields: {
            Section {
                TextField("Title, such as Sunday coffee run", text: $draft.title)
            }
            Section {
                placeRow(.start, draft.start)
                ForEach(Array(draft.stops.enumerated()), id: \.offset) { index, stop in
                    LabeledContent("Stop \(index + 1)", value: stop.name)
                }
                .onDelete { draft.stops.remove(atOffsets: $0) }
                .onMove { draft.stops.move(fromOffsets: $0, toOffset: $1) }
                placeRow(.end, draft.end)
                if draft.stops.count < Self.maxStops {
                    Button("Add a stop") { picking = .stop }
                }
            } footer: {
                Text(privacyNote)
            }
            Section {
                DatePicker("Starts", selection: $draft.startsAt, in: dates)
                Stepper(
                    "Up to \(draft.maxRiders) riders", value: $draft.maxRiders,
                    in: max(2, original?.riderCount ?? 2)...50)
                if original == nil {
                    BikePicker(selection: $draft.bikeId)
                }
            }
            Section {
                Picker("Pace", selection: $draft.pace) {
                    ForEach(Pace.allCases) { Text($0.label).tag($0) }
                }
                Picker("Good for", selection: $draft.experience) {
                    ForEach(Experience.allCases) { Text($0.label).tag($0) }
                }
                Picker("Bikes", selection: $draft.minEngineCc) {
                    // Another version of the app may have saved another size.
                    ForEach(
                        Set(EngineSize.choices + [oldDraft.minEngineCc]).sorted(), id: \.self
                    ) { Text(EngineSize.label($0)).tag($0) }
                }
            } footer: {
                Text("Helps riders find a ride that suits them. You still decide who joins.")
            }
            Section {
                Picker("Who can find it", selection: $draft.visibility) {
                    Text("Only people I invite").tag(Visibility.inviteOnly)
                    Text("Everyone nearby").tag(Visibility.everyone)
                }
                NavigationLink {
                    JoinFormEditor(form: $draft.joinForm)
                } label: {
                    LabeledContent("Join form", value: draft.joinForm.label)
                }
            } footer: {
                Text(
                    draft.clubId == nil
                        ? "You approve everyone who asks to join."
                        : "Members of the club can always see it. You approve everyone who asks.")
            }
        }
        .sheet(item: $picking) { end in
            PlacePicker(
                title: end.rawValue,
                near: nearby(end)
            ) { place in
                switch end {
                case .start: draft.start = place
                case .stop: draft.stops.append(place)
                case .end: draft.end = place
                }
            }
        }
    }

    private func placeRow(_ end: End, _ place: Place?) -> some View {
        Button { picking = end } label: {
            LabeledContent(end.rawValue, value: place?.name ?? "Choose")
        }
        .foregroundStyle(.primary)
    }

    /// Where the map opens: at the old place, or else at the one before it.
    private func nearby(_ end: End) -> Place? {
        switch end {
        case .start: draft.start
        case .stop: draft.stops.last ?? draft.start
        case .end: draft.end ?? draft.stops.last ?? draft.start
        }
    }

    private var privacyNote: String {
        let areas = [draft.start?.area, draft.end?.area].compactMap(\.self)
        return areas.isEmpty
            ? "Only riders you approve see the exact places."
            : "Only riders you approve see the exact places. Others see: "
                + areas.joined(separator: " to ") + "."
    }

    /// The old time stays possible, even if it has just passed.
    private var dates: ClosedRange<Date> {
        let now = Date.now
        return min(now, oldDraft.startsAt)...now.addingTimeInterval(364 * 24 * 60 * 60)
    }
}

/// Lets the rider say which of their bikes they'll ride.
struct BikePicker: View {
    @Environment(Session.self) private var session
    @Binding var selection: UUID?
    var emptyLabel = "Not decided"

    var body: some View {
        let bikes = session.profile?.bikes ?? []
        if !bikes.isEmpty {
            Picker("Your bike", selection: $selection) {
                Text(emptyLabel).tag(UUID?.none)
                ForEach(bikes) { bike in
                    Text("\(bike.make) \(bike.model)").tag(Optional(bike.id))
                }
            }
        }
    }
}
