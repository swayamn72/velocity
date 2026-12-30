import SwiftUI

/// A rider's picture. The same rider always gets the same helmet.
struct Helmet: View {
    let rider: UUID
    var size: CGFloat = 44

    var body: some View {
        Image("helmet-\(Self.number(for: rider))")
            .resizable()
            .frame(width: size, height: size)
            .clipShape(.circle)
            .accessibilityHidden(true)
    }

    static func number(for rider: UUID) -> Int {
        rider.uuidString.utf8.reduce(0) { $0 + Int($1) } % 6
    }
}

/// The riders of a ride, overlapping. Only the first few, and then how many more.
struct HelmetStack: View {
    let members: [Member]
    var size: CGFloat = 38
    var most = 4

    var body: some View {
        let more = members.count - most
        HStack(spacing: -11) {
            ForEach(members.prefix(most)) { member in
                RiderPicture(rider: member.userId, photo: member.photoId, size: size)
                    .overlay { Circle().stroke(Theme.page, lineWidth: 2) }
            }
            if more > 0 {
                Text("+\(more)")
                    .font(.custom("Sora-Bold", size: 13))
                    .frame(width: size, height: size)
                    .background(Theme.page, in: .circle)
                    .overlay { Circle().strokeBorder(Theme.border) }
            }
        }
        .accessibilityHidden(true)
    }
}

/// A painted picture for a ride or club. The same one always gets the same picture.
struct Scenery: View {
    let name: String

    init(ride: RideSummary) {
        name = Self.name(id: ride.id, hour: Calendar.current.component(.hour, from: ride.startsAt))
    }

    init(club: Club) { name = Self.name(id: club.id, hour: 12) }

    var body: some View {
        // The picture fills the space and never makes it bigger.
        Color.clear
            .overlay { Image(name).resizable().scaledToFill() }
            .clipped()
            .accessibilityHidden(true)
    }

    static func name(id: UUID, hour: Int) -> String {
        if hour >= 19 || hour < 4 { return "ride-night" }
        if hour < 7 { return "ride-dawn" }
        return ["ride-coast", "ride-rain", "ride-dawn"][Helmet.number(for: id) % 3]
    }
}

/// A picture with white text at the bottom.
struct PictureCard<Picture: View>: View {
    let title: String
    let detail: String
    /// Such as "Live now".
    var label: String?
    var height: CGFloat = 190
    @ViewBuilder let picture: Picture

    var body: some View {
        picture
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .overlay(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 3) {
                    if let label { Text(label).text(.strong) }
                    Text(title)
                        .font(.custom("Sora-ExtraBold", size: 28, relativeTo: .title))
                        .tracking(-1.2)
                        .lineLimit(2)
                        .minimumScaleFactor(0.7)
                    Text(detail).text(.small)
                }
                .foregroundStyle(.white)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
                .padding(.top, 44)
                // Dark enough to read the text on any picture.
                .background {
                    LinearGradient(
                        colors: [.clear, Color(hex: 0x12081F).opacity(0.86)],
                        startPoint: .top, endPoint: .bottom)
                }
            }
            .clipShape(.rect(cornerRadius: 26))
            .contentShape(.rect)
            .accessibilityElement(children: .combine)
    }
}

/// A few numbers next to each other, each in its own box.
struct Stats: View {
    let items: [(label: String, value: String)]

    var body: some View {
        HStack(spacing: 8) {
            ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.label).note()
                    Text(item.value).text(.number)
                }
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .box(padding: 11)
                .accessibilityElement(children: .combine)
            }
        }
    }
}

/// How much of something is done, from 0 to 1.
struct ProgressBar: View {
    let value: Double

    var body: some View {
        GeometryReader { space in
            Capsule().fill(Theme.field)
            Capsule().fill(Theme.gradient)
                .frame(width: max(12, space.size.width * min(max(value, 0), 1)))
        }
        .frame(height: 12)
        .accessibilityHidden(true)
    }
}

/// Which of the three steps to plan a ride this is.
struct StepBar: View {
    let step: Int

    var body: some View {
        HStack(spacing: 6) {
            ForEach(1...3, id: \.self) { number in
                Capsule()
                    .fill(number <= step ? AnyShapeStyle(Theme.gradient) : AnyShapeStyle(Theme.field))
                    .frame(height: 6)
            }
        }
        .accessibilityElement()
        .accessibilityLabel("Step \(step) of 3")
    }
}

/// Who found the places and roads. The free plan of Geoapify asks for this.
struct MapCredit: View {
    var body: some View {
        Text("Powered by Geoapify, © OpenStreetMap contributors")
            .font(.custom("Sora-Regular", size: 11, relativeTo: .caption2))
            .foregroundStyle(Theme.dim)
    }
}

/// This week, with a dot on the days that have a ride.
struct WeekStrip: View {
    let rides: [RideSummary]

    var body: some View {
        let calendar = Calendar.current
        let start = calendar.dateInterval(of: .weekOfYear, for: .now)?.start ?? .now
        HStack(spacing: 0) {
            ForEach(0..<7, id: \.self) { offset in
                let day = calendar.date(byAdding: .day, value: offset, to: start) ?? start
                let hasRide = rides.contains {
                    $0.status != .cancelled && calendar.isDate($0.startsAt, inSameDayAs: day)
                }
                VStack(spacing: 3) {
                    Text(day, format: .dateTime.weekday(.narrow)).note()
                    Text(day, format: .dateTime.day()).text(.strong)
                    Circle().fill(hasRide ? AnyShapeStyle(Theme.accent) : AnyShapeStyle(.clear))
                        .frame(width: 7, height: 7)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(
                    calendar.isDateInToday(day) ? AnyShapeStyle(Theme.field) : AnyShapeStyle(.clear),
                    in: .rect(cornerRadius: 16))
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    day.formatted(.dateTime.weekday(.wide).day().month(.wide))
                        + (hasRide ? ", ride" : ""))
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .box(padding: 6)
    }
}
