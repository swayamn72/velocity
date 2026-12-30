package com.swayamn72.velocity.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Says the next turn aloud, so that riders can keep their eyes on the road. */
class Speaker(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Makes music quieter while the voice speaks. */
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(sound)
            .build()

    private var isReady = false

    /** The voice needs a moment to start. Only the newest words are worth waiting for. */
    private var waiting: String? = null

    private val voice: TextToSpeech = TextToSpeech(context) { status ->
        if (status == TextToSpeech.SUCCESS) begin()
    }

    private fun begin() {
        // The names of roads sound best in Indian English.
        val india = Locale.forLanguageTag("en-IN")
        if (voice.isLanguageAvailable(india) >= TextToSpeech.LANG_AVAILABLE) voice.language = india
        voice.setAudioAttributes(sound)
        voice.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) = letGo()

                override fun onStop(utteranceId: String?, interrupted: Boolean) = letGo()

                override fun onError(utteranceId: String?, errorCode: Int) = letGo()

                @Deprecated("Android still asks for it, but uses the one above.")
                override fun onError(utteranceId: String?) = letGo()
            },
        )
        isReady = true
        waiting?.let(::say)
        waiting = null
    }

    private fun letGo() {
        if (!voice.isSpeaking) audio.abandonAudioFocusRequest(focus)
    }

    fun say(text: String) {
        if (!isReady) {
            waiting = text
            return
        }
        audio.requestAudioFocus(focus)
        voice.speak(text, TextToSpeech.QUEUE_ADD, null, text)
    }

    fun stop() {
        waiting = null
        if (isReady) voice.stop()
    }
}
