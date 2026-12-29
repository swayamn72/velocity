import SwiftUI

/// The round buttons of the app.
struct PillStyle: ButtonStyle {
    enum Kind { case gradient, solid, glass, help }

    @Environment(\.isEnabled) private var isEnabled
    let kind: Kind
    var isWide = true
    var height: CGFloat = 52

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .lineLimit(1)
            .minimumScaleFactor(0.75)
            .padding(.horizontal, 18)
            .frame(maxWidth: isWide ? .infinity : nil, minHeight: height)
            .foregroundStyle(text)
            .background(fill, in: .capsule)
            .overlay { if kind == .glass { Capsule().strokeBorder(.primary.opacity(0.14)) } }
            .contentShape(.capsule)
            .opacity(isEnabled ? (configuration.isPressed ? 0.7 : 1) : 0.4)
    }

    private var text: AnyShapeStyle {
        switch kind {
        case .gradient: AnyShapeStyle(Theme.onGradient)
        case .solid: AnyShapeStyle(Theme.onSolid)
        case .glass: AnyShapeStyle(.primary)
        case .help: AnyShapeStyle(.white)
        }
    }

    private var fill: AnyShapeStyle {
        switch kind {
        case .gradient: AnyShapeStyle(Theme.gradient)
        case .solid: AnyShapeStyle(Theme.solid)
        case .glass: AnyShapeStyle(Theme.glass)
        case .help: AnyShapeStyle(Theme.help)
        }
    }
}

extension ButtonStyle where Self == PillStyle {
    static func pill(
        _ kind: PillStyle.Kind, isWide: Bool = true, height: CGFloat = 52
    ) -> PillStyle {
        PillStyle(kind: kind, isWide: isWide, height: height)
    }
}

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

struct IconTile: View {
    let symbol: String

    init(_ symbol: String) { self.symbol = symbol }

    var body: some View {
        Image(systemName: symbol)
            .font(.body.weight(.semibold))
            .foregroundStyle(Color.accentColor)
            .frame(width: 40, height: 40)
            .background(Color.accentColor.opacity(0.18), in: .rect(cornerRadius: 13))
            .accessibilityHidden(true)
    }
}

struct MotorbikeBadge: View {
    var body: some View {
        Image("motorbike")
            .resizable()
            .frame(width: 30, height: 30)
            .foregroundStyle(Theme.onSolid)
            .frame(width: 58, height: 58)
            .background(Theme.solid, in: .circle)
            .accessibilityHidden(true)
    }
}

/// The dotted label on a bright card, like an old trip meter.
struct DottedLabel: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).font(.custom("Doto-Black", size: 20, relativeTo: .headline)).textCase(.uppercase)
    }
}

/// A few numbers next to each other.
struct Stats: View {
    let items: [(label: String, value: String)]

    var body: some View {
        HStack(alignment: .top, spacing: 14) {
            ForEach(Array(items.enumerated()), id: \.offset) { index, item in
                if index > 0 { Divider() }
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.label).font(.footnote).foregroundStyle(.secondary)
                    Text(item.value).font(.headline).minimumScaleFactor(0.7)
                }
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// A small choice in a row of choices.
struct Chip: View {
    let text: String
    var symbol: String?

    var body: some View {
        HStack(spacing: 6) {
            if let symbol { Image(systemName: symbol) }
            Text(text)
            Image(systemName: "chevron.down").font(.caption2.bold()).foregroundStyle(.secondary)
        }
        .font(.subheadline.weight(.semibold))
        .foregroundStyle(.primary)
        .padding(.horizontal, 14)
        .frame(minHeight: 44)
        .background(Theme.glass, in: .capsule)
        .overlay { Capsule().strokeBorder(.primary.opacity(0.12)) }
    }
}

/// Everything a rider did in finished rides.
struct TotalsCard: View {
    @Environment(Session.self) private var session
    @State private var totals: Totals?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("All your rides").font(.subheadline.weight(.semibold))
                    Text(totals?.distanceM.asDistance ?? "–")
                        .font(.system(.largeTitle, weight: .bold))
                        .minimumScaleFactor(0.6)
                        .lineLimit(1)
                }
                Spacer()
                MotorbikeBadge()
            }
            Divider()
            Stats(items: [
                ("Rides", totals.map { "\($0.rides)" } ?? "–"),
                ("Hosted", totals.map { "\($0.hosted)" } ?? "–"),
                ("Longest", totals?.longestM.asDistance ?? "–"),
            ])
        }
        .glassCard()
        // Without signal the old numbers stay. They aren't worth an error message.
        .task { if let new = try? await session.api.totals() { totals = new } }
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
                    Text(day, format: .dateTime.weekday(.narrow))
                        .font(.footnote).foregroundStyle(.secondary)
                    Text(day, format: .dateTime.day()).font(.callout.bold())
                    Circle().fill(hasRide ? Color.accentColor : .clear).frame(width: 6, height: 6)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(
                    calendar.isDateInToday(day) ? Color.primary.opacity(0.13) : .clear,
                    in: .rect(cornerRadius: 19))
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    day.formatted(.dateTime.weekday(.wide).day().month(.wide))
                        + (hasRide ? ", ride" : ""))
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .glassCard(padding: 6)
    }
}
