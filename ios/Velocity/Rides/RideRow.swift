import SwiftUI

/// A ride in a list.
struct RideRow: View {
    let ride: RideSummary

    var body: some View {
        HStack(spacing: 14) {
            Scenery(ride: ride).frame(width: 64, height: 64).clipShape(.rect(cornerRadius: 18))
            VStack(alignment: .leading, spacing: 2) {
                if let label = ride.statusLabel {
                    Text(label).text(.small).bold().foregroundStyle(Theme.accent)
                }
                Text(ride.title).text(.strong)
                Text("\(ride.startsAt.asRideDate()), \(ride.riders)").note()
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            Forward()
        }
        .box(padding: 10)
        .accessibilityElement(children: .combine)
    }
}

/// A ride with a large picture.
struct RideCard: View {
    let ride: RideSummary
    /// How far away it starts.
    var distanceKm: Int?

    var body: some View {
        PictureCard(title: ride.title, detail: facts, label: ride.statusLabel) {
            Scenery(ride: ride)
        }
    }

    private var facts: String {
        var parts = [ride.startsAt.asRideDate()]
        if let km = ride.roadKm { parts.append("\(km) km") }
        parts.append(ride.placesLeft)
        if let distanceKm { parts.append("starts about \(max(1, distanceKm)) km away") }
        return parts.joined(separator: ", ")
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
