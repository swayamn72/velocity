package com.swayamn72.velocity.live

import androidx.annotation.DrawableRes
import com.swayamn72.velocity.R
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.places.Point
import kotlin.math.roundToInt

/** Shows one rider the way along a route: the next turn, the next stop, and what to say aloud. */
class Guide private constructor(
    val route: Route, private val track: RouteTrack, names: List<String>,
) {
    /** Something to do. `text` is a whole sentence, such as "Turn left onto Khopoli Road." */
    data class Step(
        val kind: String,
        val text: String,
        /** How far it is from the start of the road, in metres. */
        val along: Double,
    )

    data class Stop(
        val name: String,
        /** The destination. */
        val isLast: Boolean,
        val along: Double,
    )

    /** What the map shows now. A new one is made whenever the rider moves. */
    data class Progress(
        val step: Step?,
        val metersToStep: Double,
        val stop: Stop?,
        val metersToStop: Double,
        /** Riding time to the next stop, without breaks. */
        val secondsToStop: Double,
        /** Including the destination. */
        val stopsLeft: Int,
        val isOffRoad: Boolean,
    )

    // At the end of each leg the route only says "you have arrived". We know where.
    private val stops = route.legs.zip(names).mapIndexed { index, (leg, name) ->
        Stop(name, index == route.legs.lastIndex, track.metersToPoint(leg.endsAt))
    }
    private val steps = (
        route.turns
            .filter { it.kind !in setOf("start", "straight", "arrive") }
            .map { Step(it.kind, it.text, track.metersToPoint(it.at)) } +
            stops.map {
                val text = if (it.isLast) "You're at ${it.name}." else "Stop at ${it.name}."
                Step("arrive", text, it.along)
            }
        ).sortedBy { it.along }

    private var along: Double? = null
    private val spoken = Spoken()

    var progress = progress(isOffRoad = false)
        private set

    /** Returns what to say now, if anything. */
    fun moved(point: Point): String? {
        val position = track.position(point, along)
        if (position != null) along = position.along
        progress = progress(position == null || position.away > OFF_ROAD_METERS)
        val step = progress.step
        if (progress.isOffRoad || step == null) return null
        return spoken.next(step, progress.metersToStep)
    }

    private fun progress(isOffRoad: Boolean): Progress {
        val along = along ?: 0.0
        // It stays until the rider has passed it.
        val step = steps.firstOrNull { it.along > along - 15 }
        val left = stops.filter { it.along > along - 100 }
        val stop = left.firstOrNull()
        return Progress(
            step,
            metersToStep = ((step?.along ?: along) - along).coerceAtLeast(0.0),
            stop,
            metersToStop = ((stop?.along ?: along) - along).coerceAtLeast(0.0),
            secondsToStop =
                (track.secondsLeft(along) - track.secondsLeft(stop?.along ?: along)).coerceAtLeast(0.0),
            stopsLeft = left.size,
            isOffRoad = isOffRoad,
        )
    }

    /** Says each turn twice: some time before it, and just before it. */
    private class Spoken {
        private var step: Step? = null
        private var isAnnounced = false
        private var isDone = false

        fun next(new: Step, meters: Double): String? {
            if (new != step) {
                step = new
                isAnnounced = false
                isDone = false
            }
            if (meters <= 80) {
                if (isDone) return null
                isDone = true
                return new.text
            }
            if (isAnnounced || meters !in 200.0..700.0) return null
            isAnnounced = true
            return "In ${(meters / 100).roundToInt() * 100} metres. ${new.text}"
        }
    }

    companion object {
        /** Further from the road than this, the rider took another way. */
        const val OFF_ROAD_METERS = 150.0

        /** `names` are the places after the start, in order. */
        fun of(route: Route, names: List<String>): Guide? =
            RouteTrack.of(route)?.let { Guide(route, it, names) }
    }
}

/** The arrow for a turn. */
@DrawableRes
fun turnIcon(kind: String?): Int = when (kind) {
    "slight_left", "keep_left", "exit_left" -> R.drawable.ic_arrow_up_left
    "left" -> R.drawable.ic_corner_up_left
    "sharp_left" -> R.drawable.ic_corner_left_down
    "slight_right", "keep_right", "exit_right" -> R.drawable.ic_arrow_up_right
    "right" -> R.drawable.ic_corner_up_right
    "sharp_right" -> R.drawable.ic_corner_right_down
    "turn_around" -> R.drawable.ic_u_turn
    "roundabout" -> R.drawable.ic_rotate_cw
    "merge" -> R.drawable.ic_merge
    "ferry" -> R.drawable.ic_ship
    "arrive" -> R.drawable.ic_flag
    else -> R.drawable.ic_arrow_up
}
