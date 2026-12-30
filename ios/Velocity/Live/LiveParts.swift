import SwiftUI

/// The next turn in large letters, and the next stop below it.
struct TurnCard: View {
    let guide: Guide
    let speaker: Speaker
    let now: Date

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Symbol(guide.isOffRoad ? .turnAround : Icon(turn: guide.step?.kind ?? ""), size: 50)
                VStack(alignment: .leading, spacing: 1) {
                    if guide.isOffRoad {
                        Text("Off the route").text(.heading)
                        Text("Looking for a new way").text(.strong)
                    } else {
                        Text((guide.metersToStep ?? 0).asTurnDistance).text(.big)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                        Text(guide.step?.text ?? "Follow the road").text(.strong)
                            .lineLimit(2)
                            .minimumScaleFactor(0.8)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
                Button { speaker.isOn.toggle() } label: {
                    Symbol(speaker.isOn ? .volume : .muted, size: 22)
                        .frame(width: 48, height: 48)
                        .background(Theme.onGradient.opacity(0.1), in: .circle)
                }
                .buttonStyle(.press)
                .accessibilityLabel("Spoken directions")
                .accessibilityValue(speaker.isOn ? "On" : "Off")
            }
            if let stop = guide.stop, let meters = guide.metersToStop,
                let seconds = guide.secondsToStop
            {
                Rectangle().fill(Theme.onGradient.opacity(0.19)).frame(height: 1)
                HStack(spacing: 8) {
                    Symbol(stop.isLast ? .flag : .coffee, size: 20)
                    Text(stop.name).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                    let time = now.addingTimeInterval(seconds)
                    Text("\(meters.asDistance), \(time.formatted(date: .omitted, time: .shortened))")
                        .lineLimit(1)
                        .layoutPriority(1)
                }
                .font(.custom("Sora-SemiBold", size: 14.5, relativeTo: .subheadline))
                .accessibilityElement(children: .combine)
            }
        }
        .foregroundStyle(Theme.onGradient)
        .padding(.horizontal, 16)
        .padding(.vertical, 13)
        .background(Theme.gradient, in: .rect(cornerRadius: 28))
        .shadow(color: .black.opacity(0.25), radius: 14, y: 7)
    }
}

extension Double {
    /// Rounded the way a person would say it, such as "600 m" or "3.4 km".
    var asTurnDistance: String {
        switch self {
        case ..<30: "Now"
        case ..<1000: ((self / 50).rounded(.up) * 50).asDistance
        default: asDistance
        }
    }
}

/// The whole road as a line with everyone on it, like the track map of a race.
struct GroupLine: View {
    @Environment(Session.self) private var session
    let live: LiveRide
    let track: RouteTrack
    let now: Date

    var body: some View {
        let myId = session.profile?.id
        // This rider comes last, so that they are never hidden behind another.
        let riders = live.progress.keys.sorted { a, b in
            a != myId && (b == myId || a.uuidString < b.uuidString)
        }
        GeometryReader { space in
            let size = 38.0
            let width = max(0, space.size.width - size - 6)
            Capsule().fill(Theme.gradient).opacity(0.55)
                .frame(height: 7)
                .position(x: space.size.width / 2, y: space.size.height / 2)
            ForEach(riders, id: \.self) { rider in
                RiderPicture(rider: rider, photo: live.photo(of: rider), size: size)
                    .grayscale(live.locations[rider]?.isOld(at: now) ?? true ? 1 : 0)
                    .overlay { Circle().stroke(.white, lineWidth: rider == myId ? 4 : 2.5) }
                    .position(
                        x: 3 + size / 2 + width * (live.progress[rider] ?? 0) / track.meters,
                        y: space.size.height / 2)
            }
        }
        .frame(height: 44)
        .accessibilityHidden(true)
    }
}

/// A rider on the map.
struct RiderMarker: View {
    let rider: UUID
    let photo: UUID?
    let name: String
    var isLeader = false
    var isOld = false
    var needsHelp = false

    var body: some View {
        RiderPicture(rider: rider, photo: photo, size: needsHelp ? 58 : 46)
            .grayscale(isOld ? 1 : 0)
            .opacity(isOld ? 0.8 : 1)
            .overlay { Circle().stroke(.white, lineWidth: 3) }
            .background {
                if needsHelp { Circle().fill(Theme.help).padding(-10) }
            }
            .shadow(
                color: needsHelp ? Theme.help : isOld ? .clear : Color(hex: 0xF29BE0).opacity(0.75),
                radius: 11)
            .overlay(alignment: .bottomTrailing) {
                if isLeader {
                    Symbol(.star, size: 12)
                        .foregroundStyle(Theme.onGradient)
                        .frame(width: 22, height: 22)
                        .background(Theme.gradient, in: .circle)
                        .overlay { Circle().stroke(.white, lineWidth: 2) }
                        .offset(x: 5, y: 5)
                }
            }
            // The name doesn't count for the size, so the helmet stays on the exact place.
            .overlay(alignment: .leading) {
                Text(name)
                    .font(.custom("Sora-Bold", size: 12.5))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(Color(hex: 0x1A1029).opacity(0.91), in: .rect(cornerRadius: 9))
                    .offset(x: needsHelp ? 74 : 54)
            }
    }
}

/// A stop on the way. It has no name on the map, because stops are often close together.
struct StopDot: View {
    var body: some View {
        Symbol(.coffee, size: 17)
            .foregroundStyle(Theme.onGradient)
            .frame(width: 34, height: 34)
            .background(Theme.gradient, in: .circle)
            .padding(3)
            .background(Theme.page, in: .circle)
    }
}

/// A place on the map: a round picture or number, and a name.
struct Bubble: View {
    private let icon: Icon?
    private let number: String?
    private let text: String

    init(icon: Icon, text: String) {
        self.icon = icon
        number = nil
        self.text = text
    }

    init(number: String, text: String) {
        icon = nil
        self.number = number
        self.text = text
    }

    var body: some View {
        HStack(spacing: 8) {
            Group {
                if let icon { Symbol(icon, size: 18) }
                if let number { Text(number).font(.custom("Sora-ExtraBold", size: 13)) }
            }
            .foregroundStyle(Theme.onGradient)
            .padding(.horizontal, number == nil ? 0 : 7)
            .frame(minWidth: 34, minHeight: 34)
            .background(Theme.gradient, in: .capsule)
            Text(text)
                .font(.custom("Sora-Bold", size: 14.5))
                .foregroundStyle(Theme.ink)
                .lineLimit(1)
                .frame(maxWidth: 170)
                .fixedSize()
        }
        .padding(5)
        .padding(.trailing, 9)
        .background(Theme.glass, in: .capsule)
        .overlay { Capsule().strokeBorder(Theme.line) }
        .shadow(color: .black.opacity(0.3), radius: 8, y: 4)
    }
}
