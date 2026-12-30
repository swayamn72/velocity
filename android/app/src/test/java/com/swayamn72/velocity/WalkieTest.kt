package com.swayamn72.velocity

import com.swayamn72.velocity.live.SocketMessage
import com.swayamn72.velocity.voice.VoiceChannel
import com.swayamn72.velocity.voice.VoiceDecoder
import com.swayamn72.velocity.voice.VoiceEncoder
import com.swayamn72.velocity.voice.VoiceFormat
import com.swayamn72.velocity.voice.VoicePacket
import com.swayamn72.velocity.voice.Walkie
import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WalkieTest {
    private val audio = FakeAudio()
    private val a = UUID.randomUUID().toString()
    private val b = UUID.randomUUID().toString()
    private val texts = mutableListOf<String>()
    private val sounds = mutableListOf<String>()

    private fun TestScope.walkie(): Walkie {
        val walkie = Walkie(audio, backgroundScope, { Instant.ofEpochMilli(currentTime) }) {
            when (it) {
                is SocketMessage.Text -> texts += it.text
                is SocketMessage.Sound -> sounds += it.data.decodeToString()
            }
        }
        walkie.connected()
        walkie.turnOn()
        return walkie
    }

    private fun count(word: String) = texts.count { word in it }

    private fun packet(channel: Int, rider: String, text: String): ByteArray {
        val id = UUID.fromString(rider)
        return ByteBuffer.allocate(17 + text.length).put(channel.toByte())
            .putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
            .put(text.encodeToByteArray()).array()
    }

    /** Presses the button, and waits until the server is asked. */
    private fun TestScope.ask(walkie: Walkie) {
        walkie.startTalking()
        advanceTimeBy(400)
    }

    @Test
    fun `sound is sent only during my turn`() = runTest {
        val walkie = walkie()
        ask(walkie)
        assertEquals(1, count("\"talk\""))
        assertNull("not before the server says yes", audio.microphone)
        walkie.talkAllowed()
        assertEquals(Walkie.Mic.On, walkie.mic)
        audio.microphone!!.trySend("one".encodeToByteArray())
        runCurrent()
        assertEquals(listOf("one"), sounds)
        walkie.received(packet(0, a, "echo"))
        assertEquals("nothing is played into the microphone", emptyList<String>(), audio.played)
        walkie.release()
        runCurrent()
        assertEquals(1, count("talk_end"))
        assertEquals(Walkie.Mic.Off, walkie.mic)
        assertNull(audio.microphone)
    }

    @Test
    fun `a late answer does not turn the microphone on`() = runTest {
        val walkie = walkie()
        ask(walkie)
        walkie.release()
        walkie.talkAllowed()
        assertEquals(2, count("talk_end"))
        assertEquals(Walkie.Mic.Off, walkie.mic)
        assertNull(audio.microphone)
    }

    @Test
    fun `the rider hears why talking does not work`() = runTest {
        val walkie = walkie()
        ask(walkie)
        walkie.talkRefused(a)
        assertEquals(Walkie.Problem.Busy(a), walkie.problem)
        assertEquals(Walkie.Mic.Off, walkie.mic)
        walkie.startTalking()
        advanceTimeBy(5_000)
        assertEquals("no answer", Walkie.Problem.NoConnection, walkie.problem)
        assertEquals(Walkie.Mic.Off, walkie.mic)

        audio.isAllowed = false
        ask(walkie)
        walkie.talkAllowed()
        assertEquals(Walkie.Problem.NoMicrophone, walkie.problem)
        assertEquals(Walkie.Mic.Off, walkie.mic)
        walkie.disconnected()
        walkie.startTalking()
        assertEquals(Walkie.Problem.NoConnection, walkie.problem)
        assertEquals(Walkie.Mic.Off, walkie.mic)
    }

    @Test
    fun `the chosen channel wins`() = runTest {
        val walkie = walkie()
        walkie.received(packet(1, b, "closed"))
        assertEquals("heard when mine is quiet", listOf("closed"), audio.played)
        walkie.received(packet(0, a, "group"))
        walkie.received(packet(1, b, "closed"))
        assertEquals(listOf("closed", "group"), audio.played)
        assertEquals(2, audio.speakers)
        assertEquals(mapOf(VoiceChannel.Closed to b, VoiceChannel.Group to a), walkie.speakers)
        walkie.stoppedTalking(a, VoiceChannel.Group)
        walkie.received(packet(1, b, "again"))
        assertEquals("again", audio.played.last())
        walkie.received(byteArrayOf(0, 1, 2))
        walkie.received(packet(9, a, "unknown channel"))
        assertEquals(3, audio.played.size)

        walkie.turnOff()
        walkie.received(packet(0, a, "off"))
        assertEquals(3, audio.played.size)
        assertFalse(audio.isStarted)
    }

    @Test
    fun `frames survive the trip`() {
        fun split(vararg bytes: Int) =
            VoicePacket.split(bytes.map { it.toByte() }.toByteArray()).map { it.toList() }

        val frames = listOf(byteArrayOf(1), ByteArray(255) { 7 }, byteArrayOf(0, 0))
        val trip = VoicePacket.split(VoicePacket.join(frames))
        assertEquals(frames.map { it.toList() }, trip.map { it.toList() })
        assertEquals("cut off", emptyList<List<Byte>>(), split(200, 1, 2))
        assertEquals(listOf(listOf<Byte>(9)), split(1, 9, 0, 5))
        assertEquals(emptyList<List<Byte>>(), split())
        assertEquals(0, VoiceDecoder().sound(byteArrayOf(3, 1, 2)).size)
    }

    /** A real second of sound, through the real encoder and decoder. */
    @Test
    fun `sound comes out like it went in`() {
        val packets = mutableListOf<ByteArray>()
        val encoder = VoiceEncoder { packets += it }
        repeat(50) { part ->
            encoder.add(
                ShortArray(VoiceFormat.FRAME) {
                    val time = (part * VoiceFormat.FRAME + it) / VoiceFormat.RATE.toDouble()
                    (sin(time * 2 * PI * 440) * 0.5 * Short.MAX_VALUE).toInt().toShort()
                },
            )
        }
        encoder.finish()
        assertEquals(10, packets.size)
        assertTrue("the server refuses more than 800", packets.all { it.size <= 700 })
        val bytes = packets.sumOf { it.size }
        assertTrue("$bytes bytes for a second", bytes in 500..5000)

        val decoder = VoiceDecoder()
        val samples = packets.flatMap { decoder.sound(it).toList() }
        assertEquals(16_000, samples.size)
        // The same tone crosses zero 880 times a second.
        val middle = samples.subList(4_000, 12_000).map { it / Short.MAX_VALUE.toDouble() }
        val crossings = middle.zipWithNext().count { (first, second) -> (first < 0) != (second < 0) }
        assertTrue("$crossings crossings in half a second", crossings in 400..480)
        val loudness = sqrt(middle.sumOf { it * it } / middle.size)
        assertTrue("loudness $loudness", loudness in 0.2..0.5)
    }
}
