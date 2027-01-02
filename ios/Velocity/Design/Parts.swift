import SwiftUI

nonisolated extension UUID {
    /// Chooses one of a few pictures. The same rider, ride or bike always gets the same one, on
    /// iPhone and on Android.
    func picture(of count: Int) -> Int {
        uuidString.utf8.reduce(0) { $0 + Int($1) } % count
    }
}

/// The picture of a rider without a photo.
struct Helmet: View {
    let rider: UUID
    var size: CGFloat = 44

    var body: some View {
        Image("helmet-\(rider.picture(of: 6))")
            .resizable()
            .frame(width: size, height: size)
            .clipShape(.circle)
            .accessibilityHidden(true)
    }
}

/// The riders of a ride, overlapping. Only the first few, and then how many more.
struct HelmetStack: View {
    let members: [Member]
    var size: CGFloat = 38
    var most = 4
    /// At the end, such as "3/10".
    var count: String?

    var body: some View {
        let more = members.count - most
        HStack(spacing: -11) {
            ForEach(members.prefix(most)) { member in
                RiderPicture(rider: member.userId, photo: member.photoId, size: size)
                    .overlay { ring }
            }
            if let last = count ?? (more > 0 ? "+\(more)" : nil) {
                Text(last)
                    .font(.custom("HankenGrotesk-Medium", fixedSize: last.count > 4 ? 10 : 12))
                    .foregroundStyle(Theme.ink.light)
                    .lineLimit(1)
                    .frame(width: size, height: size)
                    .background(.white, in: .circle)
                    .overlay { ring }
            }
        }
        .accessibilityHidden(true)
    }

    private var ring: some View { Circle().strokeBorder(Theme.card, lineWidth: 2) }
}

// MARK: - Photos

extension Image {
    /// Fills the space, and sticks out of it until it is cut off. iOS still gives the part that
    /// was cut off the taps of what is there, so the photo itself never takes any.
    func filling() -> some View {
        resizable().scaledToFill().allowsHitTesting(false)
    }
}

/// A photo that fills the space it gets and never makes it bigger.
struct Scenery: View {
    let name: String

    var body: some View {
        Color.clear
            .overlay { Image(name).filling() }
            .clipped()
            .contentShape(.rect)
            .accessibilityHidden(true)
    }
}

extension RideSummary {
    /// The same ride always gets the same photo.
    var scenery: String {
        let hour = Calendar.current.component(.hour, from: startsAt)
        if hour >= 19 || hour < 4 { return "ride-night" }
        let roads = ["pine", "ghat", "coast", "tea", "fort", "bridge", "falls", "rider"]
        return "ride-\(roads[id.picture(of: roads.count)])"
    }
}

extension Club {
    var scenery: String {
        let groups = ["group", "chai", "camp", "city"]
        return "club-\(groups[id.picture(of: groups.count)])"
    }
}

extension Bike {
    /// A bike on white.
    var picture: String { "bike-\(id.picture(of: 3))" }
}

/// Dark at the bottom, so that white words can be read on any photo.
struct Shade: View {
    /// Where it begins, from 0 at the top to 1 at the bottom.
    var from = 0.35

    var body: some View {
        LinearGradient(
            stops: [
                .init(color: .clear, location: from),
                .init(color: .black.opacity(0.5), location: from + (1 - from) * 0.55),
                .init(color: .black.opacity(0.82), location: 1),
            ], startPoint: .top, endPoint: .bottom)
    }
}

/// Something short with an icon, such as "88 km".
struct Fact {
    let icon: Icon
    let text: String

    init(_ icon: Icon, _ text: String) {
        self.icon = icon
        self.text = text
    }
}

struct Facts: View {
    let facts: [Fact]

    var body: some View {
        HStack(spacing: 16) {
            ForEach(Array(facts.enumerated()), id: \.offset) { _, fact in
                HStack(spacing: 7) {
                    Symbol(fact.icon, size: 18)
                    Text(fact.text).text(.chip).lineLimit(1).minimumScaleFactor(0.75)
                }
            }
        }
    }
}

/// A photo with its name at the bottom, and something small at the top.
struct PhotoCard<Top: View, More: View>: View {
    let picture: String
    let title: String
    var facts: [Fact] = []
    var height: CGFloat = 210
    /// What covers the lower part, such as the tabs.
    var covered: CGFloat = 0
    @ViewBuilder let top: Top
    /// Below the name.
    @ViewBuilder let more: More

    var body: some View {
        let isTall = height > 300
        Scenery(name: picture)
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .overlay { Shade(from: isTall ? 0.35 : 0.1) }
            .overlay(alignment: .top) {
                HStack { top }.frame(maxWidth: .infinity, alignment: .leading).padding(16)
            }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(title).text(.photo).lineLimit(2).minimumScaleFactor(0.6)
                    if !facts.isEmpty { Facts(facts: facts) }
                    more
                }
                .multilineTextAlignment(.leading)
                .padding(.horizontal, 20)
                .padding(.bottom, 19 + covered)
            }
            .onDark()
            .clipShape(.rect(cornerRadius: isTall ? 38 : 30))
            .contentShape(.rect(cornerRadius: isTall ? 38 : 30))
            .accessibilityElement(children: .combine)
    }
}

// MARK: - Numbers

/// A few facts next to each other, each in its own box.
struct Tiles: View {
    let facts: [Fact]

    var body: some View {
        HStack(spacing: 9) {
            ForEach(Array(facts.enumerated()), id: \.offset) { _, fact in
                Tile(icon: fact.icon, text: fact.text)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// An icon with a word below it, in its own box.
struct Tile: View {
    let icon: Icon
    let text: String
    var isSmall = false

    var body: some View {
        VStack(spacing: 9) {
            Symbol(icon)
            Text(text)
                .font(isSmall ? TextKind.tiny.font : .hanken("SemiBold", 15, .subheadline))
                .lineLimit(2)
                .minimumScaleFactor(0.8)
                .multilineTextAlignment(.center)
        }
        .padding(.vertical, 16)
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.box, in: .rect(cornerRadius: 26))
        .accessibilityElement(children: .combine)
    }
}

/// How much of something is done, from 0 to 1.
struct ProgressBar: View {
    let value: Double

    var body: some View {
        GeometryReader { space in
            Capsule().fill(Theme.ink.opacity(0.14))
            Capsule().fill(Theme.ink)
                .frame(width: max(9, space.size.width * min(max(value, 0), 1)))
        }
        .frame(height: 9)
        .accessibilityHidden(true)
    }
}

/// Who found the places and roads. The free plan of Geoapify asks for this.
struct MapCredit: View {
    var body: some View {
        Text("Powered by Geoapify, © OpenStreetMap contributors")
            .font(.hanken("Regular", 11, .caption2))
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
                    Circle().fill(Theme.main).opacity(hasRide ? 1 : 0).frame(width: 7, height: 7)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(
                    calendar.isDateInToday(day) ? AnyShapeStyle(Theme.soft) : AnyShapeStyle(.clear),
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
