import SwiftUI

/// How a finished ride went.
struct RideResults: View {
    let ride: RideSummary
    let myDistance: Int?
    let onRecap: () -> Void

    var body: some View {
        Section {
            if let duration = ride.duration {
                LabeledContent("Duration", value: duration.asRideTime)
            }
            if let myDistance {
                LabeledContent("You rode", value: myDistance.asDistance)
                if let speed = averageSpeed {
                    LabeledContent("Average, with breaks", value: speed)
                }
            }
        } header: {
            Text("Summary")
        } footer: {
            if myDistance == nil {
                Text("Your distance is measured while the live map is on.")
            }
        }
        Section { Button("Share recap", action: onRecap).buttonStyle(.pill(.gradient)).cardRow() }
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
