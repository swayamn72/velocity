import SwiftUI

/// A ride in a list.
struct RideRow: View {
    let ride: RideSummary

    var body: some View {
        HStack(spacing: 14) {
            Scenery(ride: ride).frame(width: 66, height: 66).clipShape(.rect(cornerRadius: 18))
            RideFacts(ride: ride)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

/// A ride with a large picture.
struct RideCard: View {
    let ride: RideSummary
    var distanceKm: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Scenery(ride: ride).frame(height: 150)
            RideFacts(ride: ride, distanceKm: distanceKm).padding(16)
        }
        .background(Theme.glass)
        .clipShape(.rect(cornerRadius: 26))
        .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Theme.line) }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// The ride this rider should look at first.
struct NextRideCard: View {
    let ride: RideSummary

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            DottedLabel(ride.status == .live ? "Live now" : "Next ride")
            Text(ride.title).font(.title.bold()).multilineTextAlignment(.leading)
            Text(ride.startsAt, format: .dateTime.weekday().day().month().hour().minute())
                .font(.subheadline.weight(.semibold))
            if let areas = ride.areas { Text(areas).font(.subheadline) }
            HStack {
                Text(ride.riders).font(.subheadline.weight(.semibold))
                Spacer()
                Text("View ride")
                    .font(.subheadline.bold())
                    .foregroundStyle(.white)
                    .padding(.horizontal, 18)
                    .frame(minHeight: 44)
                    .background(Theme.onGradient, in: .capsule)
            }
            .padding(.top, 10)
        }
        .gradientCard()
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

private struct RideFacts: View {
    let ride: RideSummary
    var distanceKm: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            // Not `.primary`, which would only be the strongest of the grey set below.
            Text(ride.title).font(.headline).foregroundStyle(Color.primary)
            if let label = ride.statusLabel {
                Text(label).font(.footnote.bold()).foregroundStyle(Color.accentColor)
            }
            Text(ride.startsAt, format: .dateTime.weekday().day().month().hour().minute())
                .foregroundStyle(Color.primary)
            if let areas = ride.areas { Text(areas) }
            if ride.status == .scheduled, let requirements = ride.requirements {
                Text(requirements)
            }
            Text(numbers)
        }
        .font(.subheadline)
        .foregroundStyle(.secondary)
        .multilineTextAlignment(.leading)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var numbers: String {
        var parts = [ride.riders]
        if let duration = ride.duration { parts.append(duration.asRideTime) }
        if let distanceKm { parts.append("about \(max(1, distanceKm)) km away") }
        return parts.joined(separator: " · ")
    }
}

extension RideSummary {
    /// Such as "3 of 10 riders".
    var riders: String {
        status == .ended
            ? "\(riderCount) \(riderCount == 1 ? "rider" : "riders")"
            : "\(riderCount) of \(maxRiders) riders"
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
