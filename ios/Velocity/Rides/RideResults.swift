import SwiftUI

/// How a finished ride went.
struct RideResults: View {
    let ride: RideSummary
    let members: [Member]
    /// Empty if this rider's live map was off.
    let myDistance: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 0) {
                Text(ride.startsAt, format: .dateTime.weekday(.wide).day().month(.wide))
                    .text(.strong)
                Text(ride.title).text(.huge).lineLimit(2).minimumScaleFactor(0.5)
            }
            HStack(alignment: .top, spacing: 12) {
                if let myDistance { fact(myDistance.asDistance, "you rode") }
                if let duration = ride.duration { fact(duration.asRideTime, "on the way") }
                if let averageSpeed { fact(averageSpeed, "with breaks") }
            }
            if myDistance == nil {
                Text("Your distance is measured while the live map is on.").text(.small)
            }
        }
        .foregroundStyle(Theme.onGradient)
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.gradient, in: .rect(cornerRadius: 30))
    }

    private func fact(_ value: String, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(value).text(.heading).lineLimit(1).minimumScaleFactor(0.6)
            Text(label).text(.small)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    /// Only this rider sees it, and it is calculated on the phone.
    private var averageSpeed: String? {
        guard let myDistance, let duration = ride.duration, duration >= 60 else { return nil }
        return Measurement(value: Double(myDistance) / duration, unit: UnitSpeed.metersPerSecond)
            .converted(to: Locale.current.measurementSystem == .metric ? .kilometersPerHour : .milesPerHour)
            .formatted(
                .measurement(
                    width: .abbreviated, usage: .asProvided,
                    numberFormatStyle: .number.precision(.fractionLength(0))))
    }
}

extension RideSummary {
    var duration: TimeInterval? {
        guard let startedAt, let endedAt, endedAt > startedAt else { return nil }
        return endedAt.timeIntervalSince(startedAt)
    }
}

extension TimeInterval {
    /// Such as "2 hr, 15 min".
    var asRideTime: String {
        Duration.seconds(self).formatted(
            .units(allowed: [.hours, .minutes], width: .abbreviated))
    }
}

extension Int {
    /// Metres, written in the rider's own units, such as "84 km".
    var asDistance: String { Double(self).asDistance }
}

extension Double {
    var asDistance: String {
        Measurement(value: self, unit: UnitLength.meters)
            .formatted(.measurement(width: .abbreviated, usage: .road))
    }
}
