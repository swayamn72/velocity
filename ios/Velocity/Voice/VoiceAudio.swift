import AVFoundation

/// The microphone and the speaker. Tests and the demo use a silent one.
protocol VoiceAudio: AnyObject {
    /// Gets ready to play. Bluetooth helmets are used when they are connected.
    func start() throws
    func stop()
    /// Someone new is talking.
    func newSpeaker()
    func play(_ packet: Data)
    /// The speaker is done, so what is still waiting can be played.
    func finishSpeaker()
    /// Turns the microphone on. The packets end after `stopRecording`.
    func record() async throws -> AsyncStream<Data>
    func stopRecording()
}

enum VoiceError: Error { case notAllowed, noMicrophone }

/// The real one. It uses one engine to play and another to record, so that iOS shows the
/// microphone as in use only while the rider is talking.
final class PhoneAudio: VoiceAudio {
    /// Sound arrives unevenly over mobile internet. Waiting for 0.3 seconds hides that.
    private static let packetsBeforePlaying = 3
    /// More than 4 seconds behind: skip some.
    private static let maxQueued = 40

    private var player: AVAudioPlayerNode?
    private var engine: AVAudioEngine?
    private var decoder = VoiceDecoder()
    private var waiting: [AVAudioPCMBuffer] = []
    private var queued = 0
    /// Counts engines, so late news from an old one is ignored.
    private var generation = 0
    private var recorder: AVAudioEngine?
    private var encoder: VoiceEncoder?
    private var microphone: AsyncStream<Data>.Continuation?
    private var watchers: [Task<Void, Never>] = []

    func start() throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(
            .playAndRecord, mode: .voiceChat,
            options: [.allowBluetoothHFP, .defaultToSpeaker, .mixWithOthers])
        try session.setActive(true)
        try startEngine()
        watch()
        // Asked now, so the question doesn't come while the rider wants to say something.
        Task { _ = await AVAudioApplication.requestRecordPermission() }
    }

    func stop() {
        for watcher in watchers { watcher.cancel() }
        watchers = []
        stopRecording()
        stopEngine()
        // So music goes back to normal.
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private func startEngine() throws {
        stopEngine()
        let engine = AVAudioEngine()
        let player = AVAudioPlayerNode()
        engine.attach(player)
        engine.connect(player, to: engine.mainMixerNode, format: VoiceFormat.pcm)
        try engine.start()
        player.play()
        self.engine = engine
        self.player = player
    }

    private func stopEngine() {
        generation += 1
        player?.stop()
        engine?.stop()
        player = nil
        engine = nil
        waiting = []
        queued = 0
    }

    /// Sound stops when a helmet connects or disconnects, and during a phone call.
    private func watch() {
        guard watchers.isEmpty else { return }
        let center = NotificationCenter.default
        watchers = [
            Task { [weak self] in
                for await _ in center.notifications(named: .AVAudioEngineConfigurationChange)
                    .map({ _ in true })
                {
                    guard let self, let engine = self.engine, !engine.isRunning else { continue }
                    try? self.startEngine()
                }
            },
            Task { [weak self] in
                let ended = center.notifications(named: AVAudioSession.interruptionNotification)
                    .map {
                        let type = $0.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
                        return type == AVAudioSession.InterruptionType.ended.rawValue
                    }
                for await isEnd in ended {
                    guard let self else { return }
                    if isEnd {
                        try? AVAudioSession.sharedInstance().setActive(true)
                        try? self.startEngine()
                    } else {
                        self.stopRecording()
                    }
                }
            },
        ]
    }

    // MARK: - Playing

    func newSpeaker() {
        finishSpeaker()
        decoder = VoiceDecoder()
    }

    func play(_ packet: Data) {
        guard player != nil, let sound = decoder.sound(from: packet) else { return }
        if queued > 0 {
            if queued < Self.maxQueued { schedule(sound) }
        } else {
            waiting.append(sound)
            if waiting.count >= Self.packetsBeforePlaying { finishSpeaker() }
        }
    }

    func finishSpeaker() {
        let sounds = waiting
        waiting = []
        sounds.forEach(schedule)
    }

    private func schedule(_ sound: AVAudioPCMBuffer) {
        guard let player, engine?.isRunning == true else { return }
        queued += 1
        let generation = generation
        player.scheduleBuffer(sound, completionCallbackType: .dataPlayedBack) {
            @Sendable [weak self] _ in
            Task { @MainActor in
                guard let self, self.generation == generation else { return }
                self.queued -= 1
            }
        }
    }

    // MARK: - Recording

    func record() async throws -> AsyncStream<Data> {
        guard await AVAudioApplication.requestRecordPermission() else {
            throw VoiceError.notAllowed
        }
        stopRecording()
        let (packets, microphone) = AsyncStream.makeStream(of: Data.self)
        let recorder = AVAudioEngine()
        let format = recorder.inputNode.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0,
            let encoder = VoiceEncoder(from: format, onPacket: { microphone.yield($0) })
        else { throw VoiceError.noMicrophone }
        Self.listen(to: recorder.inputNode, format, encoder)
        do {
            try recorder.start()
        } catch {
            recorder.inputNode.removeTap(onBus: 0)
            throw error
        }
        self.recorder = recorder
        self.encoder = encoder
        self.microphone = microphone
        return packets
    }

    func stopRecording() {
        recorder?.inputNode.removeTap(onBus: 0)
        recorder?.stop()
        encoder?.finish()
        microphone?.finish()
        recorder = nil
        encoder = nil
        microphone = nil
    }

    /// iOS calls this on its audio thread, so it must not belong to the main thread.
    private nonisolated static func listen(
        to input: AVAudioInputNode, _ format: AVAudioFormat, _ encoder: VoiceEncoder
    ) {
        input.installTap(onBus: 0, bufferSize: 2048, format: format) { sound, _ in
            encoder.add(sound)
        }
    }
}
