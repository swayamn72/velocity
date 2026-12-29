@preconcurrency import MapKit
import SwiftUI

/// Something a rider may need on the road.
enum NearbyKind: String, CaseIterable, Identifiable {
    case fuel = "Fuel", food = "Food", repair = "Repair", puncture = "Puncture", hospital = "Hospital"

    var id: Self { self }

    /// What Apple Maps is asked for, in the words that are used in India.
    var query: String {
        switch self {
        case .fuel: "petrol pump"
        case .food: "restaurant"
        case .repair: "motorcycle repair"
        case .puncture: "tyre puncture repair"
        case .hospital: "hospital"
        }
    }
}

struct NearbyPlace: Identifiable, Equatable {
    let id = UUID()
    let place: Place
    let meters: Double
    let phone: String?
}

enum NearbySearch {
    static func find(_ kind: NearbyKind, near here: Point) async throws -> [NearbyPlace] {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = kind.query
        request.resultTypes = .pointOfInterest
        request.region = MKCoordinateRegion(
            center: here.coordinate, latitudinalMeters: 20_000, longitudinalMeters: 20_000)
        let found: MKLocalSearch.Response
        do {
            found = try await MKLocalSearch(request: request).start()
        } catch let error as MKError where error.code == .placemarkNotFound {
            return []
        }
        let places = found.mapItems.map { item in
            let position = item.placemark.coordinate
            let place = Place(
                lat: position.latitude, lng: position.longitude,
                name: item.name ?? kind.rawValue, area: item.placemark.locality)
            return NearbyPlace(
                place: place, meters: here.meters(to: place.point), phone: item.phoneNumber)
        }
        return closest(places)
    }

    /// Apple sometimes adds places that are far away.
    static func closest(_ places: [NearbyPlace]) -> [NearbyPlace] {
        places.filter { $0.meters < 50_000 }.sorted { $0.meters < $1.meters }
    }
}

/// Fuel, food, repair, puncture shops and hospitals around the rider, from Apple Maps.
struct NearbyView: View {
    @State private var kind = NearbyKind.fuel
    @State private var places: [NearbyPlace]?
    @State private var problem: String?
    @State private var finder = LocationFinder()

    var body: some View {
        GlassList {
            Section {
                Picker("What", selection: $kind) {
                    ForEach(NearbyKind.allCases) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                .cardRow()
            } footer: {
                Text("From Apple Maps. Call first, because a place may be closed.")
            }
            if let places {
                if places.isEmpty {
                    Text("Nothing found within 50 km.").foregroundStyle(.secondary)
                }
                ForEach(places) { row($0) }
            } else if let problem {
                Text(problem).foregroundStyle(.secondary)
            } else {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Nearby")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: kind) { await search() }
        .refreshable { await search() }
    }

    private func row(_ found: NearbyPlace) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(found.place.name).font(.headline)
            Text(found.meters.asDistance).font(.title.bold())
            HStack {
                Button("Directions") { found.place.openDirections() }.buttonStyle(.pill(.solid))
                if let phone = found.phone, let url = Self.callLink(phone) {
                    Link("Call", destination: url).buttonStyle(.pill(.glass))
                }
            }
        }
        .glassCard()
        .cardRow()
    }

    static func callLink(_ phone: String) -> URL? {
        let digits = phone.filter { $0 == "+" || ("0"..."9").contains($0) }
        return digits.isEmpty ? nil : URL(string: "tel:\(digits)")
    }

    private func search() async {
        places = nil
        problem = nil
        guard let here = await finder.current() else {
            if !Task.isCancelled { problem = "Allow location in Settings to see what is near you." }
            return
        }
        do {
            let found = try await NearbySearch.find(kind, near: here)
            if !Task.isCancelled { places = found }
        } catch {
            if !Task.isCancelled { problem = "Can't search now. Check your internet connection." }
        }
    }
}
