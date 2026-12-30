package com.swayamn72.velocity.voice

import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import java.io.ByteArrayOutputStream

/**
 * Makes speech small enough for bad signal: about 2.5 kB a second, with the Opus format. The
 * iPhone app uses the same format, so both can talk to each other. Concentus does the work
 * inside the app, because not every Android phone can make Opus sound by itself.
 */
object VoiceFormat {
    /** Numbers for each second of sound. */
    const val RATE = 16_000

    /** 20 ms, the usual size for speech. */
    const val FRAME = 320

    /** Five frames are sent together, so 10 packets a second. */
    const val FRAMES_PER_PACKET = 5
}

/** Several frames in one piece of data, each with its length in front. */
object VoicePacket {
    fun join(frames: List<ByteArray>): ByteArray {
        val data = ByteArrayOutputStream()
        for (frame in frames) {
            if (frame.size !in 1..255) continue
            data.write(frame.size)
            data.write(frame)
        }
        return data.toByteArray()
    }

    /** Damaged data gives fewer frames. It comes from other phones, so it can be anything. */
    fun split(data: ByteArray): List<ByteArray> {
        val frames = mutableListOf<ByteArray>()
        var index = 0
        while (index < data.size && frames.size < 10) {
            val size = data[index].toInt() and 0xFF
            val end = index + 1 + size
            if (size == 0 || end > data.size) break
            frames += data.copyOfRange(index + 1, end)
            index = end
        }
        return frames
    }
}

/** Turns the microphone's sound into packets. */
class VoiceEncoder(private val onPacket: (ByteArray) -> Unit) {
    private val encoder =
        OpusEncoder(VoiceFormat.RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP).apply {
            setBitrate(20_000)
            // Quick enough for slow phones, and it sounds the same for speech.
            setComplexity(5)
        }
    private val space = ByteArray(255)
    private val frames = mutableListOf<ByteArray>()

    /** Needs exactly one frame of sound. */
    fun add(sound: ShortArray) {
        val size = encoder.encode(sound, 0, VoiceFormat.FRAME, space, 0, space.size)
        frames += space.copyOf(size)
        if (frames.size >= VoiceFormat.FRAMES_PER_PACKET) finish()
    }

    /** Sends the last bit, which may be shorter than a packet. */
    fun finish() {
        if (frames.isNotEmpty()) onPacket(VoicePacket.join(frames))
        frames.clear()
    }
}

/** Turns packets back into sound. Every speaker needs a new one. */
class VoiceDecoder {
    private val decoder = OpusDecoder(VoiceFormat.RATE, 1)

    /** Opus allows up to 120 ms in one frame. */
    private val space = ShortArray(VoiceFormat.FRAME * 6)

    /** Empty for data that isn't speech from Velocity. */
    fun sound(packet: ByteArray): ShortArray {
        var sound = ShortArray(0)
        for (frame in VoicePacket.split(packet)) {
            val size = try {
                decoder.decode(frame, 0, frame.size, space, 0, space.size, false)
            } catch (_: Exception) {
                // It comes from another phone, so it can be anything.
                return sound
            }
            sound += space.copyOf(size)
        }
        return sound
    }
}
