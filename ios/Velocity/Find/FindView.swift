import SwiftUI

/// Upcoming public rides near the rider, or near a place they choose.
struct FindView: View {
    @Environment(Session.self) private var session
    @State private var area = Area()
    @State private var here: Point?
    @State private var rides: [FoundRide]?
    @State private var next: SearchPage.Position?
    @State private var isLoadingMore = false
    @State private var isPicking = false
    @State private var error: (any Error)?
    @State private var finder = LocationFinder()

    /// Changing this starts a new search.
    private struct Area: Equatable {
        /// Empty means where the rider is.
        var place: Place?
        var radiusKm = 50
        var match = RideMatch.load()
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button { isPicking = true } label: {
                        LabeledContent("Near", value: area.place?.name ?? "My location")
                    }
                    .foregroundStyle(.primary)
                    if area.place != nil {
                        Button("Use my location") { area.place = nil }
                    }
                    Picker("Within", selection: $area.radiusKm) {
                        ForEach([10, 25, 50, 100, 200], id: \.self) { Text("\($0) km").tag($0) }
                    }
                }
                Section("What suits you") {
                    Picker("Pace", selection: $area.match.pace) {
                        Text("Any").tag(Pace?.none)
                        ForEach(Pace.allCases) { Text($0.label).tag(Optional($0)) }
                    }
                    Picker("Your experience", selection: $area.match.experience) {
                        Text("Not set").tag(Experience?.none)
                        ForEach(Experience.allCases) { Text($0.ownLabel).tag(Optional($0)) }
                    }
                    BikePicker(selection: $area.match.bikeId, emptyLabel: "Any")
                }
                results
            }
            .onChange(of: area.match) { area.match.save() }
            .navigationTitle("Find rides")
            .toolbar {
                NavigationLink { NearbyView() } label: {
                    Label("Nearby", systemImage: "wrench.and.screwdriver")
                }
            }
            .navigationDestination(for: RideView.Source.self) { RideView(source: $0) }
            .sheet(isPresented: $isPicking) {
                PlacePicker(title: "Find rides near", near: area.place) { area.place = $0 }
            }
            .task(id: area) { await search() }
            .refreshable { await search() }
            .errorAlert($error)
        }
    }

    @ViewBuilder
    private var results: some View {
        if let rides, !rides.isEmpty {
            Section {
                ForEach(rides) { ride in
                    NavigationLink(value: RideView.Source.ride(ride.id)) {
                        RideRow(ride: ride.summary, distanceKm: ride.distanceKm)
                    }
                    .onAppear {
                        if ride.id == rides.last?.id { Task { await loadMore() } }
                    }
                }
            }
        } else if rides != nil {
            Text("No rides found. Try a bigger distance or other choices above.").foregroundStyle(.secondary)
        } else if error == nil, area.place != nil || here != nil {
            ProgressView().frame(maxWidth: .infinity)
        } else if error == nil {
            Text("Allow location in Settings, or choose a place above.")
                .foregroundStyle(.secondary)
        }
    }

    /// Empty for an electric bike, which fits any ride.
    private var engineCc: Int? {
        session.profile?.bikes.first { $0.id == area.match.bikeId }?.engineCc
    }

    private func search() async {
        rides = nil
        next = nil
        if area.place == nil { here = await finder.current() }
        guard let point = area.place?.point ?? here, !Task.isCancelled else { return }
        do {
            let page = try await session.api.findRides(
                near: point, radiusKm: area.radiusKm, match: area.match, engineCc: engineCc,
                after: nil)
            rides = page.rides
            next = page.next
        } catch {
            self.error = error
        }
    }

    private func loadMore() async {
        guard let next, !isLoadingMore, let point = area.place?.point ?? here else { return }
        isLoadingMore = true
        defer { isLoadingMore = false }
        let searched = area
        do {
            let page = try await session.api.findRides(
                near: point, radiusKm: area.radiusKm, match: area.match, engineCc: engineCc,
                after: next)
            // Drop the page if a new search began meanwhile.
            guard searched == area, self.next == next else { return }
            rides?.append(contentsOf: page.rides)
            self.next = page.next
        } catch {
            self.error = error
        }
    }
}
