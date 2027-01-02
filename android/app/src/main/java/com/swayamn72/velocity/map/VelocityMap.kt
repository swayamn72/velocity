package com.swayamn72.velocity.map

import android.content.Context
import android.view.Gravity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.swayamn72.velocity.design.Covered
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.rides.Spot
import kotlin.math.roundToInt
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point as MapPoint

/** Something at a place on the map, drawn with Compose. */
class MapMarker(
    val id: String,
    val point: Point,
    /** What riders who can't see the map hear. */
    val name: String,
    /** The part of the picture that is exactly on the place. */
    val anchor: Offset = Offset(0.5f, 0.5f),
    /** Higher ones are on top. */
    val order: Int = 0,
    val onClick: (() -> Unit)? = null,
    val view: @Composable () -> Unit,
)

/**
 * Which part of the world the map shows. When it changes, the map moves there. In between, the
 * rider can move the map.
 */
sealed interface MapFocus {
    /** All of India. */
    data object Country : MapFocus

    /** All of these places. */
    data class Places(val points: List<Point>) : MapFocus
    data class Spot(val point: Point, val zoom: Double) : MapFocus

    /** From behind a rider who is on the way. */
    data class Follow(val point: Point, val heading: Double) : MapFocus
}

/** The tests can't start the real map, so they draw a plain one. */
val LocalRealMap = staticCompositionLocalOf { true }

/**
 * The map of the app. MapLibre draws it with free map data from OpenFreeMap, in our own colours,
 * see `map-style/`.
 */
@Composable
fun VelocityMap(
    focus: MapFocus,
    covered: Covered,
    modifier: Modifier = Modifier,
    /** Raise it to go back to `focus` after the rider moved the map. */
    focusCount: Int = 0,
    markers: List<MapMarker> = emptyList(),
    /** The road of the ride. */
    line: List<Point> = emptyList(),
    /** The rider moved the map with their fingers. */
    onDrag: () -> Unit = {},
    /** The map stopped here. The zoom is about 4 for a country and 16 for a street. */
    onStop: (Point, Double) -> Unit = { _, _ -> },
) {
    BoxWithConstraints(modifier.fillMaxSize().testTag("map")) {
        val density = LocalDensity.current
        val space = MapSpace(maxWidth.value, maxHeight.value, covered.top.value, covered.bottom.value)
        if (LocalRealMap.current) {
            val driver = rememberDriver()
            driver.onDrag = rememberUpdatedState(onDrag).value
            driver.onStop = rememberUpdatedState(onStop).value
            RealMap(driver, line, covered)
            LaunchedEffect(driver.map, focus, focusCount) {
                driver.isMovedByRider = false
                driver.show(focus, space)
            }
            LaunchedEffect(space) { if (!driver.isMovedByRider) driver.show(focus, space) }
            Markers(markers, driver::place)
        } else {
            val camera = remember(focus, space) { focus.camera(space) }
            PlainMap(camera, space, line)
            // The tests check that a pin really points here.
            val middle = camera.project(camera.center, space)
            Spacer(Modifier.offset(middle.x.dp, middle.y.dp).size(0.dp).testTag("spot"))
            LaunchedEffect(camera) { onStop(camera.center, camera.zoom) }
            Markers(markers) { point ->
                val at = camera.project(point, space)
                with(density) { Offset(at.x.dp.toPx(), at.y.dp.toPx()) }
            }
        }
    }
}

@Composable
private fun Markers(markers: List<MapMarker>, place: (Point) -> Offset?) {
    val glides = markers.map { marker -> key(marker.id) { rememberGlide(marker.point) } }
    Layout({
        markers.forEach { marker ->
            key(marker.id) {
                val action = marker.onClick
                Box(
                    Modifier
                        .testTag(marker.id)
                        .then(
                            if (action == null) {
                                Modifier.semantics(mergeDescendants = true) {
                                    contentDescription = marker.name
                                }
                            } else {
                                Modifier.press(name = marker.name, onClick = action)
                            },
                        ),
                ) { marker.view() }
            }
        }
    }) { children, space ->
        val pictures = children.map { it.measure(Constraints()) }
        layout(space.maxWidth, space.maxHeight) {
            pictures.forEachIndexed { index, picture ->
                val at = place(glides[index].point) ?: return@forEachIndexed
                val anchor = markers[index].anchor
                picture.place(
                    (at.x - picture.width * anchor.x).roundToInt(),
                    (at.y - picture.height * anchor.y).roundToInt(),
                    markers[index].order.toFloat(),
                )
            }
        }
    }
}

/** Locations come every few seconds. This makes riders glide between them. */
private class Glide(start: Point) {
    private var from by mutableStateOf(start)
    private var to by mutableStateOf(start)
    private val part = Animatable(1f)

    val point: Point
        get() {
            val part = part.value
            return Point(
                from.lat + (to.lat - from.lat) * part, from.lng + (to.lng - from.lng) * part,
            )
        }

    suspend fun move(new: Point) {
        if (new == to) return
        from = point
        to = new
        part.snapTo(0f)
        part.animateTo(1f, tween(900, easing = LinearEasing))
    }
}

@Composable
private fun rememberGlide(point: Point): Glide {
    val glide = remember { Glide(point) }
    LaunchedEffect(point) { glide.move(point) }
    return glide
}

// The real map

