package com.swayamn72.velocity.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.swayamn72.velocity.live.SocketMessage
import com.swayamn72.velocity.live.Speaker
import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class VoiceChannel {
    /** Everyone in the ride. */
    @SerialName("group") Group,

    /** The host, and the riders the host chose. */
    @SerialName("closed") Closed,
    ;

    val path get() = name.lowercase()

    companion object {
        /** The first byte of every sound that arrives. */
        fun of(byte: Byte) = entries.getOrNull(byte.toInt())
    }
}

/**
 * The walkie-talkie of a live ride. The server decides who may talk, so two riders never talk at
 * once in a channel.
 */
class Walkie(
    private val audio: VoiceAudio,
    private val scope: CoroutineScope,
    private val now: () -> Instant,
    /** Sends text or sound over the live connection. */
    private val send: (SocketMessage) -> Unit,
) {
    enum class Mic { Off, Asking, On }

    sealed interface Problem {
        /** Someone else is talking. */
        data class Busy(val rider: String) : Problem
        data object NotInChannel : Problem
        data object NoMicrophone : Problem
        data object NoConnection : Problem
        data object TooLong : Problem
        data object NoSound : Problem
    }

    private data class Speaker(val channel: VoiceChannel, val rider: String)

    var isOn by mutableStateOf(false)
        private set
    var channel by mutableStateOf(VoiceChannel.Group)
        private set
    var mic by mutableStateOf(Mic.Off)
        private set

    /** Who is talking in each channel. */
    var speakers by mutableStateOf(emptyMap<VoiceChannel, String>())
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set

    private var isConnected = false
    private var playing: Speaker? = null
    private val quiet = mutableMapOf<VoiceChannel, Job>()
    private var lastAsk = Instant.MIN

    /** Counts the times the button was pressed, so an old answer can't turn the mic on. */
    private var press = 0

    fun turnOn() {
        if (isOn) return
        if (!audio.start()) {
            problem = Problem.NoSound
            return
        }
        problem = null
        isOn = true
        tellServer()
    }

    fun turnOff() {
        if (!isOn) return
        release()
        isOn = false
        problem = null
        forgetSpeakers()
        audio.stop()
        tellServer()
    }

    fun choose(new: VoiceChannel) {
        if (new == channel) return
        release()
        channel = new
        problem = null
    }

    // The connection

    fun connected() {
        isConnected = true
        if (isOn) tellServer()
    }

    fun disconnected() {
        isConnected = false
        if (mic != Mic.Off) {
            release()
            problem = Problem.NoConnection
        }
        forgetSpeakers()
    }

    private fun tellServer() {
        if (isConnected) tell("""{"type": "listen", "on": $isOn}""")
    }

    private fun tell(text: String) = send(SocketMessage.Text(text))

    // Talking

    fun startTalking() {
        if (!isOn || mic != Mic.Off) return
        problem = null
        if (!isConnected) {
            problem = Problem.NoConnection
            return
        }
        press += 1
        val press = press
        mic = Mic.Asking
        scope.launch {
            // The server ignores a phone that asks too often.
            val since = now().toEpochMilli() - maxOf(lastAsk, Instant.EPOCH).toEpochMilli()
            if (since < 300) delay(300 - since)
            if (mic != Mic.Asking || this@Walkie.press != press) return@launch
            lastAsk = now()
            tell("""{"type": "talk", "channel": "${channel.path}"}""")
            delay(ANSWER_TIME)
            if (mic == Mic.Asking && this@Walkie.press == press) {
                release()
                problem = Problem.NoConnection
            }
        }
    }

    /** Ends the turn, or takes back the question. */
    fun release() {
        if (mic == Mic.Off) return
        val wasAsking = mic == Mic.Asking
        mic = Mic.Off
        // While recording, the end is sent after the last sound.
        audio.stopRecording()
        if (wasAsking) tell(TALK_END)
    }

    fun talkAllowed() {
        if (mic != Mic.Asking) {
            // The rider let go before the answer came.
            if (mic == Mic.Off) tell(TALK_END)
            return
        }
        mic = Mic.On
        val press = press
        val packets = audio.record()
        if (packets == null) {
            mic = Mic.Off
            problem = Problem.NoMicrophone
            tell(TALK_END)
            return
        }
        scope.launch {
            for (packet in packets) send(SocketMessage.Sound(packet))
            tell(TALK_END)
            // The microphone may also stop by itself, such as for a phone call.
            if (this@Walkie.press == press) mic = Mic.Off
        }
    }

    fun talkRefused(by: String?) {
        if (mic != Mic.Asking) return
        mic = Mic.Off
        problem = if (by == null) Problem.NotInChannel else Problem.Busy(by)
    }

    fun talkOver() {
        if (mic != Mic.On) return
        release()
        problem = Problem.TooLong
    }

    // Listening

    fun talking(rider: String, channel: VoiceChannel) {
        if (!isOn) return
        speakers = speakers + (channel to rider)
        // The server also says when someone stops, but that message can get lost.
        quiet[channel]?.cancel()
        quiet[channel] = scope.launch {
            delay(3_000)
            stoppedTalking(rider, channel)
        }
    }

    fun stoppedTalking(rider: String, channel: VoiceChannel) {
        if (speakers[channel] != rider) return
        speakers = speakers - channel
        quiet.remove(channel)?.cancel()
        if (playing == Speaker(channel, rider)) {
            audio.finishSpeaker()
            playing = null
        }
    }

    /** One byte for the channel, 16 for the rider, and then the sound. */
    fun received(data: ByteArray) {
        if (!isOn || data.size <= HEAD) return
        val channel = VoiceChannel.of(data[0]) ?: return
        val number = ByteBuffer.wrap(data, 1, HEAD - 1)
        val rider = UUID(number.getLong(), number.getLong()).toString()
        talking(rider, channel)
        // Otherwise the microphone would pick it up.
        if (mic == Mic.On) return
        // When both channels talk at once, the rider hears the one they chose.
        if (channel != this.channel && speakers[this.channel] != null) return
        val speaker = Speaker(channel, rider)
        if (playing != speaker) {
            audio.newSpeaker()
            playing = speaker
        }
        audio.play(data.copyOfRange(HEAD, data.size))
    }

    private fun forgetSpeakers() {
        quiet.values.forEach { it.cancel() }
        quiet.clear()
        speakers = emptyMap()
        playing = null
    }

    private companion object {
        const val HEAD = 17
        const val ANSWER_TIME = 4_000L
        const val TALK_END = """{"type": "talk_end"}"""
    }
}
