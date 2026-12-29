import MapKit
import SwiftUI

/// Choose a place by searching, or by moving the map under the pin.
struct PlacePicker: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    /// Where the map opens. Without it, the map opens where the rider is.
    let near: Place?
    let onPick: (Place) -> Void

    @State private var camera = MapCameraPosition.region(Self.india)
    @State private var region: MKCoordinateRegion?
    @State private var center: Point?
    @State private var place: Place?
    /// A place the map was sent to. It keeps its name while the pin is on it.
    @State private var target: Place?
    @State private var query = ""
    @State private var results: [Place] = []
    @State private var error: (any Error)?
    @State private var finder = LocationFinder()

    private static let india = MKCoordinateRegion(
        center: .init(latitude: 22, longitude: 79),
        span: .init(latitudeDelta: 25, longitudeDelta: 25))

    var body: some View {
        NavigationStack {
            // The map and the button are next to each other and don't overlap, so the pin in
            // the middle of the map is also on the middle of the region.
            VStack(spacing: 0) {
                Map(position: $camera) {
                    // Shows the exact spot that is saved.
                    if let center {
                        Annotation("", coordinate: center.coordinate, anchor: .center) {
                            Circle().fill(.red).frame(width: 8, height: 8)
                                .accessibilityElement()
                                .accessibilityIdentifier("spot")
                        }
                    }
                }
                .overlay { pin }
                .onMapCameraChange(frequency: .onEnd) { context in
                    region = context.region
                    // When zoomed far out, the pin isn't on a real choice.
                    let isClose = context.region.span.latitudeDelta < 0.5
                    let middle = context.region.center
                    let new = isClose ? Point(lat: middle.latitude, lng: middle.longitude) : nil
                    // The map reports tiny changes when it settles. They are the same spot.
                    if let new, let center, new.meters(to: center) < 1 { return }
                    center = new
                }
                chosen
            }
            .overlay { if !results.isEmpty { resultList } }
            .searchable(text: $query, prompt: "Search for a place")
            .onSubmit(of: .search) { Task { await search() } }
            .onChange(of: query) { if query.isEmpty { results = [] } }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
            .errorAlert($error)
        }
        .task { await open() }
        .task(id: center) { await describeCenter() }
    }

    private var pin: some View {
        Image(systemName: "mappin")
            .font(.largeTitle)
            .foregroundStyle(.red)
            // The tip of the pin marks the spot, not its middle.
            .alignmentGuide(VerticalAlignment.center) { $0[.bottom] }
            .allowsHitTesting(false)
            .accessibilityElement()
            .accessibilityIdentifier("pin")
    }

    private var chosen: some View {
        VStack(spacing: 12) {
            if let place {
                VStack(spacing: 2) {
                    Text(place.name).font(.headline)
                    if let area = place.area { Text(area).foregroundStyle(.secondary) }
                }
                .multilineTextAlignment(.center)
            } else if center == nil {
                Text("Search, or zoom in on the map").foregroundStyle(.secondary)
            } else {
                ProgressView()
            }
            Button {
                if let place { onPick(place) }
                dismiss()
            } label: {
                Text("Use this place").frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .disabled(place == nil)
        }
        .padding()
        .frame(maxWidth: .infinity)
        .background(.background)
    }

    private var resultList: some View {
        List(results, id: \.self) { result in
            Button {
                show(result)
            } label: {
                VStack(alignment: .leading) {
                    Text(result.name)
                    if let area = result.area {
                        Text(area).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            .foregroundStyle(.primary)
        }
    }

    private func open() async {
        let start = if let near { near.point } else { await finder.current() }
        // A map that is still opening can ignore a move, so wait until it reports its region.
        for _ in 0..<30 where region == nil {
            try? await Task.sleep(for: .milliseconds(100))
        }
        // The rider may already have chosen something while we waited.
        guard let start, center == nil, target == nil else { return }
        target = near
        move(to: start)
    }

    private func move(to point: Point) {
        // Chosen right away, without waiting for the map to get there.
        center = point
        camera = .region(
            MKCoordinateRegion(
                center: point.coordinate, latitudinalMeters: 1500, longitudinalMeters: 1500))
    }

    private func show(_ result: Place) {
        results = []
        target = result
        move(to: result.point)
    }

    private func search() async {
        guard !query.isBlank else { return }
        do {
            results = try await PlaceSearch.find(query, near: region)
            if results.isEmpty { error = NothingFound() }
        } catch {
            self.error = NothingFound()
        }
    }

    /// Runs again each time the map stops. Moving it further cancels the earlier one.
    private func describeCenter() async {
        if let target, let center, target.point.meters(to: center) < 30 {
            place = target
            return
        }
        place = nil
        guard let center, (try? await Task.sleep(for: .milliseconds(300))) != nil else { return }
        let found = await PlaceSearch.describe(center)
        if !Task.isCancelled { place = found }
    }

    private struct NothingFound: LocalizedError {
        var errorDescription: String? { "No places found. Try another name, or move the map." }
    }
}
