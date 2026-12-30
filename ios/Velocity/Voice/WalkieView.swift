import SwiftUI

/// The walkie-talkie on the live map.
struct WalkieView: View {
    let live: LiveRide

    private var walkie: Walkie { live.walkie }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let problem = walkie.problem {
                Text(text(for: problem)).note().accessibilityAddTraits(.updatesFrequently)
            }
            if walkie.isOn {
                HStack(spacing: 10) {
                    if live.canUseClosedChannel { channelButton }
                    TalkButton(walkie: walkie, name: live.name(of:))
                    RoundButton(icon: .close, name: "Turn off walkie-talkie", size: 58) {
                        walkie.turnOff()
                    }
                }
            } else {
                Button { walkie.turnOn() } label: {
                    HStack {
                        Symbol(.radio)
                        Text("Walkie-talkie")
                    }
                }
                .buttonStyle(.go(.quiet))
            }
        }
        .sensoryFeedback(.impact, trigger: walkie.mic) { $1 == .on }
        .sensoryFeedback(.error, trigger: walkie.problem) { $1 != nil }
    }

    private var channelButton: some View {
        Button {
            walkie.choose(walkie.channel == .group ? .closed : .group)
        } label: {
            VStack(spacing: 2) {
                Symbol(walkie.channel == .group ? .users : .lock, size: 21)
                Text(walkie.channel == .group ? "Everyone" : "Closed")
                    .font(.custom("Sora-Bold", size: 12, relativeTo: .caption))
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 60)
            .background(Theme.box, in: .rect(cornerRadius: 24))
        }
        .buttonStyle(.press)
        .accessibilityLabel(
            walkie.channel == .group ? "Talking to everyone" : "Talking to the closed channel")
        .accessibilityHint("Changes the channel")
    }

    private func text(for problem: Walkie.Problem) -> String {
        switch problem {
        case .busy(let rider): "\(live.name(of: rider)) is talking. Try again in a moment."
        case .notInChannel: "You're not in the closed channel."
        case .noMicrophone: "Allow the microphone in Settings to talk."
        case .noConnection: "No connection. Try again."
        case .tooLong: "Your turn is over. Press again to say more."
        case .noSound: "The sound can't start now. Try again after your call."
        }
    }
}

/// Hold it to talk. A short tap keeps the microphone on until the next tap, which is easier
/// with gloves.
private struct TalkButton: View {
    let walkie: Walkie
    let name: (UUID) -> String

    @GestureState private var isDown = false
    /// When the finger came down, by the time of the touch itself. A busy phone may tell us
    /// late, and then a tap would look like a long press.
    @State private var touchedAt: Date?
    @State private var wasStopped = false

    var body: some View {
        HStack(spacing: 10) {
            Symbol(walkie.mic == .on ? .radio : .mic)
            Text(label).lineLimit(1).minimumScaleFactor(0.7)
        }
        .font(.custom("Sora-ExtraBold", size: 18, relativeTo: .headline))
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, minHeight: 60)
        .foregroundStyle(walkie.mic == .on ? AnyShapeStyle(Theme.page) : AnyShapeStyle(Theme.onGradient))
        .background(
            walkie.mic == .on ? AnyShapeStyle(Theme.ink) : AnyShapeStyle(Theme.gradient),
            in: .rect(cornerRadius: 24))
        .contentShape(.rect(cornerRadius: 24))
        .gesture(
            DragGesture(minimumDistance: 0)
                .updating($isDown) { _, down, _ in down = true }
                .onChanged { touch in
                    guard touchedAt == nil else { return }
                    touchedAt = touch.time
                    pressed()
                }
                .onEnded { touch in
                    let wasTap = touch.time.timeIntervalSince(touchedAt ?? touch.time) < 0.35
                    touchedAt = nil
                    if !wasStopped, !wasTap { walkie.release() }
                }
        )
        // When iOS takes the touch away, `onEnded` never comes. The microphone must not stay on.
        .onChange(of: isDown) {
            guard !isDown, let touch = touchedAt else { return }
            Task {
                try? await Task.sleep(for: .milliseconds(50))
                guard touchedAt == touch else { return }
                touchedAt = nil
                walkie.release()
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { walkie.mic == .off ? walkie.startTalking() : walkie.release() }
    }

    private var label: String {
        switch walkie.mic {
        case .on: return "You're talking"
        case .asking: return "Wait…"
        case .off:
            let speaker = walkie.speakers[walkie.channel] ?? walkie.speakers.values.first
            return speaker.map { "\(name($0)) is talking" } ?? "Hold to talk"
        }
    }

    private func pressed() {
        wasStopped = walkie.mic != .off
        if wasStopped { walkie.release() } else { walkie.startTalking() }
    }
}
