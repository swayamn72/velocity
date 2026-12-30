import Foundation

/// Shows one rider the way along a route: the next turn, the next stop, and what to say aloud.
struct Guide {
    struct Step: Equatable {
        let kind: String
        /// A whole sentence, such as "Turn left onto Khopoli Road."
        let text: String
        /// How far it is from the start of the road, in metres.
        fileprivate let along: Double
    }

    struct Stop: Equatable {
        let name: String
        /// The last one is the destination.
        let isLast: Bool
        fileprivate let along: Double
    }

    /// Further from the road than this, the rider took another way.
    static let offRoadMeters = 150.0

    let route: Route
    private let track: RouteTrack
    private let steps: [Step]
    private let stops: [Stop]
    private var along: Double?
    private var spoken = Spoken()

    /// How far from the road the rider is.
    private(set) var away = 0.0

    /// `names` are the places after the start, in order.
    init?(route: Route, names: some Sequence<String>) {
        guard let track = RouteTrack(line: route.line, seconds: route.seconds) else { return nil }
        self.route = route
        self.track = track
        // At the end of each leg the route only says "you have arrived". We know where.
        stops = zip(route.legs, names).enumerated().map { index, stop in
            Stop(
                name: stop.1, isLast: index == route.legs.count - 1,
                along: track.meters(toPoint: stop.0.endsAt))
        }
        let turns = route.turns
            .filter { !["start", "straight", "arrive"].contains($0.kind) }
            .map { Step(kind: $0.kind, text: $0.text, along: track.meters(toPoint: $0.at)) }
        let arrivals = stops.map {
            Step(
                kind: "arrive", text: $0.isLast ? "You're at \($0.name)." : "Stop at \($0.name).",
                along: $0.along)
        }
        steps = (turns + arrivals).sorted { $0.along < $1.along }
    }

    /// Returns what to say now, if anything.
    mutating func moved(to point: Point) -> String? {
        guard let position = track.position(of: point, after: along) else {
            away = .infinity
            return nil
        }
        along = position.along
        away = position.away
        guard !isOffRoad, let step, let meters = metersToStep else { return nil }
        return spoken.next(step, meters: meters)
    }

    var isOffRoad: Bool { away > Self.offRoadMeters }

    /// The next thing to do. It stays until the rider has passed it.
    var step: Step? {
        guard let along else { return steps.first }
        return steps.first { $0.along > along - 15 }
    }

    var metersToStep: Double? {
        guard let step else { return nil }
        return max(0, step.along - (along ?? 0))
    }

    var stop: Stop? {
        guard let along else { return stops.first }
        return stops.first { $0.along > along - 100 }
    }

    /// Including the destination.
    var stopsLeft: Int {
        guard let along else { return stops.count }
        return stops.filter { $0.along > along - 100 }.count
    }

    var metersToStop: Double? {
        guard let stop else { return nil }
        return max(0, stop.along - (along ?? 0))
    }

    /// Riding time to the next stop, without breaks.
    var secondsToStop: TimeInterval? {
        guard let stop else { return nil }
        return max(0, track.secondsLeft(from: along ?? 0) - track.secondsLeft(from: stop.along))
    }

    /// Says each turn twice: some time before it, and just before it.
    private struct Spoken {
        private var step: Step?
        private var isAnnounced = false
        private var isDone = false

        mutating func next(_ step: Step, meters: Double) -> String? {
            if step != self.step {
                self.step = step
                isAnnounced = false
                isDone = false
            }
            if meters <= 80 {
                if isDone { return nil }
                isDone = true
                return step.text
            }
            guard (200...700).contains(meters), !isAnnounced else { return nil }
            isAnnounced = true
            let rounded = Int((meters / 100).rounded()) * 100
            return "In \(rounded) metres. \(step.text)"
        }
    }
}

extension Icon {
    /// The arrow for a turn.
    init(turn kind: String) {
        self = switch kind {
        case "slight_left", "keep_left", "exit_left": .slightLeft
        case "left": .left
        case "sharp_left": .sharpLeft
        case "slight_right", "keep_right", "exit_right": .slightRight
        case "right": .right
        case "sharp_right": .sharpRight
        case "turn_around": .turnAround
        case "roundabout": .roundabout
        case "merge": .merge
        case "ferry": .ship
        case "arrive": .flag
        default: .straight
        }
    }
}
