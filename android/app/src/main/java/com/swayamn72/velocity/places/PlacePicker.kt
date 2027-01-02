package com.swayamn72.velocity.places

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.RiderError
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.core.riderMessage
import com.swayamn72.velocity.design.Covered
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.MapCredit
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.PageHeader
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.floating
import com.swayamn72.velocity.design.lifted
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.design.rememberAsync
import com.swayamn72.velocity.map.FoundPlace
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.map.placeAt
import com.swayamn72.velocity.map.places
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Choose a place by its name, or move the map until the pin is on it. */
@Composable
fun PlacePicker(
    session: Session, title: String, near: Point?, onClose: () -> Unit, onPick: (Place) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoundPlace>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var focus by remember {
        mutableStateOf(near?.let { MapFocus.Spot(it, 14.0) } ?: MapFocus.Country)
    }
    var focusCount by remember { mutableIntStateOf(0) }

    /** Where the pin is. Empty while the map is too far away for a real choice. */
    var middle by remember { mutableStateOf(near) }
    var name by remember { mutableStateOf<Place?>(null) }
    val keyboard = LocalFocusManager.current
    BackHandler(onBack = onClose)

    fun show(place: Place) {
        focus = MapFocus.Spot(place.point, 15.0)
        focusCount++
        middle = place.point
        name = place
        results = null
        query = ""
        keyboard.clearFocus()
    }

    val useHere = rememberAsync {
        val here = session.location.here() ?: throw RiderError(
            "Can't find where you are. Allow location for Velocity in Settings, or search for "
                + "a place.",
        )
        show(session.api.placeAt(here))
    }
    val askFirst = rememberLocationRequest(isExact = true) { useHere.start() }

    // Searches as the rider types, but only when they stop for a moment.
    LaunchedEffect(query) {
        problem = null
        val text = query.trim()
        if (text.length < 3) {
            results = null
            return@LaunchedEffect
        }
        delay(450)
        try {
            results = session.api.places(text, middle)
            if (results.isNullOrEmpty()) problem = "No places found. Adding the town helps."
        } catch (error: ApiError) {
            problem = error.riderMessage
        }
    }
    LaunchedEffect(middle) {
        val point = middle
        if (point == null) {
            name = null
        } else if (name?.point != point) {
            name = null
            delay(300)
            name = session.api.placeAt(point)
        }
    }

    MapPage(
        map = { covered ->
            VelocityMap(
                focus, covered, focusCount = focusCount,
                onDrag = { keyboard.clearFocus() },
                onStop = { point, zoom ->
                    val old = middle
                    // When zoomed far out, the pin isn't on a real choice. The map reports tiny
                    // changes when it settles, and they are the same spot.
                    if (zoom <= 10) middle = null
                    else if (old == null || old.metersTo(point) > 3) middle = point
                },
            )
            if (middle != null) Pin(covered)
        },
        freeMap = 220.dp,
        top = {
            Field(
                query, { query = it }, title,
                keyboard = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.lifted(RoundedCornerShape(26.dp)),
            )
            Found(results, problem) { show(it.place) }
        },
        buttons = {
            Spacer(Modifier)
            RoundButton(
                R.drawable.ic_locate_fixed, "Where I am", askFirst, size = 52.dp, floats = true,
            )
        },
        footer = {
            GoButton("Use this place", { name?.let(onPick) }, enabled = name != null)
        },
    ) {
        PageHeader(title, onClose, Leave.Close)
        val place = name
        if (middle == null) {
            Text("Search, or move the map to the place.", color = Theme.colours.dim)
        } else {
            ItemRow(
                R.drawable.ic_map_pin, place?.name ?: "Looking…",
                detail = place?.area?.takeIf { it != place.name },
            )
        }
        MapCredit()
    }
}

/** Its tip marks the spot, in the middle of what the map shows. */
@Composable
private fun Pin(covered: Covered) {
    Box(Modifier.fillMaxSize().padding(top = covered.top, bottom = covered.bottom)) {
        Column(
            Modifier
                // The lower edge is in the middle.
                .align(BiasAlignment(0f, 0f))
                .padding(bottom = 66.dp)
                .testTag("pin"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(50.dp).background(Theme.colours.main, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Symbol(R.drawable.ic_map_pin, tint = Theme.colours.onMain) }
            Box(Modifier.size(3.dp, 16.dp).background(Theme.colours.ink))
        }
    }
}

@Composable
private fun Found(places: List<FoundPlace>?, problem: String?, onPick: (FoundPlace) -> Unit) {
    if (problem != null) {
        Text(problem, Modifier.fillMaxWidth().floating())
    } else if (!places.isNullOrEmpty()) {
        Column(
            Modifier
                .fillMaxWidth()
                .floating()
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            places.forEach { place ->
                ItemRow(
                    R.drawable.ic_map_pin, place.name, Modifier.press { onPick(place) },
                    place.address ?: place.area,
                )
            }
        }
    }
}

/**
 * Android's question whether the app may use the location. It goes on with `onAnswer` whatever
 * the rider says. If they answered before, Android doesn't show it again.
 */
@Composable
fun rememberLocationRequest(isExact: Boolean, onAnswer: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { onAnswer() }
    val wanted =
        if (isExact) arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        else arrayOf(ACCESS_COARSE_LOCATION)
    return { launcher.launch(wanted) }
}
