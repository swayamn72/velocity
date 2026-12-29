import SwiftUI

/// A ride in a list.
struct RideRow: View {
    let ride: RideSummary
    var distanceKm: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(ride.title).font(.headline)
                Spacer()
                if let label = ride.statusLabel {
                    Text(label).font(.caption.bold()).foregroundStyle(.secondary)
                }
            }
            Text(ride.startsAt, format: .dateTime.weekday().day().month().hour().minute())
            if let areas = ride.areas {
                Text(areas).foregroundStyle(.secondary)
            }
            if ride.status == .scheduled, let requirements = ride.requirements {
                Text(requirements).foregroundStyle(.secondary)
            }
            HStack {
                Text(
                    ride.status == .ended
                        ? "\(ride.riderCount) riders" : "\(ride.riderCount) of \(ride.maxRiders) riders")
                if let duration = ride.duration { Text("· \(duration.asRideTime)") }
                if let distanceKm {
                    Text("· about \(max(1, distanceKm)) km away")
                }
            }
            .foregroundStyle(.secondary)
        }
        .font(.subheadline)
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

extension RideSummary {
    var statusLabel: String? {
        switch (status, myStatus) {
        case (.live, _): "Live now"
        case (.ended, _): "Ended"
        case (.cancelled, _): "Cancelled"
        case (_, .requested): "Waiting for host"
        default: nil
        }
    }

    var areas: String? {
        let known = [startArea, endArea].compactMap(\.self)
        return known.isEmpty ? nil : known.joined(separator: " to ")
    }
}
