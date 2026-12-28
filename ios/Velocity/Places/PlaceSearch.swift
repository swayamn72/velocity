@preconcurrency import MapKit

/// Asks Apple Maps about places.
enum PlaceSearch {
    /// Places that match what the rider typed, closest to `region` first.
    static func find(_ text: String, near region: MKCoordinateRegion?) async throws -> [Place] {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = text
        if let region { request.region = region }
        let found = try await MKLocalSearch(request: request).start()
        return found.mapItems.prefix(20).map { place(from: $0.placemark, name: $0.name) }
    }

    /// Describes a spot. Without internet it still works, but with a plain name.
    static func describe(_ point: Point) async -> Place {
        let location = CLLocation(latitude: point.lat, longitude: point.lng)
        guard let found = try? await CLGeocoder().reverseGeocodeLocation(location).first else {
            return Place(lat: point.lat, lng: point.lng, name: "Pin on the map", area: nil)
        }
        var place = place(from: found, name: found.name)
        place.lat = point.lat
        place.lng = point.lng
        return place
    }

    private static func place(from placemark: CLPlacemark, name: String?) -> Place {
        let area = placemark.subLocality ?? placemark.locality ?? placemark.administrativeArea
        let position = placemark.location?.coordinate
        return Place(
            lat: position?.latitude ?? 0, lng: position?.longitude ?? 0,
            name: String((name ?? area ?? "Pin on the map").prefix(200)),
            area: area.map { String($0.prefix(200)) })
    }
}

extension Point {
    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lng) }

    func meters(to other: Point) -> Double {
        CLLocation(latitude: lat, longitude: lng)
            .distance(from: CLLocation(latitude: other.lat, longitude: other.lng))
    }
}

extension Place {
    /// Opens Apple Maps with the way there.
    func openDirections() {
        let item = MKMapItem(placemark: MKPlacemark(coordinate: point.coordinate))
        item.name = name
        item.openInMaps(launchOptions: [
            MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeDriving
        ])
    }
}
