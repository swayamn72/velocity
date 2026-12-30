package com.swayamn72.velocity.explore

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.MapCredit
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.PageHeader
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.MapMarker
import com.swayamn72.velocity.map.NearbyKind
import com.swayamn72.velocity.map.NearbyPlace
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.map.googleMapsWay
import com.swayamn72.velocity.map.nearby
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.rememberLocationRequest
import com.swayamn72.velocity.rides.Bubble
import kotlin.math.roundToInt

class NearbyViewModel(private val session: Session) : Loader() {
    var kind by mutableStateOf(NearbyKind.Fuel)
        private set
    var here by mutableStateOf<Point?>(null)
        private set

    /** Empty while it is searching. */
    var places by mutableStateOf<List<NearbyPlace>?>(null)
        private set
    var needsLocation by mutableStateOf(false)
        private set

    fun search(kind: NearbyKind = this.kind) = start(replace = true) {
        this.kind = kind
        places = null
        val point = session.location.here()
        needsLocation = point == null
        here = point
        if (point != null) places = session.api.nearby(kind, point)
    }
}

/** Fuel, food, repair and hospitals close to the rider. */
@Composable
fun NearbyScreen(session: Session, onClose: () -> Unit) {
    val model = viewModel { NearbyViewModel(session) }
    val context = LocalContext.current
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val askForLocation = rememberLocationRequest(isExact = true) { model.search() }
    LaunchedEffect(Unit) { if (model.places == null) model.search() }
    BackHandler(onBack = onClose)
    ErrorCard(model.error) { model.error = null }
    val here = model.here
    val places = model.places.orEmpty()
    MapPage(
        map = { covered ->
            val spot = places.find { it.id == chosen }
            val focus = when {
                spot != null -> MapFocus.Spot(spot.point, 15.0)
                here != null && places.isNotEmpty() ->
                    MapFocus.Places(places.take(5).map { it.point } + here)
                here != null -> MapFocus.Spot(here, 12.0)
                else -> MapFocus.Country
            }
            val markers = places.map { place ->
                val isOn = place.id == chosen
                MapMarker(
                    "place-${place.id}", place.point, place.name, Offset(0.5f, 1f),
                    if (isOn) 1 else 0, { chosen = place.id },
                ) { Bubble(place.name, model.kind.icon, isOn = isOn) }
            }
            VelocityMap(focus, covered, markers = markers)
        },
    ) {
        PageHeader("Near you", onClose, Leave.Close)
        ChipPicker(model.kind, NearbyKind.entries, { it.label }) {
            chosen = null
            model.search(it)
        }
        when {
            model.needsLocation -> {
                Text("Velocity doesn't know where you are.", color = Theme.colours.dim)
                GoButton("Allow location", askForLocation)
            }
            model.places == null -> if (model.isLoading) Waiting()
            places.isEmpty() -> Text("Nothing found within 25 km.", color = Theme.colours.dim)
            else -> {
                places.forEach { place ->
                    NearbyRow(
                        place, { chosen = place.id },
                        onCall = place.callLink?.let { link -> { context.openLink(link) } },
                        onGo = { googleMapsWay(listOf(place.point))?.let(context::openLink) },
                    )
                }
                Note("Call before a long way: opening times can be wrong.")
                MapCredit()
            }
        }
    }
}

@Composable
private fun NearbyRow(
    place: NearbyPlace, onClick: () -> Unit, onCall: (() -> Unit)?, onGo: () -> Unit,
) {
    val facts = listOfNotNull(
        place.distanceM.roundToInt().asDistance(),
        if (place.openingHours == "24/7") "open day and night" else place.address,
    ).joinToString(", ")
    ItemRow(place.name, Modifier.press(onClick = onClick).box(), facts) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onCall != null) RoundButton(R.drawable.ic_phone, "Call ${place.name}", onCall)
            RoundButton(R.drawable.ic_navigation, "Way to ${place.name}", onGo)
        }
    }
}

/** Opens a link in the app that fits, such as the phone or Google Maps. */
fun Context.openLink(link: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
    } catch (_: ActivityNotFoundException) {
        // A phone without maps and without a browser has nothing to open.
    }
}
