import SwiftUI

/// The walkie-talkie on the live map.
struct WalkieView: View {
    let live: LiveRide

    private var walkie: Walkie { live.walkie }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let problem = walkie.problem {
                Text(text(for: problem)).font(.subheadline).accessibilityAddTraits(.updatesFrequently)
            }
            if walkie.isOn {
                HStack(spacing: 10) {
                    if live.canUseClosedChannel { channelButton }
                    TalkButton(walkie: walkie, name: live.name(of:))
                    Button("Turn off walkie-talkie", systemImage: "xmark") { walkie.turnOff() }
                        .labelStyle(.iconOnly)
                        .buttonStyle(.pill(.glass, isWide: false, height: 64))
                }
            } else {
                Button("Walkie-talkie", systemImage: "antenna.radiowaves.left.and.right") {
                    walkie.turnOn()
                }
                .buttonStyle(.pill(.glass))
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
                Image(systemName: walkie.channel == .group ? "person.3.fill" : "lock.fill")
                Text(walkie.channel == .group ? "Everyone" : "Closed").font(.caption.bold())
            }
        }
        .buttonStyle(.pill(.glass, isWide: false, height: 64))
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
            Image(systemName: walkie.mic == .on ? "waveform" : "mic.fill")
            Text(label).lineLimit(1).minimumScaleFactor(0.7)
        }
        .font(.title3.bold())
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, minHeight: 64)
        .foregroundStyle(
            walkie.mic == .on ? AnyShapeStyle(Theme.onSolid) : AnyShapeStyle(Theme.onGradient))
        .background(
            walkie.mic == .on ? AnyShapeStyle(Theme.solid) : AnyShapeStyle(Theme.gradient),
            in: .capsule)
        .contentShape(.capsule)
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
