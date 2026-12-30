package com.swayamn72.velocity.live

import com.swayamn72.velocity.voice.VoiceAudio

/** What a live ride needs from the phone. The tests use a pretend one. */
interface RidePhone {
    val audio: VoiceAudio

    /**
     * Follows the location, also with the screen off. Returns false if the rider doesn't allow
     * it. Calling it again does nothing.
     */
    fun follow(title: String, onFix: (Fix) -> Unit): Boolean

    /** Feels for hard hits, given in g. */
    fun feel(onHit: (Double) -> Unit)

    /** Stops following and feeling. */
    fun stop()

    /** Says it aloud. */
    fun say(text: String)

    fun beQuiet()

    /** A notification, if Velocity is not on the screen. The same id replaces the older one. */
    fun alert(text: String, id: String)
}
