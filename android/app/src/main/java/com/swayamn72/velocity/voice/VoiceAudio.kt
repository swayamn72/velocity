package com.swayamn72.velocity.voice

import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

/** The microphone and the speaker. The tests use a silent one. */
interface VoiceAudio {
    /** Gets ready to play. Bluetooth helmets are used when they are connected. */
    fun start(): Boolean
    fun stop()

    /** Someone new is talking. */
    fun newSpeaker()
    fun play(packet: ByteArray)

    /** The speaker is done, so what is still waiting can be played. */
    fun finishSpeaker()

    /**
     * Turns the microphone on. The packets end after `stopRecording`. Empty if the rider doesn't
     * allow the microphone, or if a phone call uses it.
     */
    fun record(): ReceiveChannel<ByteArray>?
    fun stopRecording()
}

/** The real one. The microphone is only on while the rider is talking. */
class PhoneAudio(private val context: Context) : VoiceAudio {
    private val manager = context.getSystemService(AudioManager::class.java)
    private var player: Player? = null
    private val waiting = mutableListOf<ByteArray>()
    private var recording: Recording? = null

    /** Sound moves to a helmet as soon as it connects. */
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = chooseDevice()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = chooseDevice()
    }

    override fun start(): Boolean {
        stop()
        // Someone is on the phone. Their call must not be disturbed.
        if (manager.mode == AudioManager.MODE_IN_CALL) return false
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        player = try {
            Player()
        } catch (_: UnsupportedOperationException) {
            // The phone has no way to play now.
            manager.mode = AudioManager.MODE_NORMAL
            return false
        }
        manager.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        chooseDevice()
        return true
    }

    override fun stop() {
        stopRecording()
        val player = player ?: return
        this.player = null
        waiting.clear()
        player.close()
        manager.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= 31) manager.clearCommunicationDevice() else useSpeaker(false)
        // So music goes back to normal.
        manager.mode = AudioManager.MODE_NORMAL
    }

    // Where the sound comes out

    private fun chooseDevice() {
        if (player == null) return
        if (Build.VERSION.SDK_INT >= 31) chooseBestDevice() else useSpeaker(true)
    }

    @RequiresApi(31)
    private fun chooseBestDevice() {
        val best = manager.availableCommunicationDevices
            .filter { it.type in bestFirst }
            .minByOrNull { bestFirst.indexOf(it.type) } ?: return
        if (manager.communicationDevice?.id != best.id) manager.setCommunicationDevice(best)
    }

    /** Android 11 and older only have this. */
    @Suppress("DEPRECATION")
    private fun useSpeaker(isOn: Boolean) {
        val hasHelmet = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        if (isOn && hasHelmet) {
            manager.isSpeakerphoneOn = false
            manager.startBluetoothSco()
        } else {
            manager.stopBluetoothSco()
            manager.isSpeakerphoneOn = isOn
        }
    }

    // Playing

    override fun newSpeaker() {
        finishSpeaker()
        player?.newSpeaker()
    }

    override fun play(packet: ByteArray) {
        val player = player ?: return
        val queued = player.queued.get()
        if (queued > 0) {
            if (queued < MAX_QUEUED) player.play(packet)
        } else {
            waiting += packet
            if (waiting.size >= PACKETS_BEFORE_PLAYING) finishSpeaker()
        }
    }

    override fun finishSpeaker() {
        waiting.forEach { player?.play(it) }
        waiting.clear()
    }

    /** Works on its own thread, because playing takes as long as the sound itself. */
    private class Player {
        val queued = AtomicInteger()
        private val worker: ExecutorService = Executors.newSingleThreadExecutor()
        private var decoder = VoiceDecoder()
        private val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(VoiceFormat.RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            // Bytes, for a fifth of a second.
            .setBufferSizeInBytes(maxOf(minBuffer(), VoiceFormat.RATE * 2 / 5))
            .build()

        init {
            track.play()
        }

        fun newSpeaker() = worker.execute { decoder = VoiceDecoder() }

        fun play(packet: ByteArray) {
            queued.incrementAndGet()
            worker.execute {
                val sound = decoder.sound(packet)
                track.write(sound, 0, sound.size)
                queued.decrementAndGet()
            }
        }

        fun close() {
            worker.shutdownNow()
            // Ends a write that is still waiting for space.
            track.pause()
            track.flush()
            thread {
                worker.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS)
                track.release()
            }
        }

        private fun minBuffer() = AudioTrack.getMinBufferSize(
            VoiceFormat.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
    }

    // Recording

    override fun record(): ReceiveChannel<ByteArray>? {
        stopRecording()
        val isAllowed =
            ContextCompat.checkSelfPermission(context, RECORD_AUDIO) == PERMISSION_GRANTED
        if (!isAllowed) return null
        return Recording.start()?.also { recording = it }?.packets
    }

    override fun stopRecording() {
        recording?.stop()
        recording = null
    }

    /** One turn of talking. A thread reads the microphone until it is stopped. */
    private class Recording private constructor(private val microphone: AudioRecord) {
        val packets = Channel<ByteArray>(Channel.UNLIMITED)

        @Volatile
        private var isOn = true

        fun stop() {
            isOn = false
        }

        private fun run() {
            val encoder = VoiceEncoder { packets.trySend(it) }
            val sound = ShortArray(VoiceFormat.FRAME)
            // It waits here until a whole frame was heard. A phone call ends it.
            while (isOn && microphone.read(sound, 0, sound.size) == sound.size) encoder.add(sound)
            encoder.finish()
            microphone.stop()
            microphone.release()
            packets.close()
        }

        companion object {
            /** Only called after checking that it is allowed. */
            @Suppress("MissingPermission")
            fun start(): Recording? {
                val size = AudioRecord.getMinBufferSize(
                    VoiceFormat.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
                if (size <= 0) return null
                val microphone = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION, VoiceFormat.RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(size, VoiceFormat.RATE / 2),
                )
                if (microphone.state != AudioRecord.STATE_INITIALIZED) {
                    microphone.release()
                    return null
                }
                microphone.startRecording()
                if (microphone.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    microphone.release()
                    return null
                }
                return Recording(microphone).also { thread(name = "microphone") { it.run() } }
            }
        }
    }

    private companion object {
        /** Sound arrives unevenly over mobile internet. Waiting for 0.3 seconds hides that. */
        const val PACKETS_BEFORE_PLAYING = 3

        /** More than 4 seconds behind: skip some. */
        const val MAX_QUEUED = 40

        /** A helmet or headphones before the phone's own speaker. */
        val bestFirst = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
    }
}
