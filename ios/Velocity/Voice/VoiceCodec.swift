import AVFoundation

/// Makes speech small enough for bad signal: about 2.5 kB a second, with the Opus format that
/// is built into iOS. This file runs on the audio thread, so nothing in it touches the screen.
nonisolated enum VoiceFormat {
    static let rate = 16_000.0
    /// 20 ms, the usual size for speech.
    static let frame: AVAudioFrameCount = 320
    /// Five frames are sent together, so 10 packets a second.
    static let framesPerPacket = 5

    static var pcm: AVAudioFormat { AVAudioFormat(standardFormatWithSampleRate: rate, channels: 1)! }

    static var opus: AVAudioFormat {
        var description = AudioStreamBasicDescription(
            mSampleRate: rate, mFormatID: kAudioFormatOpus, mFormatFlags: 0, mBytesPerPacket: 0,
            mFramesPerPacket: frame, mBytesPerFrame: 0, mChannelsPerFrame: 1, mBitsPerChannel: 0,
            mReserved: 0)
        return AVAudioFormat(streamDescription: &description)!
    }
}

/// Several frames in one piece of data, each with its length in front.
nonisolated enum VoicePacket {
    static func join(_ frames: [Data]) -> Data {
        var data = Data()
        for frame in frames where (1...255).contains(frame.count) {
            data.append(UInt8(frame.count))
            data.append(frame)
        }
        return data
    }

    /// Damaged data gives fewer frames. It comes from other phones, so it can be anything.
    static func split(_ data: Data) -> [Data] {
        let bytes = [UInt8](data)
        var frames: [Data] = []
        var index = 0
        while index < bytes.count, frames.count < 10 {
            let end = index + 1 + Int(bytes[index])
            guard bytes[index] > 0, end <= bytes.count else { break }
            frames.append(Data(bytes[(index + 1)..<end]))
            index = end
        }
        return frames
    }
}

/// Hands a buffer to a converter once. After that there is nothing more for now.
private nonisolated final class Once: @unchecked Sendable {
    private var buffer: AVAudioBuffer?
    init(_ buffer: AVAudioBuffer) { self.buffer = buffer }

    func next(_ status: UnsafeMutablePointer<AVAudioConverterInputStatus>) -> AVAudioBuffer? {
        defer { buffer = nil }
        status.pointee = buffer == nil ? .noDataNow : .haveData
        return buffer
    }
}

private nonisolated extension AVAudioConverter {
    /// Returns whether it worked.
    func run(_ input: AVAudioBuffer, into output: AVAudioBuffer) -> Bool {
        let once = Once(input)
        var error: NSError?
        let status = convert(to: output, error: &error) { _, status in once.next(status) }
        return status != .error && error == nil
    }
}

/// Turns the microphone's sound into packets. The lock is there because the rider may let go
/// of the button while the audio thread is still working.
nonisolated final class VoiceEncoder: @unchecked Sendable {
    private let resampler: AVAudioConverter
    private let encoder: AVAudioConverter
    private let lock = NSLock()
    private var samples: [Float] = []
    private var frames: [Data] = []
    private let onPacket: @Sendable (Data) -> Void

    init?(from format: AVAudioFormat, onPacket: @escaping @Sendable (Data) -> Void) {
        guard let resampler = AVAudioConverter(from: format, to: VoiceFormat.pcm),
            let encoder = AVAudioConverter(from: VoiceFormat.pcm, to: VoiceFormat.opus)
        else { return nil }
        encoder.bitRate = 20_000
        self.resampler = resampler
        self.encoder = encoder
        self.onPacket = onPacket
    }

    func add(_ sound: AVAudioPCMBuffer) {
        lock.lock()
        defer { lock.unlock() }
        let ratio = VoiceFormat.rate / sound.format.sampleRate
        let capacity = AVAudioFrameCount(Double(sound.frameLength) * ratio) + 256
        guard let small = AVAudioPCMBuffer(pcmFormat: VoiceFormat.pcm, frameCapacity: capacity),
            resampler.run(sound, into: small), let channel = small.floatChannelData?[0]
        else { return }
        samples += UnsafeBufferPointer(start: channel, count: Int(small.frameLength))
        let size = Int(VoiceFormat.frame)
        while samples.count >= size {
            encode(Array(samples[..<size]))
            samples.removeFirst(size)
        }
    }

    /// Sends the last bit, which may be shorter than a packet.
    func finish() {
        lock.lock()
        defer { lock.unlock() }
        if !frames.isEmpty { onPacket(VoicePacket.join(frames)) }
        frames = []
        samples = []
    }

    private func encode(_ frame: [Float]) {
        guard
            let input = AVAudioPCMBuffer(
                pcmFormat: VoiceFormat.pcm, frameCapacity: VoiceFormat.frame)
        else { return }
        input.frameLength = VoiceFormat.frame
        input.floatChannelData?[0].update(from: frame, count: frame.count)
        let output = AVAudioCompressedBuffer(
            format: VoiceFormat.opus, packetCapacity: 4,
            maximumPacketSize: max(encoder.maximumOutputPacketSize, 256))
        guard encoder.run(input, into: output), let sizes = output.packetDescriptions else { return }
        for index in 0..<Int(output.packetCount) {
            let size = sizes[index]
            frames.append(
                Data(bytes: output.data + Int(size.mStartOffset), count: Int(size.mDataByteSize)))
        }
        if frames.count >= VoiceFormat.framesPerPacket {
            onPacket(VoicePacket.join(frames))
            frames = []
        }
    }
}

/// Turns packets back into sound. Every speaker needs a new one.
nonisolated final class VoiceDecoder {
    private let decoder = AVAudioConverter(from: VoiceFormat.opus, to: VoiceFormat.pcm)

    /// Empty for data that isn't speech from Velocity.
    func sound(from packet: Data) -> AVAudioPCMBuffer? {
        let frames = VoicePacket.split(packet)
        guard let decoder, !frames.isEmpty else { return nil }
        let input = AVAudioCompressedBuffer(
            format: VoiceFormat.opus, packetCapacity: AVAudioPacketCount(frames.count),
            maximumPacketSize: 256)
        guard let sizes = input.packetDescriptions,
            let output = AVAudioPCMBuffer(
                pcmFormat: VoiceFormat.pcm,
                frameCapacity: VoiceFormat.frame * AVAudioFrameCount(frames.count + 2))
        else { return nil }
        var offset = 0
        for (index, frame) in frames.enumerated() {
            frame.copyBytes(
                to: input.data.assumingMemoryBound(to: UInt8.self) + offset, count: frame.count)
            sizes[index] = AudioStreamPacketDescription(
                mStartOffset: Int64(offset), mVariableFramesInPacket: 0,
                mDataByteSize: UInt32(frame.count))
            offset += frame.count
        }
        input.packetCount = AVAudioPacketCount(frames.count)
        input.byteLength = UInt32(offset)
        guard decoder.run(input, into: output), output.frameLength > 0 else { return nil }
        return output
    }
}
