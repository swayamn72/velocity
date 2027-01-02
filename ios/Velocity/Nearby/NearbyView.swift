import SwiftUI

/// Fuel, food, repair shops and hospitals around the rider.
struct NearbyView: View {
    @Environment(Session.self) private var session
    var leave = Leave.back
    @State private var kind = NearbyKind.fuel
    @State private var here: Point?
    @State private var places: [NearbyPlace]?
    @State private var selected: String?
    @State private var problem: String?
    @State private var finder = LocationFinder()

    var body: some View {
        MapPage(map: map, freeMap: 210) {
            PageHeader(title: "Nearby", leave: leave)
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(NearbyKind.allCases) { choice in
                        Button { kind = choice } label: {
                            Symbol(choice.icon, size: 18)
                            Text(choice.name)
                        }
                        .buttonStyle(.chip(isOn: kind == choice))
                        .accessibilityAddTraits(kind == choice ? .isSelected : [])
                    }
                }
            }
            .scrollIndicators(.hidden)
            if let places {
                if places.isEmpty {
                    Text("Nothing found within 30 km.").foregroundStyle(Theme.dim)
                }
                ForEach(places) { row($0) }
                Text("Call first, because a place may be closed.").note()
                MapCredit()
            } else if let problem {
                Text(problem).foregroundStyle(Theme.dim)
            } else {
                Waiting()
            }
        }
        .task(id: kind) { await search() }
    }

    private var map: VelocityMap {
        let found = places ?? []
        let chosen = found.first { $0.id == selected }
        let focus: MapFocus = if let chosen {
            .place(chosen.place.point, zoom: 14)
        } else if !found.isEmpty {
            // The closest ones. All of them can be spread over 30 km.
            .places(found.prefix(5).map(\.place.point) + [here].compactMap(\.self))
        } else if let here {
            .place(here, zoom: 12)
        } else {
            .country
        }
        var markers = found.map { place in
            MapMarker(
                id: "place-\(place.id)", point: place.place.point, name: place.name,
                order: place.id == selected ? 2 : 1, action: { selected = place.id }
            ) {
                Symbol(kind.icon, size: place.id == selected ? 24 : 18)
                    .foregroundStyle(Theme.onMain)
                    .padding(10)
                    .background(Theme.main, in: .circle)
                    .overlay { Circle().strokeBorder(Theme.card, lineWidth: 2) }
            }
        }
        if let here {
            markers.append(
                MapMarker(id: "me", point: here, name: "You", order: 3) {
                    RiderPicture(
                        rider: session.profile?.id ?? UUID(), photo: session.profile?.photoId,
                        size: 40
                    )
                    .overlay { Circle().strokeBorder(.white, lineWidth: 3) }
                })
        }
        return VelocityMap(focus: focus, markers: markers)
    }

    private func row(_ found: NearbyPlace) -> some View {
        Row(found.name, facts(found)) {
            Symbol(kind.icon)
        } end: {
            if let call = found.callLink {
                Link(destination: call) { RoundIcon(icon: .phone) }
                    .accessibilityLabel("Call \(found.name)")
            }
            if let way = GoogleMaps.way(through: [found.place.point]) {
                Link(destination: way) { RoundIcon(icon: .navigation) }
                    .accessibilityLabel("Way to \(found.name)")
            }
        }
        .box(padding: 10)
        // Not a button, because it has buttons inside.
        .onTapGesture { selected = found.id }
    }

    private func facts(_ place: NearbyPlace) -> String {
        [place.distanceM.asDistance, place.address].compactMap(\.self).joined(separator: ", ")
    }

    private func search() async {
        places = nil
        problem = nil
        selected = nil
        if here == nil { here = await finder.current() }
        guard let here else {
            if !Task.isCancelled { problem = "Allow location in Settings to see what is near you." }
            return
        }
        do {
            let found = try await session.api.nearby(kind, to: here)
            if !Task.isCancelled { places = found }
        } catch {
            if !Task.isCancelled { problem = (error as? APIError)?.message }
        }
    }
}
