import Foundation

/// A spot on the map. `area` is a rough description, such as "Bandra", which people who
/// haven't joined can see. The rest is only for riders in the ride.
struct Place: Codable, Hashable {
    var lat: Double
    var lng: Double
    var name: String
    var area: String?

    var point: Point { Point(lat: lat, lng: lng) }
}

struct Point: Codable, Hashable {
    var lat: Double
    var lng: Double
}
