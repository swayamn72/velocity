import SwiftUI

/// Upcoming rides near the rider, or near a place they choose, on the map.
struct ExploreView: View {
    @Environment(Session.self) private var session
    @State private var path: [RideView.Source] = []
    @State private var area = Area()
    @State private var searched: Area?
    @State private var here: Point?
    @State private var rides: [FoundRide]?
    @State private var next: SearchPage.Position?
    @State private var isLoadingMore = false
    /// The ride on the card. Its place on the map stands out.
    @State private var selected: UUID?
    @State private var page: MapPageKind?
    @State private var isChoosing = false
    @State private var error: (any Error)?
    @State private var finder = LocationFinder()

    /// Changing this starts a new search.
    struct Area: Equatable {
        /// Empty means where the rider is.
        var place: Place?
        var radiusKm = 50
        var match = RideMatch.load()
    }

    /// These have a map, so they cover the whole screen.
    private enum MapPageKind: String, Identifiable {
        case place, nearby
        var id: Self { self }
    }

    var body: some View {
        NavigationStack(path: $path) {
            MapPage(map: map, freeMap: 220) {
                top
            } content: {
                card
            } footer: {
                TabBar()
            }
            .mapButtons {
                RoundButton(icon: .fuel, name: "Fuel, food and repair nearby", size: 52) {
                    page = .nearby
                }
            }
            .navigationDestination(for: RideView.Source.self) { RideView(source: $0) }
        }
        .fullScreenCover(item: $page) { page in
            switch page {
            case .place:
                PlacePicker(title: "Rides near", near: area.place?.point ?? here) { area.place = $0 }
            case .nearby: NearbyView(leave: .close)
            }
        }
        .sheet(isPresented: $isChoosing) { ExploreChoices(area: $area) }
        .onChange(of: area.match) { area.match.save() }
        .task(id: area) { await search() }
        .errorAlert($error)
    }

    private var top: some View {
        HStack(spacing: 6) {
            Button { page = .place } label: {
                HStack(spacing: 12) {
                    Symbol(.search)
                    Text(area.place?.name ?? "Rides near you").text(.strong).lineLimit(1)
                }
                .frame(maxWidth: .infinity, minHeight: 58, alignment: .leading)
                .contentShape(.rect)
            }
            .buttonStyle(.press)
            .accessibilityHint("Choose another place")
            if area.place != nil {
                Button { area.place = nil } label: {
                    Symbol(.locate, size: 22).frame(width: 44, height: 44)
                }
                .buttonStyle(.press)
                .accessibilityLabel("Rides near me")
            }
            Button { isChoosing = true } label: {
                Symbol(.filter, size: 22).frame(width: 44, height: 44)
            }
            .buttonStyle(.press)
            .accessibilityLabel("Filter")
        }
        .padding(.leading, 18)
        .padding(.trailing, 8)
        .background(Theme.glass, in: .rect(cornerRadius: 28))
        .overlay { RoundedRectangle(cornerRadius: 28).strokeBorder(Theme.line) }
        .shadow(color: .black.opacity(0.2), radius: 12, y: 6)
        .padding(.top, 4)
    }

    // MARK: - Map

    private var map: VelocityMap {
        let places = (rides ?? []).compactMap(\.summary.roughEnd)
        let middle = area.place?.point ?? here
        let focus: MapFocus = if !places.isEmpty {
            .places(places + [middle].compactMap(\.self))
        } else if let middle {
            .place(middle, zoom: 9)
        } else {
            .country
        }
        return VelocityMap(focus: focus, markers: markers)
    }

    private var markers: [MapMarker] {
        (rides ?? []).compactMap { ride in
            guard let point = ride.summary.roughEnd else { return nil }
            let isOn = ride.id == selected
            let name = ride.summary.endArea ?? ride.summary.title
            return MapMarker(
                id: "ride-\(ride.id)", point: point, anchor: .bottom, name: "Ride to \(name)",
                order: isOn ? 2 : 1, action: { selected = ride.id }
            ) {
                Group {
                    if let km = ride.summary.roadKm {
                        Bubble(number: "\(km)", text: name)
                    } else {
                        Bubble(icon: .flag, text: name)
                    }
                }
                .overlay { if isOn { Capsule().strokeBorder(Theme.gradient, lineWidth: 3) } }
            }
        }
    }

    // MARK: - Card

