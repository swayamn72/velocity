import Foundation

/// Our own directions don't know the traffic of the moment. Google Maps does, so riders can
/// open the same way there.
enum GoogleMaps {
    /// Opens the app, or the website if it isn't installed. The way starts where the rider is.
    static func way(through places: [Point]) -> URL? {
        guard let end = places.last else { return nil }
        var link = URLComponents(string: "https://www.google.com/maps/dir/")
        link?.queryItems = [
            URLQueryItem(name: "api", value: "1"),
            URLQueryItem(name: "destination", value: text(end)),
            URLQueryItem(name: "travelmode", value: "two-wheeler"),
        ]
        // Google allows 9 places on the way.
        let between = places.dropLast().suffix(9).map(text)
        if !between.isEmpty {
            link?.queryItems?.append(
                URLQueryItem(name: "waypoints", value: between.joined(separator: "|")))
        }
        return link?.url
    }

    private static func text(_ point: Point) -> String { "\(point.lat),\(point.lng)" }
}
