import Foundation
import Observation

enum VoiceChannel: String, Codable {
    /// Everyone in the ride.
    case group
    /// The host, and the riders the host chose.
    case closed

    /// The first byte of every sound that arrives.
    init?(byte: UInt8) {
        switch byte {
        case 0: self = .group
        case 1: self = .closed
        default: return nil
        }
    }
}

/// The walkie-talkie of a live ride. The server decides who may talk, so two riders never
/// talk at once in a channel.
@Observable
final class Walkie {
    enum Mic { case off, asking, on }

    enum Problem: Equatable {
        /// Someone else is talking.
        case busy(UUID)
        case notInChannel, noMicrophone, noConnection, tooLong, noSound
    }

    private(set) var isOn = false
    private(set) var channel = VoiceChannel.group
    private(set) var mic = Mic.off
    /// Who is talking in each channel.
    private(set) var speakers: [VoiceChannel: UUID] = [:]
    private(set) var problem: Problem?

    /// Sends text or sound over the live connection. `LiveRide` sets these.
    var sendText: (String) async -> Void = { _ in }
    var sendSound: (Data) async -> Void = { _ in }

    private let audio: VoiceAudio
    private let answerTime: Duration
    private var isConnected = false
    private var playing: (channel: VoiceChannel, rider: UUID)?
    private var quiet: [VoiceChannel: Task<Void, Never>] = [:]
    private var lastAsk = Date.distantPast
    /// Counts the times the button was pressed, so an old answer can't turn the mic on.
    private var press = 0

    init(audio: VoiceAudio, answerTime: Duration = .seconds(4)) {
        self.audio = audio
        self.answerTime = answerTime
    }

    func turnOn() {
        guard !isOn else { return }
        do {
            try audio.start()
        } catch {
            problem = .noSound
            return
        }
        problem = nil
        isOn = true
        tellServer()
    }

    func turnOff() {
        guard isOn else { return }
        release()
        isOn = false
        problem = nil
        forgetSpeakers()
        audio.stop()
        tellServer()
    }

    func choose(_ channel: VoiceChannel) {
        guard channel != self.channel else { return }
        release()
        self.channel = channel
        problem = nil
    }

    // MARK: - The connection

    func connected() {
        isConnected = true
        if isOn { tellServer() }
    }

    func disconnected() {
        isConnected = false
        if mic != .off {
            release()
            problem = .noConnection
        }
        forgetSpeakers()
    }

    private func tellServer() {
        guard isConnected else { return }
        send(#"{"type": "listen", "on": \#(isOn)}"#)
    }

    private func send(_ text: String) {
        Task { await sendText(text) }
    }

    // MARK: - Talking

    func startTalking() {
        guard isOn, mic == .off else { return }
        problem = nil
        guard isConnected else {
            problem = .noConnection
            return
        }
        press += 1
        let press = press
        mic = .asking
        Task {
            // The server ignores a phone that asks too often.
            let wait = 0.3 - Date.now.timeIntervalSince(lastAsk)
            if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
            guard mic == .asking, self.press == press else { return }
            lastAsk = .now
            await sendText(#"{"type": "talk", "channel": "\#(channel.rawValue)"}"#)
            try? await Task.sleep(for: answerTime)
            if mic == .asking, self.press == press {
                release()
                problem = .noConnection
            }
        }
    }

    /// Ends the turn, or takes back the question.
    func release() {
        guard mic != .off else { return }
        let wasAsking = mic == .asking
        mic = .off
        // While recording, the end is sent after the last sound.
        audio.stopRecording()
        if wasAsking { send(#"{"type": "talk_end"}"#) }
    }

    func talkAllowed() {
        guard mic == .asking else {
            // The rider let go before the answer came.
            if mic == .off { send(#"{"type": "talk_end"}"#) }
            return
        }
        mic = .on
        let press = press
        Task {
            do {
                let packets = try await audio.record()
                // The rider may have let go while the microphone started.
                if mic != .on || self.press != press { audio.stopRecording() }
                for await packet in packets { await sendSound(packet) }
            } catch {
                problem = .noMicrophone
            }
            await sendText(#"{"type": "talk_end"}"#)
            // The microphone may also stop by itself, such as for a phone call.
            if self.press == press { mic = .off }
        }
    }

    func talkRefused(by rider: UUID?) {
        guard mic == .asking else { return }
        mic = .off
        problem = rider.map(Problem.busy) ?? .notInChannel
    }

    func talkOver() {
        guard mic == .on else { return }
        release()
        problem = .tooLong
    }

    // MARK: - Listening

    func talking(_ rider: UUID, in channel: VoiceChannel) {
        guard isOn else { return }
        speakers[channel] = rider
        // The server also says when someone stops, but that message can get lost.
        quiet[channel]?.cancel()
        quiet[channel] = Task {
            guard (try? await Task.sleep(for: .seconds(3))) != nil else { return }
            stoppedTalking(rider, in: channel)
        }
    }

    func stoppedTalking(_ rider: UUID, in channel: VoiceChannel) {
        guard speakers[channel] == rider else { return }
        speakers[channel] = nil
        quiet[channel]?.cancel()
        quiet[channel] = nil
        if let now = playing, now == (channel, rider) {
            audio.finishSpeaker()
            playing = nil
        }
    }

    /// One byte for the channel, 16 for the rider, and then the sound.
    func received(_ data: Data) {
        let bytes = [UInt8](data)
        guard isOn, bytes.count > 17, let channel = VoiceChannel(byte: bytes[0]) else { return }
        let rider = bytes.withUnsafeBytes {
            UUID(uuid: $0.loadUnaligned(fromByteOffset: 1, as: uuid_t.self))
        }
        talking(rider, in: channel)
        // Otherwise the microphone would pick it up.
        guard mic != .on else { return }
        // When both channels talk at once, the rider hears the one they chose.
        guard channel == self.channel || speakers[self.channel] == nil else { return }
        if let now = playing, now == (channel, rider) {
        } else {
            audio.newSpeaker()
            playing = (channel, rider)
        }
        audio.play(Data(bytes[17...]))
    }

    private func forgetSpeakers() {
        for task in quiet.values { task.cancel() }
        quiet = [:]
        speakers = [:]
        playing = nil
    }
}
