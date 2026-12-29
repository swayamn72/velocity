import AVFoundation
import Foundation
import Testing

@testable import Velocity

/// Remembers what it was asked to do.
private final class FakeAudio: VoiceAudio {
    var played: [Data] = []
    var speakers = 0
    var isStarted = false
    var microphone: AsyncStream<Data>.Continuation?
    var isAllowed = true

    func start() throws { isStarted = true }
    func stop() { isStarted = false }
    func newSpeaker() { speakers += 1 }
    func play(_ packet: Data) { played.append(packet) }
    func finishSpeaker() {}

    func record() async throws -> AsyncStream<Data> {
        if !isAllowed { throw VoiceError.notAllowed }
        let (packets, microphone) = AsyncStream.makeStream(of: Data.self)
        self.microphone = microphone
        return packets
    }

    func stopRecording() {
        microphone?.finish()
        microphone = nil
    }
}

struct WalkieTests {
    private let audio = FakeAudio()
    private let a = UUID()
    private let b = UUID()

    private final class Sent {
        var texts: [String] = []
        var sounds: [Data] = []
        func count(_ word: String) -> Int { texts.filter { $0.contains(word) }.count }
    }

    private func walkie(answerTime: Duration = .seconds(4)) -> (Walkie, Sent) {
        let sent = Sent()
        let walkie = Walkie(audio: audio, answerTime: answerTime)
        walkie.sendText = { sent.texts.append($0) }
        walkie.sendSound = { sent.sounds.append($0) }
        walkie.connected()
        walkie.turnOn()
        return (walkie, sent)
    }

    private func packet(_ channel: UInt8, _ rider: UUID, _ text: String) -> Data {
        Data([channel]) + withUnsafeBytes(of: rider.uuid) { Data($0) } + Data(text.utf8)
    }

    @Test func soundIsSentOnlyDuringMyTurn() async {
        let (walkie, sent) = walkie()
        walkie.startTalking()
        await eventually { sent.count("\"talk\"") == 1 }
        #expect(audio.microphone == nil, "not before the server says yes")
        walkie.talkAllowed()
        await eventually { audio.microphone != nil }
        #expect(walkie.mic == .on)
        audio.microphone?.yield(Data("one".utf8))
        await eventually { sent.sounds == [Data("one".utf8)] }
        walkie.received(packet(0, a, "echo"))
        #expect(audio.played.isEmpty, "nothing is played into the microphone")
        walkie.release()
        await eventually { sent.count("talk_end") == 1 }
        #expect(walkie.mic == .off && audio.microphone == nil)
    }

    @Test func aLateAnswerDoesNotTurnTheMicrophoneOn() async {
        let (walkie, sent) = walkie()
        walkie.startTalking()
        await eventually { sent.count("\"talk\"") == 1 }
        walkie.release()
        walkie.talkAllowed()
        await eventually { sent.count("talk_end") == 2 }
        #expect(walkie.mic == .off && audio.microphone == nil)
    }

    @Test func theRiderHearsWhyTalkingDoesNotWork() async {
        let (walkie, _) = walkie(answerTime: .milliseconds(50))
        walkie.startTalking()
        walkie.talkRefused(by: a)
        #expect(walkie.problem == .busy(a) && walkie.mic == .off)
        walkie.startTalking()
        await eventually { walkie.problem == .noConnection && walkie.mic == .off }

        audio.isAllowed = false
        walkie.startTalking()
        walkie.talkAllowed()
        await eventually { walkie.problem == .noMicrophone && walkie.mic == .off }
        walkie.disconnected()
        walkie.startTalking()
        #expect(walkie.problem == .noConnection && walkie.mic == .off)
    }

    @Test func theChosenChannelWins() {
        let (walkie, _) = walkie()
        walkie.received(packet(1, b, "closed"))
        #expect(audio.played.count == 1, "the other channel is heard when mine is quiet")
        walkie.received(packet(0, a, "group"))
        walkie.received(packet(1, b, "closed"))
        #expect(audio.played == [Data("closed".utf8), Data("group".utf8)])
        #expect(audio.speakers == 2)
        walkie.stoppedTalking(a, in: .group)
        walkie.received(packet(1, b, "again"))
        #expect(audio.played.last == Data("again".utf8))
        walkie.received(Data([0, 1, 2]))
        walkie.received(packet(9, a, "unknown channel"))
        #expect(audio.played.count == 3)

        walkie.turnOff()
        walkie.received(packet(0, a, "off"))
        #expect(audio.played.count == 3 && !audio.isStarted)
    }

    @Test func framesSurviveTheTrip() {
        let frames = [Data([1]), Data(repeating: 7, count: 255), Data([0, 0])]
        #expect(VoicePacket.split(VoicePacket.join(frames)) == frames)
        #expect(VoicePacket.split(Data([200, 1, 2])) == [], "cut off")
        #expect(VoicePacket.split(Data([1, 9, 0, 5])) == [Data([9])])
        #expect(VoicePacket.split(Data()) == [])
        #expect(VoiceDecoder().sound(from: Data([3, 1, 2])) == nil)
    }

    /// A real second of sound, through the real encoder and decoder.
    @Test func soundComesOutLikeItWentIn() throws {
        final class Packets: @unchecked Sendable { nonisolated(unsafe) var all: [Data] = [] }
        let packets = Packets()
        let format = try #require(AVAudioFormat(standardFormatWithSampleRate: 48_000, channels: 1))
        let encoder = try #require(VoiceEncoder(from: format) { packets.all.append($0) })
        for part in 0..<20 {
            let sound = try #require(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 2400))
            sound.frameLength = 2400
            for index in 0..<2400 {
                let time = Double(part * 2400 + index) / 48_000
                sound.floatChannelData![0][index] = Float(sin(time * 2 * .pi * 440) * 0.5)
            }
            encoder.add(sound)
        }
        encoder.finish()
        #expect((9...11).contains(packets.all.count), "\(packets.all.count) packets")
        #expect(packets.all.allSatisfy { $0.count <= 700 }, "the server refuses more than 800")
        let bytes = packets.all.reduce(0) { $0 + $1.count }
        #expect((500...5000).contains(bytes), "\(bytes) bytes for a second")

        let decoder = VoiceDecoder()
        var samples: [Float] = []
        for packet in packets.all {
            let sound = try #require(decoder.sound(from: packet))
            samples += UnsafeBufferPointer(
                start: sound.floatChannelData![0], count: Int(sound.frameLength))
        }
        #expect((13_000...17_000).contains(samples.count), "\(samples.count) samples")
        // The same tone crosses zero 880 times a second.
        let middle = samples[4000..<12_000]
        let crossings = zip(middle, middle.dropFirst()).filter { ($0 < 0) != ($1 < 0) }.count
        #expect((400...480).contains(crossings), "\(crossings) crossings in half a second")
        let loudness = (middle.reduce(0) { $0 + $1 * $1 } / Float(middle.count)).squareRoot()
        #expect((0.2...0.5).contains(loudness), "loudness \(loudness)")
    }
}
