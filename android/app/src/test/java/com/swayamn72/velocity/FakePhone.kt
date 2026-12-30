package com.swayamn72.velocity

import com.swayamn72.velocity.live.Fix
import com.swayamn72.velocity.live.LiveSocket
import com.swayamn72.velocity.live.RidePhone
import com.swayamn72.velocity.live.SocketMessage
import com.swayamn72.velocity.voice.VoiceAudio
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

/** A phone that remembers what it was asked to do. */
class FakePhone(var isAllowed: Boolean = true) : RidePhone {
    override val audio = FakeAudio()
    var onFix: ((Fix) -> Unit)? = null
    var onHit: ((Double) -> Unit)? = null
    val said = mutableListOf<String>()
    val alerts = mutableListOf<String>()

    override fun follow(title: String, onFix: (Fix) -> Unit): Boolean {
        if (isAllowed) this.onFix = onFix
        return isAllowed
    }

    override fun feel(onHit: (Double) -> Unit) {
        this.onHit = onHit
    }

    override fun stop() {
        onFix = null
        onHit = null
    }

    override fun say(text: String) {
        said += text
    }

    override fun beQuiet() {}

    override fun alert(text: String, id: String) {
        alerts += text
    }
}

class FakeAudio : VoiceAudio {
    val played = mutableListOf<String>()
    var speakers = 0
    var isStarted = false
    var microphone: Channel<ByteArray>? = null
    var isAllowed = true

    override fun start(): Boolean {
        isStarted = true
        return true
    }

    override fun stop() {
        isStarted = false
    }

    override fun newSpeaker() {
        speakers++
    }

    override fun play(packet: ByteArray) {
        played += packet.decodeToString()
    }

    override fun finishSpeaker() {}

    override fun record(): ReceiveChannel<ByteArray>? {
        if (!isAllowed) return null
        return Channel<ByteArray>(Channel.UNLIMITED).also { microphone = it }
    }

    override fun stopRecording() {
        microphone?.close()
        microphone = null
    }
}

/** A connection the test controls. */
open class FakeSocket : LiveSocket {
    private val arrived = Channel<SocketMessage>(Channel.UNLIMITED)
    val sent = mutableListOf<String>()
    var isClosed = false
        private set

    fun push(text: String) {
        arrived.trySend(SocketMessage.Text(text))
    }

    override fun send(message: SocketMessage) {
        if (message is SocketMessage.Text) sent += message.text
    }

    override suspend fun receive(): SocketMessage = arrived.receive()

    override fun close() {
        isClosed = true
        arrived.close(IOException("lost"))
    }
}

/** Three riders on the road to Lonavala, one of whom may need help. */
class DemoSocket(needsHelp: Boolean) : FakeSocket() {
    init {
        val now = Instant.now()
        fun rider(end: String, lat: Double, lng: Double, heading: Int) =
            """
            {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964$end", "lat": $lat, "lng": $lng,
             "heading": $heading, "received_at": "$now"}
            """
        push(
            """
            {"type": "snapshot", "locations": [${rider("E1", 18.84188, 73.28025, 144)},
             ${rider("FF", 18.85293, 73.27667, 162)}, ${rider("E2", 18.86496, 73.27305, 179)}]}
            """,
        )
        if (needsHelp) {
            push(
                """
                {"type": "signal", "signal": {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964D1",
                 "user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "type": "help",
                 "lat": 18.86496, "lng": 73.27305, "created_at": "$now"}}
                """,
            )
        }
    }

    override fun send(message: SocketMessage) {
        super.send(message)
        if (sent.lastOrNull()?.contains("\"talk\"") == true) push("""{"type": "talk_allowed"}""")
    }
}
