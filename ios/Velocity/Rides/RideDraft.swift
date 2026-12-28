import Foundation

/// What the host fills in to create or edit a ride.
struct RideDraft: Equatable {
    var title = ""
    var start: Place?
    var end: Place?
    var stops: [Place] = []
    var startsAt = RideDraft.tomorrowMorning()
    var maxRiders = 10
    var visibility = Visibility.inviteOnly
    var bikeId: UUID?
    var clubId: UUID?

    /// The backend changes only the fields it gets. Empty fields are left out.
    struct Request: Encodable, Equatable {
        var title: String?
        var start: Place?
        var end: Place?
        var stops: [Place]?
        var startsAt: Date?
        var maxRiders: Int?
        var visibility: Visibility?
        var bikeId: UUID?
        var clubId: UUID?
    }

    init() {}

    init(ride: RideSummary, details: Ride.Details) {
        title = ride.title
        start = details.start
        end = details.end
        stops = details.stops ?? []
        startsAt = ride.startsAt
        maxRiders = ride.maxRiders
        visibility = ride.visibility
    }

    var isComplete: Bool {
        !title.isBlank && title.count <= 80 && start != nil && end != nil
    }

    /// Everything, for a new ride.
    var asNewRide: Request {
        Request(
            title: title, start: start, end: end, stops: stops, startsAt: startsAt,
            maxRiders: maxRiders, visibility: visibility, bikeId: bikeId, clubId: clubId)
    }

    /// Only what is different, for an existing ride.
    func changes(from old: RideDraft) -> Request {
        Request(
            title: title == old.title ? nil : title,
            start: start == old.start ? nil : start,
            end: end == old.end ? nil : end,
            stops: stops == old.stops ? nil : stops,
            startsAt: startsAt == old.startsAt ? nil : startsAt,
            maxRiders: maxRiders == old.maxRiders ? nil : maxRiders,
            visibility: visibility == old.visibility ? nil : visibility)
    }

    private static func tomorrowMorning() -> Date {
        let calendar = Calendar.current
        let tomorrow = calendar.date(byAdding: .day, value: 1, to: .now) ?? .now
        return calendar.date(bySettingHour: 6, minute: 0, second: 0, of: tomorrow) ?? tomorrow
    }
}
