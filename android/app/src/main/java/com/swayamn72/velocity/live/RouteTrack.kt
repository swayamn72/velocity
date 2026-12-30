package com.swayamn72.velocity.live

import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.places.METERS_PER_DEGREE
import com.swayamn72.velocity.places.Point
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The planned road as one long line, to see how far along it each rider is. */
class RouteTrack private constructor(
    /** The road on a flat plane, in metres from its first point. */
    private val xs: DoubleArray,
    private val ys: DoubleArray,
    private val origin: Point,
    /** Without breaks. */
    val seconds: Double,
) {
    /** How far along the road each point is. */
    private val lengths = DoubleArray(xs.size).also { lengths ->
        for (i in 1 until xs.size) {
            lengths[i] = lengths[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        }
    }
    val meters = lengths.last()

    /** Where a rider is: how far along the road, and how far away from it. In metres. */
    data class Position(val along: Double, val away: Double)

    /** How far along the road a point of its line is. */
    fun metersToPoint(number: Int) = lengths[number.coerceIn(lengths.indices)]

    /**
     * Empty when the rider is not on the route.
     *
     * A road there and back passes the same place twice. Then the place that fits best with
     * where the rider was before is used, and going forward is more likely than going back.
     */
    fun position(point: Point, after: Double? = null): Position? {
        val x = eastOf(point, origin)
        val y = northOf(point, origin)
        val aways = DoubleArray(xs.size)
        val alongs = DoubleArray(xs.size)
        var nearest = Double.POSITIVE_INFINITY
        for (i in 1 until xs.size) {
            val dx = xs[i] - xs[i - 1]
            val dy = ys[i] - ys[i - 1]
            val square = dx * dx + dy * dy
            val part = if (square == 0.0) 0.0
            else (((x - xs[i - 1]) * dx + (y - ys[i - 1]) * dy) / square).coerceIn(0.0, 1.0)
            aways[i] = hypot(x - xs[i - 1] - part * dx, y - ys[i - 1] - part * dy)
            alongs[i] = lengths[i - 1] + part * sqrt(square)
            nearest = minOf(nearest, aways[i])
        }
        if (nearest > MAX_METERS) return null

        // Every time the road passes here, with the closest point of that pass.
        val passes = mutableListOf<Position>()
        var isPassing = false
        for (i in 1 until xs.size) {
            val isNear = aways[i] <= nearest + 60
            if (isNear && isPassing) {
                if (aways[i] < passes.last().away) {
                    passes[passes.lastIndex] = Position(alongs[i], aways[i])
                }
            } else if (isNear) {
                passes += Position(alongs[i], aways[i])
            }
            isPassing = isNear
        }
        // Someone who has just started a round trip is at its start, not at its end.
        if (after == null) return passes.firstOrNull()
        return passes.minByOrNull { if (it.along >= after) it.along - after else (after - it.along) * 3 }
    }

    /** Riding time from here to the end, without breaks. */
    fun secondsLeft(along: Double) = seconds * (meters - along).coerceAtLeast(0.0) / meters

    companion object {
        /**
         * Further from the road than this, a rider is not on the route. Riders on a parallel
         * highway, or on their way to a fuel station, still count.
         */
        const val MAX_METERS = 3000.0

        fun of(route: Route) = of(route.points, route.seconds)

        fun of(line: List<Point>, seconds: Double): RouteTrack? {
            val first = line.firstOrNull() ?: return null
            if (line.size < 2 || seconds <= 0) return null
            val xs = DoubleArray(line.size) { eastOf(line[it], first) }
            val ys = DoubleArray(line.size) { northOf(line[it], first) }
            return RouteTrack(xs, ys, first, seconds).takeIf { it.meters >= 1 }
        }

        // Precise enough for the few hundred kilometres of a ride.
        private fun eastOf(point: Point, origin: Point) =
            (point.lng - origin.lng) * METERS_PER_DEGREE * cos(Math.toRadians(origin.lat))

        private fun northOf(point: Point, origin: Point) =
            (point.lat - origin.lat) * METERS_PER_DEGREE
    }
}

/** Where another rider is, seen from this rider. */
sealed interface Gap {
    data object Together : Gap
    data class Ahead(val meters: Double) : Gap
    data class Behind(val meters: Double) : Gap

    /** In a straight line, when one of the two is not on the route. */
    data class Away(val meters: Double) : Gap

    val text: String
        get() = when (this) {
            Together -> "With you"
            is Ahead -> "${meters.asDistance()} ahead of you"
            is Behind -> "${meters.asDistance()} behind you"
            is Away -> "${meters.asDistance()} away"
        }

    companion object {
        fun of(mine: Double?, theirs: Double?, straight: Double): Gap = when {
            straight < 50 -> Together
            mine == null || theirs == null -> Away(straight)
            theirs >= mine -> Ahead(abs(theirs - mine))
            else -> Behind(abs(mine - theirs))
        }
    }
}

fun Double.asDistance() = roundToInt().asDistance()
