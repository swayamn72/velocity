package com.swayamn72.velocity.map

import androidx.compose.ui.geometry.Offset
import com.swayamn72.velocity.places.Point
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

/** The size of the map in dp, and how much of it is behind other things. */
data class MapSpace(val width: Float, val height: Float, val top: Float, val bottom: Float)

/** What a map shows: the point in the middle of its free part, and how close it is. */
data class MapCamera(val center: Point, val zoom: Double, val bearing: Double = 0.0) {
    /** Where a point is on the screen, in dp from the top left corner. */
    fun project(point: Point, space: MapSpace): Offset {
        val size = TILE * 2.0.pow(zoom)
        val x = (across(point) - across(center)) * size
        val y = (down(point) - down(center)) * size
        val turn = -bearing * PI / 180
        return Offset(
            (space.width / 2 + x * cos(turn) - y * sin(turn)).toFloat(),
            (space.top + (space.height - space.top - space.bottom) / 2 +
                x * sin(turn) + y * cos(turn)).toFloat(),
        )
    }
}

/** At zoom 0 the whole world is this wide, in dp. */
private const val TILE = 512.0

// The usual way to draw the round earth on a flat map. Both go from 0 to 1.
private fun across(point: Point) = (point.lng + 180) / 360
private fun down(point: Point) = 0.5 - asinh(tan(point.lat * PI / 180)) / (2 * PI)

fun MapFocus.camera(space: MapSpace): MapCamera = when (this) {
    MapFocus.Country -> MapCamera(Point(21.5, 79.0), 3.6)
    is MapFocus.Spot -> MapCamera(point, zoom)
    is MapFocus.Follow -> MapCamera(point, 15.6, heading)
    is MapFocus.Places -> fit(points, space)
}

// Names stand above their place, and reach to both sides of it.
private const val SIDE = 90.0
private const val ABOVE = 58.0
private const val BELOW = 26.0

/** As close as possible while all points are visible, with some space around them. */
private fun fit(points: List<Point>, space: MapSpace): MapCamera {
    if (points.isEmpty()) return MapFocus.Country.camera(space)
    val left = points.minOf(::across)
    val right = points.maxOf(::across)
    val top = points.minOf(::down)
    val bottom = points.maxOf(::down)
    val width = (space.width - 2 * SIDE).coerceAtLeast(40.0)
    val height = (space.height - space.top - space.bottom - ABOVE - BELOW).coerceAtLeast(40.0)
    val zoom = min(
        log2(width / (TILE * (right - left).coerceAtLeast(1e-9))),
        log2(height / (TILE * (bottom - top).coerceAtLeast(1e-9))),
    ).coerceIn(2.0, 14.0)
    // A little lower than the middle, because there has to be more space above.
    val middle = (top + bottom) / 2 - (ABOVE - BELOW) / 2 / (TILE * 2.0.pow(zoom))
    return MapCamera(
        Point(atan(sinh(2 * PI * (0.5 - middle))) * 180 / PI, (left + right) / 2 * 360 - 180), zoom,
    )
}
