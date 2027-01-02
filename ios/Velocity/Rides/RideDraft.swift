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
    var pace = Pace.relaxed
    var experience = Experience.anyone
    var minEngineCc = 0
    var joinForm = JoinForm()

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
        var pace: Pace?
        var experience: Experience?
        var minEngineCc: Int?
        var joinForm: JoinForm?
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
        pace = ride.pace ?? .relaxed
        experience = ride.experience ?? .anyone
        minEngineCc = ride.minEngineCc ?? 0
        joinForm = ride.joinForm ?? JoinForm()
    }

    var isComplete: Bool { title.count <= 80 && start != nil && end != nil }

    /// Start, stops and destination, once both ends are chosen.
    var route: [Point] {
        guard let start, let end else { return [] }
        return ([start] + stops + [end]).map(\.point)
    }

    /// Everyone who may see the ride sees its name, so it never has the exact place.
    var suggestedTitle: String {
        end?.area.map { String($0.prefix(80)) } ?? "\(startsAt.formatted(.dateTime.weekday(.wide))) ride"
    }

    // MARK: - When

    /// Keeps the time of the day. A time that has passed becomes the next full quarter.
    mutating func moveDay(to day: Date, now: Date = .now) {
        let calendar = Calendar.current
        let time = calendar.dateComponents([.hour, .minute], from: startsAt)
        let new = calendar.date(
            bySettingHour: time.hour ?? 6, minute: time.minute ?? 0, second: 0, of: day)
        startsAt = max(new ?? day, Self.quarter(after: now))
    }

    /// Keeps the day. A time that has passed becomes the next full quarter.
    mutating func moveTime(to time: Date, now: Date = .now) {
        let calendar = Calendar.current
        let parts = calendar.dateComponents([.hour, .minute], from: time)
        let new = calendar.date(
            bySettingHour: parts.hour ?? 6, minute: parts.minute ?? 0, second: 0, of: startsAt)
        startsAt = max(new ?? startsAt, Self.quarter(after: now))
    }

    private static func quarter(after now: Date) -> Date {
        let quarter = 15.0 * 60
        return Date(
            timeIntervalSinceReferenceDate:
                (now.timeIntervalSinceReferenceDate / quarter).rounded(.up) * quarter)
    }

    /// Everything, for a new ride.
    var asNewRide: Request {
        Request(
            title: title.isBlank ? suggestedTitle : title, start: start, end: end, stops: stops,
            startsAt: startsAt, maxRiders: maxRiders, visibility: visibility, bikeId: bikeId,
            clubId: clubId, pace: pace, experience: experience, minEngineCc: minEngineCc,
            joinForm: joinForm.isEmpty ? nil : joinForm.cleaned)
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
            visibility: visibility == old.visibility ? nil : visibility,
            pace: pace == old.pace ? nil : pace,
            experience: experience == old.experience ? nil : experience,
            minEngineCc: minEngineCc == old.minEngineCc ? nil : minEngineCc,
            joinForm: joinForm.cleaned == old.joinForm.cleaned ? nil : joinForm.cleaned)
    }

    private static func tomorrowMorning() -> Date {
        let calendar = Calendar.current
        let tomorrow = calendar.date(byAdding: .day, value: 1, to: .now) ?? .now
        return calendar.date(bySettingHour: 6, minute: 0, second: 0, of: tomorrow) ?? tomorrow
    }
}
