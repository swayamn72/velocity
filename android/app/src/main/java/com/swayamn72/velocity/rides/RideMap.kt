package com.swayamn72.velocity.rides

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.MapMarker
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.places.Place

/** The name of a place on the map, with a small arrow that points at it. */
@Composable
fun Bubble(
    text: String,
    @DrawableRes icon: Int? = null,
    number: String? = null,
    /** The one the card is about. */
    isOn: Boolean = false,
) {
    val colours = Theme.colours
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier
                .shadow(6.dp, CircleShape)
                .background(colours.page, CircleShape)
                .background(colours.glass, CircleShape)
                .then(
                    if (isOn) Modifier.border(3.dp, colours.gradient, CircleShape)
                    else Modifier.border(1.dp, colours.line, CircleShape),
                )
                .heightIn(min = 42.dp)
                .padding(start = 5.dp, end = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides colours.onGradient) {
                Box(
                    Modifier
                        .background(colours.gradient, CircleShape)
                        .heightIn(min = 32.dp)
                        .widthIn(min = 32.dp)
                        .padding(horizontal = if (number == null) 0.dp else 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) Symbol(icon, size = 18.dp)
                    if (number != null) Text(number, style = Type.small.copy(fontWeight = Type.strong.fontWeight))
                }
            }
            Text(
                text,
                Modifier.widthIn(max = 124.dp),
                style = Type.small.copy(fontWeight = Type.strong.fontWeight),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(3.dp, 9.dp).background(colours.ink))
    }
}

private val tip = Offset(0.5f, 1f)

/** A stop on the way. It has no name on the map, because stops are often close together. */
fun stopMarker(index: Int, stop: Place) =
    MapMarker("stop-$index", stop.point, "Stop: ${stop.name}", Offset(0.5f, 0.5f)) {
        Box(
            Modifier
                .background(Theme.colours.page, CircleShape)
                .padding(3.dp)
                .background(Theme.colours.gradient, CircleShape)
                .size(34.dp),
            contentAlignment = Alignment.Center,
        ) { Symbol(R.drawable.ic_coffee, tint = Theme.colours.onGradient, size = 17.dp) }
    }

fun placeMarker(
    id: String, kind: String, @DrawableRes icon: Int, place: Place, order: Int = 0,
) = MapMarker(id, place.point, "$kind: ${place.name}", tip, order) { Bubble(place.name, icon) }

/** The places on the way: stops, the meeting point and the destination. */
fun RideDetails.placesOnTheWay(): List<MapMarker> = buildList {
    stops.forEachIndexed { index, stop -> add(stopMarker(index, stop)) }
    regroup?.let { add(placeMarker("regroup", "Meet again at", R.drawable.ic_users, it, 2)) }
    add(placeMarker("end", "Destination", R.drawable.ic_flag, end, 1))
}

/**
 * The start, the stops and the destination. Riders who aren't in the ride only see roughly where
 * it goes.
 */
fun Ride.markers(): List<MapMarker> {
    val inside = details
    if (inside != null) {
        return listOf(placeMarker("start", "Start", R.drawable.ic_map_pin, inside.start, 1)) +
            inside.placesOnTheWay()
    }
    val end = roughEnd ?: return emptyList()
    val name = endArea ?: title
    return listOf(
        MapMarker("end", end, "Goes to $name", tip) { Bubble(name, R.drawable.ic_flag) },
    )
}

/** A ride in a list on the map, with how long its road is. */
fun RideSummary.marker(isOn: Boolean, onClick: () -> Unit): MapMarker? {
    val end = roughEnd ?: return null
    val name = endArea ?: title
    return MapMarker("ride-$id", end, "Ride to $name", tip, if (isOn) 2 else 1, onClick) {
        Bubble(
            name, if (roadKm == null) R.drawable.ic_flag else null, roadKm?.toString(), isOn,
        )
    }
}

/** The whole ride, or roughly where it goes. */
fun Ride?.focus(route: Route?): MapFocus {
    val line = route?.points.orEmpty()
    val places = this?.details?.route ?: listOfNotNull(this?.roughEnd)
    return when {
        line.isNotEmpty() -> MapFocus.Places(line)
        places.isEmpty() -> MapFocus.Country
        places.size == 1 -> MapFocus.Spot(places[0], 8.5)
        else -> MapFocus.Places(places)
    }
}
