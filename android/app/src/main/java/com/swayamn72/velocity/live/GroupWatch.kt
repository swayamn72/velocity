package com.swayamn72.velocity.live

import com.swayamn72.velocity.places.metersTo
import java.time.Instant

/**
 * Notices riders who fall behind. The phone works it out itself from the locations it already
 * has, so this costs the backend nothing.
 */
class GroupWatch {
    /** Since when each rider has been far away. */
    private val farSince = mutableMapOf<String, Instant>()

    /** Returns the riders who are separated, with the distance to the nearest other rider. */
    fun update(locations: Collection<LiveLocation>, now: Instant): Map<String, Double> {
        // An old location says nothing about where a rider is now.
        val current = locations.filter { !it.isOld(now) }
        val far = current.mapNotNull { rider ->
            current.filter { it.userId != rider.userId }
                .minOfOrNull { rider.point.metersTo(it.point) }
                ?.takeIf { it > FAR_METERS }
                ?.let { rider.userId to it }
        }.toMap()
        farSince.keys.retainAll(far.keys)
        for (rider in far.keys) farSince.putIfAbsent(rider, now)
        return far.filterKeys { seconds(farSince.getValue(it), now) >= PATIENCE }
    }

    companion object {
        /** A rider this far from everyone else is separated. */
        const val FAR_METERS = 2000.0

        /** Seconds. It has to last, because a red light or a bend is not a problem. */
        const val PATIENCE = 60
    }
}
