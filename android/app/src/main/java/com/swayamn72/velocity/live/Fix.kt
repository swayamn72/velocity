package com.swayamn72.velocity.live

import com.swayamn72.velocity.core.InstantSerializer
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.metersTo
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.Serializable

/** One reading of the phone's GPS. */
data class Fix(
    val point: Point,
    /** Metres. Negative when the reading is useless. */
    val accuracy: Double,
    /** Metres per second, negative when unknown. Only used on this phone, and never sent. */
    val speed: Double,
    /** Degrees from north. Negative when unknown. */
    val course: Double,
    val time: Instant,
)

/** From one moment to another, in seconds. */
internal fun seconds(from: Instant, to: Instant) = Duration.between(from, to).toMillis() / 1000.0

/**
 * Decides which readings to send: every 3 seconds when moving, every 30 when stopped. This saves
 * battery and mobile data.
 */
class SharingRule {
    private var last: Fix? = null

    fun shouldSend(fix: Fix, now: Instant): Boolean {
        if (fix.accuracy !in 0.0..100.0 || seconds(fix.time, now) >= 10) return false
        val last = last
        if (last != null) {
            // GPS drifts a little while standing still. That isn't movement.
            val hasMoved = fix.speed > 1 ||
                last.point.metersTo(fix.point) > maxOf(15.0, fix.accuracy)
            // Readings come about once a second, and not exactly on time.
            if (seconds(last.time, fix.time) < if (hasMoved) 2.8 else 30.0) return false
        }
        this.last = fix
        return true
    }

    /** The next good reading is sent at once, such as after reconnecting. */
    fun reset() {
        last = null
    }
}

/** Adds up how far this rider rode. */
@Serializable
data class DistanceMeter(
    val meters: Double = 0.0,
    private val last: Point? = null,
    @Serializable(InstantSerializer::class) private val lastTime: Instant? = null,
) {
    fun plus(fix: Fix): DistanceMeter {
        if (fix.accuracy !in 0.0..50.0) return this
        val start = DistanceMeter(meters, fix.point, fix.time)
        if (last == null || lastTime == null) return start
        val step = last.metersTo(fix.point)
        // Short steps are GPS drift. They count once they add up to real movement.
        if (step < maxOf(20.0, fix.accuracy)) return this
        // Faster than 300 km/h is a GPS mistake.
        val seconds = seconds(lastTime, fix.time)
        return if (seconds > 0 && step / seconds < 84) start.copy(meters = meters + step) else start
    }
}