/** Keeps one map the way `VelocityMap` describes it. */
private class MapDriver(context: Context, private val density: Density) {
    val view: MapView
    var map by mutableStateOf<MapLibreMap?>(null)
        private set
    var isMovedByRider = false
    var onDrag: () -> Unit = {}
    var onStop: (Point, Double) -> Unit = { _, _ -> }
    private var line: List<Point> = emptyList()
    private var isDark: Boolean? = null

    /** Changes whenever the map moves, so that the markers move with it. */
    private var moves by mutableIntStateOf(0)
    private var hasCamera = false

    init {
        MapLibre.getInstance(context)
        // Drawn like every other part of the screen, so that it doesn't blink between pages.
        view = MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true))
        view.onCreate(null)
        view.getMapAsync { new ->
            new.setMaxZoomPreference(18.0)
            new.uiSettings.isLogoEnabled = false
            new.uiSettings.isCompassEnabled = false
            new.uiSettings.isTiltGesturesEnabled = false
            // Who made the map must stay visible.
            new.uiSettings.attributionGravity = Gravity.BOTTOM or Gravity.START
            new.addOnCameraMoveListener { moves++ }
            new.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    isMovedByRider = true
                    onDrag()
                }
            }
            new.addOnCameraIdleListener {
                moves++
                val camera = new.cameraPosition
                val center = camera.target ?: return@addOnCameraIdleListener
                if (hasCamera) onStop(Point(center.latitude, center.longitude), camera.zoom)
            }
            map = new
        }
    }

    fun place(point: Point): Offset? {
        moves
        val map = map ?: return null
        if (!hasCamera) return null
        val at = map.projection.toScreenLocation(LatLng(point.lat, point.lng))
        return Offset(at.x, at.y)
    }

    fun show(focus: MapFocus, space: MapSpace) {
        val map = map ?: return
        if (space.width <= 0 || space.height <= 0) return
        val camera = focus.camera(space)
        val isFollowing = focus is MapFocus.Follow
        val new = CameraPosition.Builder()
            .target(LatLng(camera.center.lat, camera.center.lng))
            .zoom(camera.zoom)
            .bearing(camera.bearing)
            .tilt(if (isFollowing) 50.0 else 0.0)
            .padding(
                0.0, (space.top * density.density).toDouble(),
                0.0, (space.bottom * density.density).toDouble(),
            )
            .build()
        val update = CameraUpdateFactory.newCameraPosition(new)
        when {
            !hasCamera -> map.moveCamera(update)
            isFollowing -> map.easeCamera(update, 900, false)
            else -> map.animateCamera(update, 600)
        }
        hasCamera = true
        moves++
    }

    fun update(isDark: Boolean, line: List<Point>, tint: Int, covered: Covered) {
        val map = map ?: return
        map.uiSettings.setAttributionTintColor(tint)
        with(density) {
            map.uiSettings.setAttributionMargins(
                (14.dp + covered.left).roundToPx(), 0, 0, (covered.bottom + 4.dp).roundToPx(),
            )
        }
        val hasNewLine = this.line != line
        this.line = line
        if (this.isDark != isDark) {
            this.isDark = isDark
            val name = if (isDark) "map-dark.json" else "map-light.json"
            val json = view.context.assets.open(name).bufferedReader().use { it.readText() }
            map.setStyle(Style.Builder().fromJson(json)) { draw(it) }
        } else if (hasNewLine) {
            map.getStyle { draw(it) }
        }
    }

    /** The style already has the line, but without a road. */
    private fun draw(style: Style) {
        val road = LineString.fromLngLats(line.map { MapPoint.fromLngLat(it.lng, it.lat) })
        style.getSourceAs<GeoJsonSource>("route")?.setGeoJson(road)
    }
}

@Composable
private fun rememberDriver(): MapDriver {
    val context = LocalContext.current
    val density = LocalDensity.current
    val driver = remember { MapDriver(context, density) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(driver, lifecycle) {
        val watcher = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> driver.view.onStart()
                Lifecycle.Event.ON_RESUME -> driver.view.onResume()
                Lifecycle.Event.ON_PAUSE -> driver.view.onPause()
                Lifecycle.Event.ON_STOP -> driver.view.onStop()
                else -> Unit
            }
        }
        // It also gets the events that already happened.
        lifecycle.addObserver(watcher)
        onDispose {
            lifecycle.removeObserver(watcher)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) driver.view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) driver.view.onStop()
            driver.view.onDestroy()
        }
    }
    return driver
}

@Composable
private fun RealMap(driver: MapDriver, line: List<Point>, covered: Covered) {
    val colours = Theme.colours
    val map = driver.map
    AndroidView({ driver.view }, Modifier.fillMaxSize()) {
        if (map != null) driver.update(colours.isDark, line, colours.ink.toArgb(), covered)
    }
}

/** Only the road on a plain background. */
@Composable
private fun PlainMap(camera: MapCamera, space: MapSpace, line: List<Point>) {
    val colours = Theme.colours
    Canvas(Modifier.fillMaxSize().background(colours.page)) {
        if (line.size < 2) return@Canvas
        val road = Path()
        line.forEachIndexed { index, point ->
            val at = camera.project(point, space)
            if (index == 0) road.moveTo(at.x.dp.toPx(), at.y.dp.toPx())
            else road.lineTo(at.x.dp.toPx(), at.y.dp.toPx())
        }
        drawPath(
            road, colours.main,
            style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
