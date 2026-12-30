import CoreLocation

/// The planned road as one long line, to see how far along it each rider is.
struct RouteTrack {
    /// Further from the road than this, a rider is not on the route. Riders on a parallel
    /// highway, or on their way to a fuel station, still count.
    static let maxMeters = 3000.0

    let meters: Double
    /// Without breaks.
    let seconds: TimeInterval
    /// The road on a flat plane, in metres from its first point.
    private let xs: [Double]
    private let ys: [Double]
    /// How far along the road each point is.
    private let lengths: [Double]
    private let origin: Point

    init?(_ route: Route) { self.init(line: route.line, seconds: route.seconds) }

    init?(line: [Point], seconds: TimeInterval) {
        guard let first = line.first, line.count > 1, seconds > 0 else { return nil }
        origin = first
        let flat = line.map { Self.flatten($0, from: first) }
        xs = flat.map(\.x)
        ys = flat.map(\.y)
        var lengths = [0.0]
        for index in 1..<flat.count {
            let step = hypot(xs[index] - xs[index - 1], ys[index] - ys[index - 1])
            lengths.append(lengths[index - 1] + step)
        }
        self.lengths = lengths
        meters = lengths[lengths.count - 1]
        self.seconds = seconds
        if meters < 1 { return nil }
    }

    /// Metres from the start, or empty when the rider is not on the route.
    func progress(of point: Point, after previous: Double? = nil) -> Double? {
        position(of: point, after: previous)?.along
    }

    /// How far along the road a point of its line is.
    func meters(toPoint number: Int) -> Double {
        lengths[min(max(number, 0), lengths.count - 1)]
    }

    /// How far along the road the rider is, and how far away from it.
    ///
    /// A road there and back passes the same place twice. Then the place that fits best with
    /// where the rider was before is used, and going forward is more likely than going back.
    func position(
        of point: Point, after previous: Double? = nil
    ) -> (along: Double, away: Double)? {
        let (x, y) = Self.flatten(point, from: origin)
        var pieces: [(away: Double, along: Double)] = []
        var nearest = Double.infinity
        for index in 1..<xs.count {
            let dx = xs[index] - xs[index - 1]
            let dy = ys[index] - ys[index - 1]
            let square = dx * dx + dy * dy
            let part = square == 0
                ? 0 : min(1, max(0, ((x - xs[index - 1]) * dx + (y - ys[index - 1]) * dy) / square))
            let away = hypot(x - xs[index - 1] - part * dx, y - ys[index - 1] - part * dy)
            nearest = min(nearest, away)
            pieces.append((away, lengths[index - 1] + part * square.squareRoot()))
        }
        guard nearest <= Self.maxMeters else { return nil }

        // Every time the road passes here, with the closest point of that pass.
        var passes: [(away: Double, along: Double)] = []
        var isPassing = false
        for piece in pieces {
            let isNear = piece.away <= nearest + 60
            if isNear, isPassing {
                if piece.away < passes[passes.count - 1].away { passes[passes.count - 1] = piece }
            } else if isNear {
                passes.append(piece)
            }
            isPassing = isNear
        }
        // Someone who has just started a round trip is at its start, not at its end.
        guard let previous else { return passes.first.map { ($0.along, $0.away) } }
        func cost(_ along: Double) -> Double {
            along >= previous ? along - previous : (previous - along) * 3
        }
        return passes.min { cost($0.along) < cost($1.along) }.map { ($0.along, $0.away) }
    }

    /// Riding time from here to the end, without breaks.
    func secondsLeft(from along: Double) -> TimeInterval {
        seconds * max(0, meters - along) / meters
    }

    /// Precise enough for the few hundred kilometres of a ride.
    private static func flatten(_ point: Point, from origin: Point) -> (x: Double, y: Double) {
        let perDegree = 111_195.0
        return (
            (point.lng - origin.lng) * perDegree * cos(origin.lat * .pi / 180),
            (point.lat - origin.lat) * perDegree
        )
    }
}

/// Where another rider is, seen from this rider.
enum Gap: Equatable {
    case together
    case ahead(Double), behind(Double)
    /// In a straight line, when one of the two is not on the route.
    case away(Double)

    init(mine: Double?, theirs: Double?, straight: Double) {
        if straight < 50 {
            self = .together
        } else if let mine, let theirs {
            self = theirs >= mine ? .ahead(theirs - mine) : .behind(mine - theirs)
        } else {
            self = .away(straight)
        }
    }

    var text: String {
        switch self {
        case .together: "With you"
        case .ahead(let meters): "\(meters.asDistance) ahead of you"
        case .behind(let meters): "\(meters.asDistance) behind you"
        case .away(let meters): "\(meters.asDistance) away"
        }
    }
}
