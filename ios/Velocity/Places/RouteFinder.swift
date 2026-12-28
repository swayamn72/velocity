@preconcurrency import MapKit

/// The roads between the places of a ride, from Apple Maps.
struct Route {
    let line: [CLLocationCoordinate2D]
    let meters: Double
    /// Without breaks, and with the traffic of the moment it was made.
    let seconds: TimeInterval
}

enum RouteFinder {
    /// Remembers routes while the app runs, because Apple limits how many we may ask for.
    private static var known: [[Point]: Route] = [:]

    /// Empty without internet, or if there is no road.
    static func route(through points: [Point]) async -> Route? {
        if let route = known[points] { return route }
        var line: [CLLocationCoordinate2D] = []
        var meters = 0.0
        var seconds = 0.0
        for (from, to) in zip(points, points.dropFirst()) {
            let request = MKDirections.Request()
            request.source = MKMapItem(placemark: MKPlacemark(coordinate: from.coordinate))
            request.destination = MKMapItem(placemark: MKPlacemark(coordinate: to.coordinate))
            request.transportType = .automobile
            guard let leg = try? await MKDirections(request: request).calculate().routes.first
            else { return nil }
            let polyline = leg.polyline
            var part = [CLLocationCoordinate2D](
                repeating: kCLLocationCoordinate2DInvalid, count: polyline.pointCount)
            polyline.getCoordinates(&part, range: NSRange(location: 0, length: part.count))
            line += part
            meters += leg.distance
            seconds += leg.expectedTravelTime
        }
        let route = Route(line: line, meters: meters, seconds: seconds)
        known[points] = route
        return route
    }
}
