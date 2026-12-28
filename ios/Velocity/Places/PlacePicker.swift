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
    @State private var query = ""
    @State private var results: [Place] = []
    @State private var error: (any Error)?
    @State private var finder = LocationFinder()

    private static let india = MKCoordinateRegion(
        center: .init(latitude: 22, longitude: 79),
        span: .init(latitudeDelta: 25, longitudeDelta: 25))

    var body: some View {
        NavigationStack {
            Map(position: $camera)
                .overlay { pin }
                .onMapCameraChange(frequency: .onEnd) { context in
                    region = context.region
                    // When zoomed far out, the middle of the map isn't a real choice.
                    let isClose = context.region.span.latitudeDelta < 0.5
                    let middle = context.region.center
                    center = isClose ? Point(lat: middle.latitude, lng: middle.longitude) : nil
                }
                .safeAreaInset(edge: .bottom) { chosen }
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
            .accessibilityHidden(true)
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
        if let near {
            move(to: near.point)
        } else if let here = await finder.current(), center == nil {
            move(to: here)
        }
    }

    private func move(to point: Point) {
        camera = .region(
            MKCoordinateRegion(
                center: point.coordinate, latitudinalMeters: 1500, longitudinalMeters: 1500))
    }

    private func show(_ result: Place) {
        results = []
        place = result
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
        // Keep the name of a search result while the map is still on it.
        if let place, let center, place.point.meters(to: center) < 30 { return }
        place = nil
        guard let center, (try? await Task.sleep(for: .milliseconds(300))) != nil else { return }
        let found = await PlaceSearch.describe(center)
        if !Task.isCancelled { place = found }
    }

    private struct NothingFound: LocalizedError {
        var errorDescription: String? { "No places found. Try another name, or move the map." }
    }
}
