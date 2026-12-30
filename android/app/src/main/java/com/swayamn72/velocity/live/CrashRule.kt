package com.swayamn72.velocity.live

import java.time.Instant

/**
 * Decides whether something looks like a crash: a hard hit while riding, after which the bike
 * stands still. A pothole is a hit without the stop, and braking a stop without the hit.
 *
 * The numbers are careful guesses until they are tested on real roads.
 */
class CrashRule {
    private var lastRiding: Instant? = null
    private var hitAt: Instant? = null
    private var standingSince: Instant? = null

    /** `force` is in g. */
    fun hit(force: Double, at: Instant) {
        val riding = lastRiding ?: return
        if (force < HARD_HIT || hitAt != null || seconds(riding, at) >= 5) return
        hitAt = at
        standingSince = null
    }

    /** Returns true once, when it is probably a crash. */
    fun moved(speed: Double, at: Instant): Boolean {
        // GPS doesn't always know the speed.
        if (speed < 0) return false
        if (speed >= RIDING_SPEED) lastRiding = at
        val hit = hitAt ?: return false
        if (seconds(hit, at) > MAX_WAIT) {
            hitAt = null
            return false
        }
        if (speed >= STANDING_SPEED) {
            standingSince = null
            return false
        }
        val since = standingSince ?: at.also { standingSince = it }
        if (seconds(since, at) < STANDING_TIME) return false
        hitAt = null
        return true
    }

    companion object {
        /** Name of the setting. Riders have to turn it on themselves. */
        const val SETTING = "crash_detection"

        /** In g. Normal riding and most potholes stay below it. */
        const val HARD_HIT = 4.0

        /** Metres per second, about 25 km/h. */
        const val RIDING_SPEED = 7.0
        const val STANDING_SPEED = 1.5

        /** Seconds. */
        const val STANDING_TIME = 10

        /** If the bike hasn't stopped by then, it wasn't a crash. */
        const val MAX_WAIT = 40
    }
}