    @ViewBuilder
    private var card: some View {
        if let rides, !rides.isEmpty {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 10) {
                    ForEach(rides) { ride in
                        Button { path.append(.ride(ride.id)) } label: {
                            RideCard(ride: ride.summary, distanceKm: ride.distanceKm)
                        }
                        .buttonStyle(.press)
                        .containerRelativeFrame(.horizontal)
                        .onAppear {
                            if ride.id == rides.last?.id { Task { await loadMore() } }
                        }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $selected)
            .scrollIndicators(.hidden)
            .frame(height: 190)
            .clipShape(.rect(cornerRadius: 26))
            .animation(.snappy, value: selected)
            if let ride = rides.first(where: { $0.id == selected }) ?? rides.first { button(ride.summary) }
        } else if rides != nil {
            Text("No rides here yet").text(.heading)
            Text("Look somewhere else, or plan one yourself with +.").foregroundStyle(Theme.dim)
            Button("Change the search") { isChoosing = true }.buttonStyle(.go(.quiet))
        } else if error == nil, area.place != nil || here != nil {
            Waiting()
        } else {
            Text("Where do you want to ride?").text(.heading)
            Text("Allow location in Settings, or choose a place.").foregroundStyle(Theme.dim)
            Button("Choose a place") { page = .place }.buttonStyle(.go())
        }
    }

    @ViewBuilder
    private func button(_ ride: RideSummary) -> some View {
        if ride.myStatus == nil || ride.myStatus == .left, ride.hostId != session.profile?.id {
            JoinButtons(ride: ride) { new in
                replace(new.summary)
                if new.details != nil { path.append(.ride(new.summary.id)) }
            }
        } else {
            Button("Open ride") { path.append(.ride(ride.id)) }.buttonStyle(.go())
        }
    }

    private func replace(_ ride: RideSummary) {
        guard let index = rides?.firstIndex(where: { $0.id == ride.id }), let old = rides?[index]
        else { return }
        rides?[index] = FoundRide(summary: ride, distanceKm: old.distanceKm)
    }

    // MARK: - Searching

    /// Empty for an electric bike, which fits any ride.
    private var engineCc: Int? {
        session.profile?.bikes.first { $0.id == area.match.bikeId }?.engineCc
    }

    /// The same search again, such as after coming back to this tab, keeps the old rides until
    /// the new ones are here.
    private func search() async {
        if searched != area {
            rides = nil
            selected = nil
        }
        searched = area
        next = nil
        if area.place == nil { here = await finder.current() }
        guard let point = area.place?.point ?? here, !Task.isCancelled else { return }
        do {
            let page = try await session.api.findRides(
                near: point, radiusKm: area.radiusKm, match: area.match, engineCc: engineCc,
                after: nil)
            rides = page.rides
            next = page.next
            if !page.rides.contains(where: { $0.id == selected }) { selected = page.rides.first?.id }
        } catch {
            self.error = error
        }
    }

    private func loadMore() async {
        guard let next, !isLoadingMore, let point = area.place?.point ?? here else { return }
        isLoadingMore = true
        defer { isLoadingMore = false }
        let old = area
        do {
            let page = try await session.api.findRides(
                near: point, radiusKm: area.radiusKm, match: area.match, engineCc: engineCc,
                after: next)
            // Drop the page if a new search began meanwhile.
            guard old == area, self.next == next else { return }
            rides?.append(contentsOf: page.rides)
            self.next = page.next
        } catch {
            self.error = error
        }
    }
}

/// Which rides the map shows.
private struct ExploreChoices: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @Binding var area: ExploreView.Area

    var body: some View {
        Page("Which rides?", leave: .close) {
            ChipPicker(selection: $area.radiusKm, choices: [10, 25, 50, 100, 200]) { "\($0) km" }
            .named("How far away they start")
            ChipPicker(
                selection: $area.match.pace, choices: [Pace?.none] + Pace.allCases.map(Optional.some)
            ) { $0?.label ?? "Any" }
            .named("Pace")
            ChipPicker(
                selection: $area.match.experience,
                choices: [Experience?.none] + Experience.allCases.map(Optional.some)
            ) { $0?.ownLabel ?? "Any" }
            .named("Your experience")
            if session.profile?.bikes.isEmpty == false {
                BikePicker(selection: $area.match.bikeId, emptyLabel: "Any").named("Your bike")
            }
        } footer: {
            Button("Show rides") { dismiss() }.buttonStyle(.go())
        }
    }
}
