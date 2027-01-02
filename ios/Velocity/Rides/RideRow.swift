import SwiftUI

/// A ride in a list.
struct RideRow: View {
    let ride: RideSummary

    var body: some View {
        HStack(spacing: 14) {
            Scenery(name: ride.scenery)
                .frame(width: 68, height: 68)
                .clipShape(.rect(cornerRadius: 20))
            VStack(alignment: .leading, spacing: 2) {
                Text(ride.title).text(.strong)
                Text("\(ride.startsAt.asRideDate()), \(ride.riders)").note()
                if let label = ride.statusLabel { Text(label).text(.tiny) }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            Forward()
        }
        .box(padding: 10)
        .accessibilityElement(children: .combine)
    }
}

/// A ride with a large photo.
struct RideCard: View {
    nonisolated static let height: CGFloat = 216

    let ride: RideSummary
    /// How far away it starts.
    var distanceKm: Int?

    var body: some View {
        PhotoCard(picture: ride.scenery, title: ride.title, facts: facts, height: Self.height) {
            Tag(text: ride.startsAt.asRideDate(), hasDot: true)
            Spacer(minLength: 8)
            if let label = ride.statusLabel { Tag(text: label, isWhite: true) }
        } more: {
            EmptyView()
        }
    }

    private var facts: [Fact] {
        var facts = [Fact(.users, ride.placesLeft)]
        if let km = ride.roadKm { facts.insert(Fact(.route, "\(km) km"), at: 0) }
        if let distanceKm { facts.append(Fact(.pin, "\(max(1, distanceKm)) km away")) }
        return facts
    }
}

extension RideSummary {
    /// Such as "3 of 10 riders".
    var riders: String {
        status == .ended
            ? "\(riderCount) \(riderCount == 1 ? "rider" : "riders")"
            : "\(riderCount) of \(maxRiders) riders"
    }

    var placesLeft: String {
        switch maxRiders - riderCount {
        case ..<1: "full"
        case 1: "1 place left"
        case let left: "\(left) places left"
        }
    }

    var statusLabel: String? {
        switch (status, myStatus) {
        case (.live, _): "Live now"
        case (.ended, _): "Ended"
        case (.cancelled, _): "Cancelled"
        case (_, .requested): "Waiting for host"
        case _ where invited == true: "You're invited"
        default: nil
        }
    }

    var areas: String? {
        let known = [startArea, endArea].compactMap(\.self)
        return known.isEmpty ? nil : known.joined(separator: " to ")
    }
}

extension Date {
    /// The way riders say it, such as "Tomorrow, 6:00 AM" or "Sun 6:00 AM, in 4 days".
    func asRideDate(now: Date = .now) -> String {
        let calendar = Calendar.current
        let time = formatted(date: .omitted, time: .shortened)
        let days = calendar.dateComponents(
            [.day], from: calendar.startOfDay(for: now), to: calendar.startOfDay(for: self)
        ).day ?? 0
        switch days {
        case -1: return "Yesterday"
        case 0: return "Today, \(time)"
        case 1: return "Tomorrow, \(time)"
        case 2...6: return "\(formatted(.dateTime.weekday())) \(time), in \(days) days"
        case 7...: return "\(formatted(.dateTime.weekday().day().month())), \(time)"
        default: return formatted(.dateTime.day().month().year())
        }
    }
}
