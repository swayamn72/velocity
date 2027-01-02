import SwiftUI

/// The next turn in large letters.
struct TurnCard: View {
    let guide: Guide
    let speaker: Speaker

    var body: some View {
        HStack(spacing: 14) {
            Symbol(guide.isOffRoad ? .turnAround : Icon(turn: guide.step?.kind ?? ""), size: 38)
                .foregroundStyle(Theme.ink.light)
                .frame(width: 72, height: 72)
                .background(.white, in: .circle)
            VStack(alignment: .leading, spacing: 0) {
                if guide.isOffRoad {
                    Text("Off the route").text(.heading)
                    Text("Looking for a new way").text(.chip)
                } else {
                    Text((guide.metersToStep ?? 0).asTurnDistance)
                        .font(.hanken("SemiBold", 40, .largeTitle))
                        .tracking(TextKind.big.tracking)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                    Text(guide.step?.text ?? "Follow the road").text(.chip)
                        .lineLimit(2)
                        .minimumScaleFactor(0.8)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            RoundButton(icon: speaker.isOn ? .volume : .muted, name: "Spoken directions") {
                speaker.isOn.toggle()
            }
            .accessibilityValue(speaker.isOn ? "On" : "Off")
        }
        .darkCard(padding: 14)
        .lifted()
    }
}

extension Guide {
    /// Such as "Chai at Khopoli in 11 km, 7:10 am".
    func nextStop(at now: Date) -> String? {
        guard let stop, let metersToStop, let secondsToStop else { return nil }
        let time = now.addingTimeInterval(secondsToStop).formatted(date: .omitted, time: .shortened)
        return "\(stop.name) in \(metersToStop.asDistance), \(time)"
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
            Capsule().fill(Theme.ink.opacity(0.16))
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
        RiderPicture(rider: rider, photo: photo, size: needsHelp ? 60 : 50)
            .grayscale(isOld ? 1 : 0)
            .overlay { Circle().strokeBorder(.white, lineWidth: 3) }
            .shadow(color: .black.opacity(isOld ? 0 : 0.3), radius: 6, y: 3)
            .background {
                if needsHelp { Circle().fill(Theme.help).padding(-10) }
            }
            .overlay(alignment: .topTrailing) {
                if isLeader {
                    Symbol(.star, size: 11)
                        .foregroundStyle(.white)
                        .frame(width: 22, height: 22)
                        .background(Theme.bar.light, in: .circle)
                        .overlay { Circle().strokeBorder(.white, lineWidth: 2) }
                        .offset(x: 5, y: -3)
                }
            }
            // The name doesn't count for the size, so the picture stays on the exact place.
            .overlay(alignment: .top) {
                Text(name)
                    .font(.custom("HankenGrotesk-SemiBold", fixedSize: 13))
                    .foregroundStyle(Theme.ink.light)
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, 10)
                    .padding(.vertical, 3)
                    .background(.white, in: .capsule)
                    .offset(y: needsHelp ? 74 : 55)
            }
            .opacity(isOld ? 0.8 : 1)
    }
}

/// A stop on the way. It has no name on the map, because stops are often close together.
struct StopDot: View {
    var body: some View {
        Symbol(.coffee, size: 17)
            .foregroundStyle(Theme.onMain)
            .frame(width: 34, height: 34)
            .background(Theme.main, in: .circle)
            .padding(3)
            .background(Theme.card, in: .circle)
    }
}

/// A place on the map: a round picture or number, and a name.
struct Bubble: View {
    private let icon: Icon?
    private let number: String?
    private let text: String
    /// The one that is chosen.
    private let isOn: Bool

    init(icon: Icon, text: String, isOn: Bool = false) {
        self.icon = icon
        number = nil
        self.text = text
        self.isOn = isOn
    }

    init(number: String, text: String, isOn: Bool = false) {
        icon = nil
        self.number = number
        self.text = text
        self.isOn = isOn
    }

    var body: some View {
        HStack(spacing: 8) {
            Group {
                if let icon { Symbol(icon, size: 18) }
                if let number {
                    Text(number).font(.custom("HankenGrotesk-Bold", fixedSize: 13.5))
                }
            }
            .foregroundStyle(isOn ? Theme.ink : Theme.onMain)
            .padding(.horizontal, number == nil ? 0 : 7)
            .frame(minWidth: 34, minHeight: 34)
            .background(isOn ? Theme.card : Theme.main, in: .capsule)
            Text(text)
                .font(.custom("HankenGrotesk-SemiBold", fixedSize: 15))
                .foregroundStyle(isOn ? Theme.onMain : Theme.ink)
                .lineLimit(1)
                .frame(maxWidth: 170)
                .fixedSize()
        }
        .padding(5)
        .padding(.trailing, 10)
        .background(isOn ? Theme.main : Theme.card, in: .capsule)
        .shadow(color: .black.opacity(0.25), radius: 8, y: 4)
    }
}
